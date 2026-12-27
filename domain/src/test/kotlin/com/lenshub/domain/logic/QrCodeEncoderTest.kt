package com.lenshub.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeEncoderTest {

    @Test
    fun encodesShortPayloadIntoVersion1Matrix() {
        val m = QrCodeEncoder.encode("HELLO")
        assertEquals(21, m.size)
        assertEquals(21 * 21, m.modules.size)
    }

    @Test
    fun drawsAllThreeFinderPatterns() {
        val m = QrCodeEncoder.encode("LENS-12345-ABCDE-67890-FGHJK-MNPQR")
        // Top-left, top-right, bottom-left 7x7 finder corners must be dark
        assertTrue(m.get(0, 0))
        assertTrue(m.get(3, 3))
        assertTrue(m.get(6, 6))
        assertTrue(m.get(m.size - 1, 0))
        assertTrue(m.get(m.size - 4, 3))
        assertTrue(m.get(0, m.size - 1))
        assertTrue(m.get(3, m.size - 4))
        // White inner ring check
        assertFalse(m.get(1, 1))
        assertFalse(m.get(5, 5))
    }

    @Test
    fun timingPatternAlternates() {
        val m = QrCodeEncoder.encode("""{"url":"https://192.168.1.25:41234","pin":"123456"}""")
        assertTrue(m.get(8, 6))
        assertFalse(m.get(9, 6))
        assertTrue(m.get(10, 6))
    }

    @Test
    fun encodingIsDeterministic() {
        val a = QrCodeEncoder.encode("https://lenshub.local:443")
        val b = QrCodeEncoder.encode("https://lenshub.local:443")
        assertEquals(a, b)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPayloadOverMaxCapacity() {
        QrCodeEncoder.encode("x".repeat(200))
    }
}
