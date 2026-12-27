package com.lenshub.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryKeyTest {

    @Test
    fun generatedKeyHasCanonicalFormatAndIsValid() {
        val key = RecoveryKey.generate()
        assertTrue("Expected LENS-XXXXX-... format, got $key", key.matches(Regex("""^LENS-[0-9A-HJKMNP-TV-Z]{5}(-[0-9A-HJKMNP-TV-Z]{5}){4}$""")))
        assertTrue(RecoveryKey.isValid(key))
    }

    @Test
    fun generatedKeysAreUnique() {
        val keys = (1..20).map { RecoveryKey.generate() }.toSet()
        assertEquals(20, keys.size)
        assertNotEquals(RecoveryKey.generate(), RecoveryKey.generate())
    }

    @Test
    fun normalizeHandlesLowercaseSpacesNoDashesAndCrockfordSubstitutions() {
        val raw = "lens oilab 23456 789ab cdefg hjkmn"
        val normalized = RecoveryKey.normalize(raw)
        assertNotNull(normalized)
        assertTrue(normalized!!.startsWith("LENS-011AB-"))
        assertEquals(normalized, RecoveryKey.normalize(normalized.replace("-", "").lowercase()))
    }

    @Test
    fun normalizeAcceptsWithoutPrefix() {
        val generated = RecoveryKey.generate()
        val bare = generated.removePrefix("LENS-").replace("-", "")
        assertEquals(generated, RecoveryKey.normalize(bare))
    }

    @Test
    fun invalidKeysAreRejected() {
        assertNull(RecoveryKey.normalize(""))
        assertNull(RecoveryKey.normalize("TOO-SHORT"))
        assertNull(RecoveryKey.normalize("LENS-UUUUU-UUUUU-UUUUU-UUUUU-UUUUU"))
        assertFalse(RecoveryKey.isValid("password123"))
    }

    @Test
    fun recoveryKitTextContainsKeyAndInstructions() {
        val key = RecoveryKey.generate()
        val kit = RecoveryKey.formatKitText(key, "Galaxy S25", "2026-12-27T00:00:00Z")
        assertTrue(kit.contains(key))
        assertTrue(kit.contains("Galaxy S25"))
        assertTrue(kit.contains("lensdeck.ps1 unpack"))
    }
}
