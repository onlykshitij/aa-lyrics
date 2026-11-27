package dev.lyricdrive.data.remote

import dev.lyricdrive.core.domain.LyricsSource
import dev.lyricdrive.core.domain.SourceResult
import dev.lyricdrive.core.lrc.LrcParser
import dev.lyricdrive.core.match.Candidate
import dev.lyricdrive.core.match.MatchScorer
import dev.lyricdrive.core.match.TrackNormalizer
import dev.lyricdrive.core.match.TrackQuery
import dev.lyricdrive.core.model.RawLyrics
import dev.lyricdrive.core.model.TrackMetadata
import org.json.JSONObject

/**
 * NetEase Cloud Music (music.163.com, unofficial web API): line-synced LRC with a large catalog,
 * strongest for Chinese, Japanese and Korean music. No account needed; the API can change.
 */
class NetEaseSource(private val userAgent: String) : LyricsSource {
    override val name = "NetEase"

    override suspend fun fetch(track: TrackMetadata): SourceResult = firstHit(track) { q ->
        val search = get("https://music.163.com/api/search/get?" + query("s" to "${q.title} ${q.artist}", "type" to "1", "limit" to "10"))
            ?: return@firstHit null
        for (candidate in rank(q, parseSearch(search)).take(3)) {
            val body = get("https://music.163.com/api/song/lyric?" + query("id" to candidate.payload.toString(), "lv" to "1", "tv" to "-1")) ?: continue
            val lrc = lrcFrom(body) ?: continue
            return@firstHit RawLyrics(lrc, null, false, name, candidate.durationMs ?: track.durationMs)
        }
        null
    }

    private fun get(url: String) = httpGet(url, userAgent, headers = mapOf("Referer" to "https://music.163.com/"))

    companion object {
        /** NetEase puts credits ("作词 : ...", "制作人 : ...") on timed lines; the label is Chinese even for Western songs. */
        private val CREDIT = Regex("""^\[[0-9:.]+\]\s*[^:：\[\]]{0,10}[一-鿿][^:：\[\]]{0,10}[:：]""")
        private const val PURE_MUSIC = "纯音乐"

        internal fun parseSearch(body: String): List<Candidate<Long>> {
            val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
            return (0 until songs.length()).mapNotNull { i ->
                val s = songs.optJSONObject(i) ?: return@mapNotNull null
                val artists = s.optJSONArray("artists")?.let { a -> (0 until a.length()).joinToString(", ") { a.optJSONObject(it)?.optString("name").orEmpty() } }.orEmpty()
                Candidate(s.optString("name"), artists, s.optLong("duration", 0).takeIf { it > 0 }, hasSynced = true, instrumental = false, payload = s.optLong("id"))
            }
        }

        /** Returns null when NetEase has no lyrics or marks the song as instrumental, so other sources still get a turn. */
        internal fun lrcFrom(body: String): String? {
            val root = JSONObject(body)
            if (root.optBoolean("nolyric") || root.optBoolean("uncollected")) return null
            val lrc = root.optJSONObject("lrc")?.optString("lyric").orEmpty()
            if (PURE_MUSIC in lrc) return null
            return lrc.lineSequence().filterNot { CREDIT.containsMatchIn(it) }.joinToString("\n").takeIf(LrcParser::looksLikeLrc)
        }
    }
}

/** Best matches first. The shared scorer accepts a different song by the same artist if it has lyrics, so the title must match too. */
internal fun <T> rank(q: TrackQuery, candidates: List<Candidate<T>>): List<Candidate<T>> =
    candidates
        .filter { TrackNormalizer.similarity(TrackNormalizer.cleanTitle(it.title), q.title) >= 0.6 }
        .filter { MatchScorer.best(q, listOf(it)) != null }
        .sortedByDescending { MatchScorer.score(q, it) }
