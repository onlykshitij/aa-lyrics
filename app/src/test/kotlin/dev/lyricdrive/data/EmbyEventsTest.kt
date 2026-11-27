package dev.lyricdrive.data

import dev.lyricdrive.data.remote.EmbyLyricsSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EmbyEventsTest {
    @Test
    fun `timed events become LRC, untimed ones plain text`() {
        val timed = """{"TrackEvents":[{"Text":"First invented line","StartPositionTicks":6900000},{"Text":"Second line","StartPositionTicks":625400000}]}"""
        assertEquals("[00:00.69]First invented line\n[01:02.54]Second line", EmbyLyricsSource.eventsToRaw(timed)!!.synced)

        val untimed = """{"TrackEvents":[{"Text":"one","StartPositionTicks":0},{"Text":"two","StartPositionTicks":0}]}"""
        val plain = EmbyLyricsSource.eventsToRaw(untimed)!!
        assertNull(plain.synced)
        assertEquals("one\ntwo", plain.plain)
        assertNull(EmbyLyricsSource.eventsToRaw("""{"TrackEvents":[]}"""))
    }
}
