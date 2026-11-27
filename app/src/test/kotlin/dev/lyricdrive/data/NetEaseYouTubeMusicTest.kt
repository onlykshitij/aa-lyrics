package dev.lyricdrive.data

import dev.lyricdrive.core.match.Candidate
import dev.lyricdrive.core.match.TrackQuery
import dev.lyricdrive.data.remote.NetEaseSource
import dev.lyricdrive.data.remote.YouTubeMusicSource
import dev.lyricdrive.data.remote.rank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Fixtures use invented lyrics only. */
@RunWith(RobolectricTestRunner::class)
class NetEaseYouTubeMusicTest {
    @Test
    fun `netease drops credit lines and skips missing or instrumental lyrics`() {
        val body = """{"lrc":{"lyric":"[00:00.000] 制作人 : Someone\n[00:01.000] 作词 : Someone\n[00:13.50]Paper boats at dawn\n[00:16.20]Rivers made of chalk"},"code":200}"""
        assertEquals("[00:13.50]Paper boats at dawn\n[00:16.20]Rivers made of chalk", NetEaseSource.lrcFrom(body))
        assertNull(NetEaseSource.lrcFrom("""{"nolyric":true,"code":200}"""))
        assertNull(NetEaseSource.lrcFrom("""{"lrc":{"lyric":"[00:00.00] 纯音乐，请欣赏"},"code":200}"""))
    }

    @Test
    fun `netease search results become candidates`() {
        val body = """{"result":{"songs":[{"id":42,"name":"Paper Boats","duration":201000,"artists":[{"name":"Alpha"},{"name":"Beta"}]}]},"code":200}"""
        val c = NetEaseSource.parseSearch(body).single()
        assertEquals(Triple("Paper Boats", "Alpha, Beta", 201_000L), Triple(c.title, c.artist, c.durationMs))
        assertEquals(42L, c.payload)
    }

    @Test
    fun `youtube music timed lyrics become LRC with breaks as empty lines`() {
        val browse = """{"contents":{"elementRenderer":{"newElement":{"type":{"componentType":{"model":{"timedLyricsModel":{"lyricsData":{"timedLyricsData":[
            {"lyricLine":"♪","cueRange":{"startTimeMilliseconds":"0"}},
            {"lyricLine":"Paper boats at dawn","cueRange":{"startTimeMilliseconds":"13520"}},
            {"lyricLine":"Rivers made of chalk","cueRange":{"startTimeMilliseconds":"62040"}}]}}}}}}}}}"""
        assertEquals("[00:00.00]\n[00:13.52]Paper boats at dawn\n[01:02.04]Rivers made of chalk", YouTubeMusicSource.timedLrc(browse))
        assertNull(YouTubeMusicSource.timedLrc("""{"contents":{}}"""))
    }

    @Test
    fun `youtube music finds the lyrics tab and parses song search`() {
        val next = """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[
            {"tabRenderer":{"title":"Up next"}},{"tabRenderer":{"endpoint":{"browseEndpoint":{"browseId":"MPLYt_abc"}}}}]}}}}}"""
        assertEquals("MPLYt_abc", YouTubeMusicSource.lyricsBrowseId(next))
        val search = """{"contents":{"x":[{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"AAAAAAAAAAA"},"flexColumns":[
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Paper Boats"}]}}},
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Alpha"},{"text":" • "},{"text":"Harbour"},{"text":" • "},{"text":"3:21"}]}}}]}}]}}"""
        val c = YouTubeMusicSource.parseSearch(search).single()
        assertEquals(listOf("Paper Boats", "Alpha", "AAAAAAAAAAA"), listOf(c.title, c.artist, c.payload))
        assertEquals(201_000L, c.durationMs)
    }

    @Test
    fun `ranking rejects another song by the same artist`() {
        val q = TrackQuery("Paper Boats", "Alpha", null, 201_000)
        val other = Candidate("Chalk Rivers", "Alpha", 201_000L, hasSynced = true, instrumental = false, payload = 1)
        val same = Candidate("Paper Boats", "Alpha", 202_000L, hasSynced = true, instrumental = false, payload = 2)
        assertEquals(listOf(2), rank(q, listOf(other, same)).map { it.payload })
    }
}
