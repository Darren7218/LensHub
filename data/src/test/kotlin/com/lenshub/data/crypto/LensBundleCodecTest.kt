package com.lenshub.data.crypto

import com.lenshub.domain.logic.BackupClassifier
import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.LensBundleEntry
import com.lenshub.domain.model.LensBundleManifest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class LensBundleCodecTest {

    @Test
    fun roundTripEncryptDecryptSucceedsAndRejectsWrongPasswordOrTamper() {
        val payload = """{"format":"batterylens-backup","schemaVersion":1,"sessions":[],"trends":[]}"""
            .toByteArray(Charsets.UTF_8)
        val sha = BackupClassifier.sha256Hex(payload)
        val entry = LensBundleEntry(
            appId = "batterylens",
            displayName = "BatteryLens",
            packageName = "com.darren.batterylens",
            archiveEntryPath = "backups/batterylens/battery.json",
            originalFileName = "battery.json",
            format = BackupFormatKind.BATTERYLENS,
            isEncrypted = false,
            sizeBytes = payload.size.toLong(),
            sha256 = sha,
            sourceLastModifiedMs = 1766000000000L,
            appVersionName = "3.4",
            summary = "BatteryLens v1"
        )
        val manifest = LensBundleManifest(
            createdAtMs = 1766000000000L,
            sourceDevice = "Galaxy S25",
            entries = listOf(entry)
        )

        val out = ByteArrayOutputStream()
        LensBundleCodec.pack(
            manifest = manifest,
            sources = listOf(BundleSourceFile(entry, payload)),
            password = "StrongPassword123!".toCharArray(),
            output = out
        )
        val encrypted = out.toByteArray()
        assertTrue(LensBundleCodec.isLensBundleHeader(encrypted))

        // Valid decrypt
        val opened = LensBundleCodec.unpack(
            ByteArrayInputStream(encrypted),
            "StrongPassword123!".toCharArray()
        )
        assertEquals("Galaxy S25", opened.manifest.sourceDevice)
        assertEquals(1, opened.manifest.entries.size)
        assertArrayEquals(payload, opened.files[entry.archiveEntryPath])

        // Wrong password rejected
        try {
            LensBundleCodec.unpack(ByteArrayInputStream(encrypted), "WrongPassword999!".toCharArray())
            fail("Expected failure for wrong password")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // Tampered ciphertext rejected
        val tampered = encrypted.copyOf()
        tampered[tampered.size - 5] = (tampered[tampered.size - 5].toInt() xor 0xFF).toByte()
        try {
            LensBundleCodec.unpack(ByteArrayInputStream(tampered), "StrongPassword123!".toCharArray())
            fail("Expected failure for tampered ciphertext")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsShortPassword() {
        val manifest = LensBundleManifest(createdAtMs = 0L, entries = emptyList())
        LensBundleCodec.pack(manifest, emptyList(), "short".toCharArray(), ByteArrayOutputStream())
    }

    @Test
    fun streamingPackAndUnpackHandlesMultipleEntriesAndAbortCallback() {
        val a = """{"a":1}""".toByteArray(Charsets.UTF_8)
        val b = """{"b":"note..v2"}""".toByteArray(Charsets.UTF_8)
        val entryA = LensBundleEntry(
            "deallens", "DealLens", "com.deallens.app", "backups/deallens/a.json",
            "a.json", BackupFormatKind.DEALLENS, false, a.size.toLong(),
            BackupClassifier.sha256Hex(a), 100L, "1.0.0", "a"
        )
        val entryB = LensBundleEntry(
            "batterylens", "BatteryLens", "com.darren.batterylens", "backups/batterylens/note..v2.json",
            "note..v2.json", BackupFormatKind.BATTERYLENS, false, b.size.toLong(),
            BackupClassifier.sha256Hex(b), 200L, "3.4", "b"
        )
        val manifest = LensBundleManifest(createdAtMs = 300L, sourceDevice = "S25", entries = listOf(entryA, entryB))

        val out = ByteArrayOutputStream()
        LensBundleCodec.packStream(
            manifest = manifest,
            sources = listOf(
                BundleStreamSource(entryA) { ByteArrayInputStream(a) },
                BundleStreamSource(entryB) { ByteArrayInputStream(b) }
            ),
            password = "StreamPassword123".toCharArray(),
            output = out
        )

        val extracted = linkedMapOf<String, ByteArrayOutputStream>()
        val aborted = mutableListOf<String>()
        val opened = LensBundleCodec.unpackStream(
            input = ByteArrayInputStream(out.toByteArray()),
            password = "StreamPassword123".toCharArray(),
            openEntryOutput = { path -> ByteArrayOutputStream().also { extracted[path] = it } },
            onEntryAbort = { path -> aborted.add(path) }
        )
        assertEquals(2, opened.entries.size)
        assertTrue(aborted.isEmpty())
        assertArrayEquals(a, extracted[entryA.archiveEntryPath]?.toByteArray())
        assertArrayEquals(b, extracted[entryB.archiveEntryPath]?.toByteArray())
    }
}
