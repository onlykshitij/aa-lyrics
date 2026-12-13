package dev.lyricdrive.render

import org.junit.Assert.assertEquals
import org.junit.Test

class MarqueeOffsetTest {
    // 300 px loop at 100 px/s: 2.5 s rest, then 3 s of scrolling, then the cycle repeats.
    @Test
    fun restsThenScrollsOneLoopThenRepeats() {
        assertEquals(0f, marqueeOffset(0, 300f, 100f), 0.01f)
        assertEquals(0f, marqueeOffset(2_499, 300f, 100f), 0.01f)
        assertEquals(150f, marqueeOffset(4_000, 300f, 100f), 0.01f)
        assertEquals(0f, marqueeOffset(5_500, 300f, 100f), 0.01f) // back at rest for the next cycle
        assertEquals(100f, marqueeOffset(5_500 + 3_500, 300f, 100f), 0.01f)
    }
}
