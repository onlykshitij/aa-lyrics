package dev.lyricdrive.render

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeedsShapingTest {
    @Test
    fun latinTextKeepsTheLetterEffects() {
        assertFalse(needsShaping("Hello there, friend"))
        assertFalse(needsShaping("café déjà vu")) // precomposed accents
        assertFalse(needsShaping("Привет 你好"))
    }

    @Test
    fun textThatNeedsShapingGetsTheSoftWipe() {
        assertTrue(needsShaping("ਸਿੰਘ")) // Gurmukhi vowel sign and tippi
        assertTrue(needsShaping("नमस्ते")) // Devanagari conjunct with virama
        assertTrue(needsShaping("سلام")) // Arabic joins without marks
        assertTrue(needsShaping("café")) // decomposed accent
        assertTrue(needsShaping("hi 🎵")) // emoji: surrogate pair
    }
}
