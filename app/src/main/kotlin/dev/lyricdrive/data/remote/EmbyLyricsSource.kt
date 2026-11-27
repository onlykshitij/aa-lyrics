package dev.lyricdrive.data.remote

import android.util.Log
import dev.lyricdrive.core.domain.LyricsSource
import dev.lyricdrive.core.domain.SourceResult
import dev.lyricdrive.core.match.Candidate
import dev.lyricdrive.core.match.MatchScorer
import dev.lyricdrive.core.match.TrackNormalizer
import dev.lyricdrive.core.model.RawLyrics
import dev.lyricdrive.core.model.TrackMetadata
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Lyrics from the user's Emby server, the same ones Symfonium shows. Emby exposes lyrics
 * (sidecar .lrc or embedded tags) as subtitle streams on the audio item.
 */
class EmbyLyricsSource(
    private val userAgent: String,
    private val server: () -> String,
    private val apiKey: () -> String,
    private val switchedToOnline: () -> Set<String>,
) : LyricsSource {
    override val name = NAME
    override val authoritative = true

    override fun enabledFor(track: TrackMetadata) =
        server().isNotBlank() && apiKey().isNotBlank() && TrackNormalizer.cacheKey(track) !in switchedToOnline()

    override suspend fun fetch(track: TrackMetadata): SourceResult = withContext(Dispatchers.IO) {
        val root = server().trim().trimEnd('/').let { if (it.endsWith("/emby")) it else "$it/emby" }
        try {
            Log.d(TAG, "lookup \"${track.title}\" / ${track.artist} mediaId=${track.mediaId}")
            val search = "$root/Items?Recursive=true&IncludeItemTypes=Audio&Fields=MediaStreams,MediaSources&Limit=30&SearchTerm=" +
                URLEncoder.encode(track.title, "UTF-8")
            val items = JSONObject(get(search) ?: return@withContext SourceResult.Miss).optJSONArray("Items") ?: JSONArray()
            val query = TrackNormalizer.queries(track).first()
            val candidates = (0 until items.length()).map { items.getJSONObject(it) }
                // The shared scorer accepts same-artist, different-title hits; Emby must match the title.
                .filter { TrackNormalizer.similarity(TrackNormalizer.cleanTitle(it.optString("Name")), query.title) >= 0.6 }
                .map { Candidate(it.optString("Name"), artistOf(it), it.optLong("RunTimeTicks") / 10_000, false, false, it) }
            val item = MatchScorer.best(query, candidates)
                ?: return@withContext SourceResult.Miss.also { Log.d(TAG, "no item match among ${items.length()}") }
            val (sourceId, index) = lyricsStream(item)
                ?: return@withContext SourceResult.Miss.also { Log.d(TAG, "item ${item.optString("Id")} has no lyrics stream") }
            val base = "$root/Items/${item.optString("Id")}/$sourceId/Subtitles/$index/Stream"
            // .lrc returns an external .lrc file as-is (keeps word timing); embedded lyrics only convert to .js.
            val raw = get("$base.lrc")?.let { lrcToRaw(it) } ?: get("$base.js")?.let { eventsToRaw(it) }
            Log.d(TAG, "item ${item.optString("Id")} stream $index -> ${if (raw == null) "empty" else if (raw.synced != null) "synced" else "plain"}")
            if (raw == null) SourceResult.Miss else SourceResult.Hit(raw)
        } catch (e: IOException) {
            Log.d(TAG, "unreachable: ${e.javaClass.simpleName} ${e.message}")
            SourceResult.Error(e, retryable = true)
        } catch (e: JSONException) {
            Log.d(TAG, "unexpected response: ${e.message}")
            SourceResult.Miss
        }
    }

    private fun artistOf(item: JSONObject): String =
        item.optJSONArray("Artists")?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it) } }
            ?.takeIf { it.isNotBlank() } ?: item.optString("AlbumArtist")

    /** Lyrics stream (media source id, stream index): an .lrc file first, else embedded lyrics. */
    private fun lyricsStream(item: JSONObject): Pair<String, Int>? {
        val source = item.optJSONArray("MediaSources")?.optJSONObject(0)
        val streams = source?.optJSONArray("MediaStreams") ?: item.optJSONArray("MediaStreams") ?: return null
        val subtitles = (0 until streams.length()).map { streams.getJSONObject(it) }.filter { it.optString("Type") == "Subtitle" }
        val pick = subtitles.firstOrNull { it.optString("Codec").equals("lrc", ignoreCase = true) } ?: subtitles.firstOrNull() ?: return null
        return (source?.optString("Id")?.takeIf { it.isNotBlank() } ?: item.optString("Id")) to pick.optInt("Index")
    }

    private fun lrcToRaw(text: String): RawLyrics? = when {
        text.isBlank() -> null
        TIMESTAMP.containsMatchIn(text) -> RawLyrics(text, null, false, NAME)
        else -> RawLyrics(null, text, false, NAME)
    }

    private fun get(url: String): String? {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("X-Emby-Token", apiKey().trim())
            setRequestProperty("Accept", "application/json")
        }
        try {
            return when (val code = connection.responseCode) {
                // Emby's subtitle output starts with a UTF-8 BOM, which org.json rejects.
                HttpURLConnection.HTTP_OK -> connection.inputStream.bufferedReader().use { it.readText() }.removePrefix("\uFEFF")
                in 400..499 -> null.also { Log.d(TAG, "HTTP $code for ${url.substringBefore('?')}") }
                else -> throw HttpStatusException(code)
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val NAME = "Emby"
        private const val TAG = "LyricDrive/Emby"
        private val TIMESTAMP = Regex("""\[\d+:\d{2}""")

        /** Emby's JSON subtitle format (`TrackEvents` in 100 ns ticks) → LRC, or plain text when untimed. */
        fun eventsToRaw(json: String): RawLyrics? {
            val events = JSONObject(json).optJSONArray("TrackEvents") ?: return null
            val lines = (0 until events.length()).map { events.getJSONObject(it) }
                .map { it.optLong("StartPositionTicks") / 10_000 to it.optString("Text").replace("\r", "") }
            if (lines.isEmpty()) return null
            if (lines.all { it.first == 0L }) {
                return RawLyrics(null, lines.joinToString("\n") { it.second }, false, NAME)
            }
            val lrc = lines.joinToString("\n") { (ms, text) ->
                String.format(Locale.ROOT, "[%02d:%02d.%02d]%s", ms / 60_000, ms / 1000 % 60, ms % 1000 / 10, text.replace("\n", " "))
            }
            return RawLyrics(lrc, null, false, NAME)
        }
    }
}
