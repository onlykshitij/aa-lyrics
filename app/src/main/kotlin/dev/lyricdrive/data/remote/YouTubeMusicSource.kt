package dev.lyricdrive.data.remote

import dev.lyricdrive.core.domain.LyricsSource
import dev.lyricdrive.core.domain.SourceResult
import dev.lyricdrive.core.match.Candidate
import dev.lyricdrive.core.model.RawLyrics
import dev.lyricdrive.core.model.TrackMetadata
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * YouTube Music's own line-timed lyrics (mostly supplied by Musixmatch), through the unofficial
 * InnerTube API. The video comes from the player's media ID when it is a YouTube video ID (YouTube
 * Music, Metrolist), else from a song search. Only the Android app client gets timed lyrics.
 */
class YouTubeMusicSource(private val userAgent: String) : LyricsSource {
    override val name = "YouTube Music"

    override suspend fun fetch(track: TrackMetadata): SourceResult {
        track.youTubeVideoId?.let { id ->
            val exact = withContext(Dispatchers.IO) { runCatching { lyricsFor(id, track) }.getOrNull() }
            if (exact != null) return SourceResult.Hit(exact)
        }
        return firstHit(track) { q ->
            val search = post("search", WEB, "query" to "${q.title} ${q.artist}", "params" to SONGS_FILTER) ?: return@firstHit null
            for (candidate in rank(q, parseSearch(search)).take(2)) {
                lyricsFor(candidate.payload, track)?.let { return@firstHit it }
            }
            null
        }
    }

    private fun lyricsFor(videoId: String, track: TrackMetadata): RawLyrics? {
        val next = post("next", WEB, "videoId" to videoId) ?: return null
        val browseId = lyricsBrowseId(next) ?: return null
        val browse = post("browse", ANDROID, "browseId" to browseId) ?: return null
        return timedLrc(browse)?.let { RawLyrics(it, null, false, name, track.durationMs) }
    }

    private fun post(endpoint: String, client: Client, vararg fields: Pair<String, String>): String? {
        val body = JSONObject().put("context", JSONObject().put("client", client.json()))
        fields.forEach { (k, v) -> body.put(k, v) }
        val headers = if (client === WEB) mapOf("Origin" to "https://music.youtube.com", "Referer" to "https://music.youtube.com/") else emptyMap()
        return httpPostJson("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false", body.toString(), client.userAgent ?: userAgent, headers)
    }

    private class Client(val name: String, val version: String, val userAgent: String?, val sdk: Int? = null) {
        fun json(): JSONObject = JSONObject().put("clientName", name).put("clientVersion", version).put("hl", "en").put("gl", "US")
            .apply { sdk?.let { put("androidSdkVersion", it) } }
    }

    companion object {
        private val WEB = Client("WEB_REMIX", "1.20241111.01.00", userAgent = null)
        private val ANDROID = Client("ANDROID_MUSIC", "7.21.50", "com.google.android.apps.youtube.music/7.21.50 (Linux; U; Android 11) gzip", sdk = 30)
        /** The "Songs" filter of YouTube Music search. */
        private const val SONGS_FILTER = "EgWKAQIIAWoMEA4QChADEAQQCRAF"
        private val DURATION = Regex("""^(\d+):(\d{2})$""")

        internal fun parseSearch(body: String): List<Candidate<String>> = items(JSONObject(body), "musicResponsiveListItemRenderer").mapNotNull { r ->
            val videoId = r.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val columns = r.optJSONArray("flexColumns") ?: return@mapNotNull null
            val title = columnText(columns, 0) ?: return@mapNotNull null
            // Second column: "Artist • Album • 3:22" (songs filter).
            val details = columnText(columns, 1).orEmpty().split(" • ")
            val duration = details.lastOrNull()?.let { DURATION.find(it.trim()) }?.let { m -> (m.groupValues[1].toLong() * 60 + m.groupValues[2].toLong()) * 1000 }
            Candidate(title, details.firstOrNull().orEmpty(), duration, hasSynced = true, instrumental = false, payload = videoId)
        }

        internal fun lyricsBrowseId(nextBody: String): String? {
            val tabs = JSONObject(nextBody).optJSONObject("contents")?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
                ?.optJSONObject("tabbedRenderer")?.optJSONObject("watchNextTabbedResultsRenderer")?.optJSONArray("tabs") ?: return null
            return (0 until tabs.length()).firstNotNullOfOrNull { i ->
                tabs.optJSONObject(i)?.optJSONObject("tabRenderer")?.optJSONObject("endpoint")?.optJSONObject("browseEndpoint")
                    ?.optString("browseId")?.takeIf { it.startsWith("MPLY") }
            }
        }

        /** Timed lyrics as LRC; "♪" marks an instrumental break and becomes an empty line. Null when the song has none. */
        internal fun timedLrc(browseBody: String): String? {
            val lines = JSONObject(browseBody).optJSONObject("contents")?.optJSONObject("elementRenderer")?.optJSONObject("newElement")
                ?.optJSONObject("type")?.optJSONObject("componentType")?.optJSONObject("model")?.optJSONObject("timedLyricsModel")
                ?.optJSONObject("lyricsData")?.optJSONArray("timedLyricsData") ?: return null
            val lrc = (0 until lines.length()).mapNotNull { i ->
                val line = lines.optJSONObject(i) ?: return@mapNotNull null
                val ms = line.optJSONObject("cueRange")?.optString("startTimeMilliseconds")?.toLongOrNull() ?: return@mapNotNull null
                val text = line.optString("lyricLine").trim().let { if (it == "♪") "" else it }
                String.format(Locale.ROOT, "[%02d:%02d.%02d]%s", ms / 60_000, ms / 1000 % 60, ms % 1000 / 10, text)
            }
            return lrc.takeIf { out -> out.any { !it.endsWith("]") } }?.joinToString("\n")
        }

        private fun columnText(columns: JSONArray, index: Int): String? {
            val runs = columns.optJSONObject(index)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")?.optJSONArray("runs") ?: return null
            return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }.takeIf { it.isNotBlank() }
        }

        /** Every object stored under [key], anywhere in the response. */
        private fun items(node: Any?, key: String): List<JSONObject> = when (node) {
            is JSONObject -> node.optJSONObject(key)?.let { listOf(it) }.orEmpty() +
                node.keys().asSequence().filter { it != key }.flatMap { items(node.opt(it), key) }
            is JSONArray -> (0 until node.length()).flatMap { items(node.opt(it), key) }
            else -> emptyList()
        }
    }
}
