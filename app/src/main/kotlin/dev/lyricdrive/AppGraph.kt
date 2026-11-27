package dev.lyricdrive

import android.app.Application
import androidx.car.app.connection.CarConnection
import androidx.room.Room
import dev.lyricdrive.core.domain.LyricsPipeline
import dev.lyricdrive.core.domain.LyricsRepository
import dev.lyricdrive.car.AndroidAutoComponents
import dev.lyricdrive.car.CarLyricsPrompt
import dev.lyricdrive.data.audio.OutputRouteMonitor
import dev.lyricdrive.data.embedded.EmbeddedLyricsSource
import dev.lyricdrive.data.local.LyricsDatabase
import dev.lyricdrive.data.local.RoomLyricsCache
import dev.lyricdrive.data.media.MediaSessionObserver
import dev.lyricdrive.data.net.ConnectivityObserver
import dev.lyricdrive.data.remote.BetterLyricsSource
import dev.lyricdrive.data.remote.EmbyLyricsSource
import dev.lyricdrive.data.remote.LrclibClient
import dev.lyricdrive.data.remote.LyricsPlusSource
import dev.lyricdrive.data.remote.NetEaseSource
import dev.lyricdrive.data.remote.PaxsenixSource
import dev.lyricdrive.data.remote.UnisonSource
import dev.lyricdrive.data.remote.YouTubeMusicSource
import dev.lyricdrive.data.remote.LrclibLyricsSource
import dev.lyricdrive.data.sensors.AmbientLightMonitor
import dev.lyricdrive.data.settings.SettingsRepository
import dev.lyricdrive.domain.ArtworkLoader
import dev.lyricdrive.domain.NowPlayingSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/** Manual DI: one instance per process, created by [LyricDriveApp]. */
class AppGraph(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Schema bumps clear the cache once so songs cached line-only can pick up word-synced sources.
    private val database = Room.databaseBuilder(app, LyricsDatabase::class.java, "lyrics.db")
        .fallbackToDestructiveMigration()
        .build()

    private val userAgent = "LyricDrive/${BuildConfig.VERSION_NAME} (https://github.com/IAmCosmin-YT/aa-lyrics)"

    val sessionObserver = MediaSessionObserver(app)

    val settings = SettingsRepository(app)

    val ambientLight = AmbientLightMonitor(app)

    /** null until Android Auto's connection state is known. */
    private val projecting = MutableStateFlow<Boolean?>(null)

    init {
        CarConnection(app).type.observeForever { projecting.value = it == CarConnection.CONNECTION_TYPE_PROJECTION }
        // Keep exactly one Android Auto entry enabled, following the setting. Swapping the services while
        // connected kills the car screen in use ("LyricDrive has encountered an unexpected error"), so the
        // change waits for a disconnect; Android Auto reads the services when it next connects anyway.
        combine(settings.settings.map { it.androidAutoMode }.distinctUntilChanged(), projecting) { mode, car -> mode.takeIf { car == false } }
            .filterNotNull()
            .distinctUntilChanged()
            .onEach { AndroidAutoComponents.apply(app, it) }
            .launchIn(appScope)
    }

    val outputRoute = OutputRouteMonitor(app)
    val lyricsCache = RoomLyricsCache(database.lyricsDao())
    val cachedSongCount = database.lyricsDao().observeSongCount()
    val artworkLoader = ArtworkLoader(app)

    private val repository = LyricsRepository(
        cache = lyricsCache,
        // Priority: cache (inside the repository) → word-synced sources (BetterLyrics, Apple Music via
        // Paxsenix, Unison, LyricsPlus) → LRCLIB → YouTube Music → NetEase → embedded tags. A line-synced hit keeps looking
        // for word timing; cached line-only songs are re-checked every few days.
        // Emby (what Symfonium shows) is authoritative: asked before the cache, and its hit wins.
        sources = listOf(
            EmbyLyricsSource(
                userAgent,
                server = { settings.settings.value.embyServer },
                apiKey = { settings.settings.value.embyApiKey },
                switchedToOnline = { settings.onlineLyricsSongs.value },
            ),
            BetterLyricsSource(userAgent),
            PaxsenixSource(userAgent),
            UnisonSource(userAgent),
            LyricsPlusSource(userAgent) { settings.settings.value.lyricsPlusServer },
            LrclibLyricsSource(LrclibClient(userAgent)),
            YouTubeMusicSource(userAgent),
            NetEaseSource(userAgent),
            EmbeddedLyricsSource(app),
        ),
    )

    val nowPlaying = NowPlayingSession(
        observer = sessionObserver,
        pipeline = LyricsPipeline(repository, debounceMs = 400),
        connectivity = ConnectivityObserver(app),
        artworkLoader = artworkLoader,
        settings = settings,
        outputRoute = outputRoute.route,
        scope = appScope,
    )

    val carPrompt = CarLyricsPrompt(app, nowPlaying, settings, appScope)
}
