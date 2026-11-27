package dev.lyricdrive.car

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.car.app.connection.CarConnection
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarPendingIntent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.lyricdrive.LyricDriveApp
import dev.lyricdrive.R
import dev.lyricdrive.core.match.TrackNormalizer
import dev.lyricdrive.core.model.TrackMetadata
import dev.lyricdrive.data.settings.AndroidAutoMode
import dev.lyricdrive.data.settings.SettingsRepository
import dev.lyricdrive.domain.NowPlayingSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * On Android Auto, asks "Open lyrics?" (Yes / No) on the car screen when a song starts playing
 * and LyricDrive isn't showing. Android Auto doesn't let apps open themselves, so this is the
 * closest thing to "open by default". After No it stays quiet until the phone reconnects.
 */
class CarLyricsPrompt(
    private val app: Application,
    nowPlaying: NowPlayingSession,
    private val settings: SettingsRepository,
    scope: CoroutineScope,
) {
    /** Set by the car screen while it is on the display. */
    var carScreenVisible = false
        set(value) {
            field = value
            if (value) cancel()
        }

    private var projecting = false
    private var declined = false
    private var askedFor: String? = null

    init {
        app.getSystemService(NotificationManager::class.java).createNotificationChannel(
            // Low on the phone; the car side is raised to high through CarAppExtender.
            NotificationChannel(CHANNEL, app.getString(R.string.prompt_channel), NotificationManager.IMPORTANCE_LOW),
        )
        CarConnection(app).type.observeForever { type ->
            projecting = type == CarConnection.CONNECTION_TYPE_PROJECTION
            if (!projecting) {
                declined = false
                askedFor = null
                cancel()
            }
        }
        combine(nowPlaying.track, nowPlaying.snapshot.map { it.isPlaying }.distinctUntilChanged()) { track, playing -> track to playing }
            .onEach { (track, playing) -> if (track != null && playing) maybeAsk(track) }
            .launchIn(scope)
    }

    private fun maybeAsk(track: TrackMetadata) {
        val key = TrackNormalizer.cacheKey(track)
        if (!projecting || declined || carScreenVisible || key == askedFor) return
        val fullScreen = when (settings.settings.value.androidAutoMode) {
            AndroidAutoMode.BESIDE_MAPS -> false
            AndroidAutoMode.FULL_SCREEN -> true
            AndroidAutoMode.MEDIA_PLAYER -> return
        }
        askedFor = key
        // Always the weather twin: Android Auto opens that one for this notification anyway.
        val target = Intent().setComponent(ComponentName(app, LyricsWeatherCarAppService::class.java))
            .putExtra(LyricsCarSession.EXTRA_OPEN_FULL_SCREEN, fullScreen)
        val open = CarPendingIntent.getCarApp(app, 0, target, 0)
        val no = PendingIntent.getBroadcast(app, 1, Intent(app, NoReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        val title = app.getString(R.string.prompt_title)
        val text = "${track.title} · ${track.artist}"
        val notification = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_lyrics)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setTimeoutAfter(TIMEOUT_MS)
            .extend(
                CarAppExtender.Builder()
                    .setContentTitle(title)
                    .setContentText(text)
                    .setSmallIcon(R.drawable.ic_lyrics)
                    .setContentIntent(open)
                    .addAction(R.drawable.ic_lyrics, app.getString(R.string.prompt_yes), open)
                    .addAction(R.drawable.ic_close, app.getString(R.string.prompt_no), no)
                    .setImportance(NotificationManager.IMPORTANCE_HIGH)
                    .build(),
            )
            .build()
        try {
            NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Notification permission not granted: no prompt.
        }
    }

    fun decline() {
        declined = true
        cancel()
    }

    private fun cancel() = NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)

    /** The car prompt's "No". */
    class NoReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            (context.applicationContext as LyricDriveApp).graph.carPrompt.decline()
        }
    }

    private companion object {
        const val CHANNEL = "car_open_lyrics"
        const val NOTIFICATION_ID = 4711
        const val TIMEOUT_MS = 30_000L
    }
}
