package com.lenshub.data.crypto

import com.lenshub.data.repository.BackupExportCoordinator
import com.lenshub.domain.logic.BackupClassifier
import com.lenshub.domain.model.BackupExportAck
import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.LensBundleEntry
import com.lenshub.domain.model.LensBundleManifest
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class LensBundleStressAndCoordinatorTest {

    private fun packBytes(payload: ByteArray, entryName: String, password: String): ByteArray {
        val sha = BackupClassifier.sha256Hex(payload)
        val manifest = LensBundleManifest(
            createdAtMs = 1_700_000_000_000L,
            sourceDevice = "Test S25",
            entries = listOf(
                LensBundleEntry(
                    appId = "moneylens",
                    displayName = "MoneyLens",
                    packageName = "app.moneylens",
                    archiveEntryPath = "backups/moneylens/$entryName",
                    originalFileName = entryName,
                    format = BackupFormatKind.MONEYLENS,
                    isEncrypted = false,
                    sizeBytes = payload.size.toLong(),
                    sha256 = sha,
                    sourceLastModifiedMs = 100L
                )
            )
        )
        val out = ByteArrayOutputStream()
        LensBundleCodec.packStream(
            manifest = manifest,
            sources = listOf(BundleStreamSource(manifest.entries[0]) { ByteArrayInputStream(payload) }),
            password = password.toCharArray(),
            output = out
        )
        return out.toByteArray()
    }

    @Test
    fun largeMultiMegabyteStreamingRoundTripAndVerifyStream() {
        val payload = ByteArray(10 * 1024 * 1024) { (it * 31).toByte() }
        val bundle = packBytes(payload, "large_vault.zip", "LENS-23456-789AB-CDEFG-HJKMN-PQRST")
        val verified = LensBundleCodec.verifyStream(ByteArrayInputStream(bundle), "LENS-23456-789AB-CDEFG-HJKMN-PQRST".toCharArray())
        assertEquals(1, verified.entries.size)
        val opened = LensBundleCodec.unpack(ByteArrayInputStream(bundle), "LENS-23456-789AB-CDEFG-HJKMN-PQRST".toCharArray())
        assertTrue(payload.contentEquals(opened.files["backups/moneylens/large_vault.zip"]))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTamperedHeaderAad() {
        val bundle = packBytes("secret backup".toByteArray(), "a.json", "StrongPass!9")
        bundle[6] = (bundle[6].toInt() xor 0xFF).toByte() // flip salt/AAD bit
        LensBundleCodec.verifyStream(ByteArrayInputStream(bundle), "StrongPass!9".toCharArray())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsFlippedCiphertextBit() {
        val bundle = packBytes("secret backup".toByteArray(), "a.json", "StrongPass!9")
        bundle[bundle.size - 5] = (bundle[bundle.size - 5].toInt() xor 0x01).toByte()
        LensBundleCodec.verifyStream(ByteArrayInputStream(bundle), "StrongPass!9".toCharArray())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTruncatedBundle() {
        val bundle = packBytes("secret backup data 123456".toByteArray(), "a.json", "StrongPass!9")
        val truncated = bundle.copyOf(bundle.size / 2)
        LensBundleCodec.verifyStream(ByteArrayInputStream(truncated), "StrongPass!9".toCharArray())
    }

    @Test
    fun abortCallbackInvokedOnWrongPassword() {
        val bundle = packBytes("payload".toByteArray(), "a.json", "CorrectPass!1")
        val aborted = mutableListOf<String>()
        var threw = false
        try {
            LensBundleCodec.unpackStream(
                input = ByteArrayInputStream(bundle),
                password = "WrongPass!2".toCharArray(),
                openEntryOutput = { ByteArrayOutputStream() },
                onEntryAbort = { aborted.add(it) }
            )
        } catch (_: Exception) {
            threw = true
        }
        assertTrue(threw)
        assertNotNull(aborted)
    }

    @Test
    fun coordinatorCorrelatesAckByRequestId() = runBlocking {
        val coord = BackupExportCoordinator()
        coord.register("req_1", "carlens")
        val waiter = async { coord.awaitResult("req_1", timeoutMs = 2_000L) }
        delay(50)
        coord.complete(BackupExportAck("req_1", "carlens", true, 4096L, "ok", isAnomalous = false))
        val ack = waiter.await()
        assertNotNull(ack)
        assertTrue(ack!!.success)
        assertFalse(ack.isAnomalous)
        assertEquals(4096L, ack.bytesWritten)
    }

    @Test
    fun coordinatorTimesOutCleanly() = runBlocking {
        val coord = BackupExportCoordinator()
        coord.register("req_timeout", "moneylens")
        assertNull(coord.awaitResult("req_timeout", timeoutMs = 60L))
    }

    @Test
    fun coordinatorPropagatesAnomalyFlag() = runBlocking {
        val coord = BackupExportCoordinator()
        coord.register("req_anom", "deallens")
        coord.complete(BackupExportAck("req_anom", "deallens", true, 120L, "shrank 75%", isAnomalous = true))
        val ack = coord.awaitResult("req_anom", timeoutMs = 500L)
        assertNotNull(ack)
        assertTrue(ack!!.isAnomalous)
    }
}
