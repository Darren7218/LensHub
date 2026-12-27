package com.lenshub.domain.logic

import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.BackupValidationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupClassifierTest {

    @Test
    fun detectsEncryptedMoneyLensAndCarLensHeaders() {
        val ml = byteArrayOf(77, 76, 66, 1) + ByteArray(64)
        val mlRes = BackupClassifier.inspect("MoneyLens-auto.moneylens", ml)
        assertEquals("moneylens", mlRes.appId)
        assertEquals(BackupFormatKind.MONEYLENS, mlRes.format)
        assertTrue(mlRes.isEncrypted)
        assertEquals(BackupValidationStatus.ENCRYPTED_HEADER_OK, mlRes.status)

        val cl = "CLENC1".toByteArray(StandardCharsets.UTF_8) + ByteArray(48)
        val clRes = BackupClassifier.inspect("carlens_backup.zip", cl)
        assertEquals("carlens", clRes.appId)
        assertEquals(BackupFormatKind.CARLENS, clRes.format)
        assertTrue(clRes.isEncrypted)
        assertEquals(BackupValidationStatus.ENCRYPTED_HEADER_OK, clRes.status)
    }

    @Test
    fun verifiesMoneyLensPlainZipAndDetectsTamperedReceipt() {
        val receipt = "fake-jpeg-data".toByteArray(StandardCharsets.UTF_8)
        val receiptHash = BackupClassifier.sha256Hex(receipt)
        val validZip = zipOf(
            "manifest.json" to """{"format":2,"currency":"MYR"}""".toByteArray(),
            "state.json" to """{"transactions":[],"receipts":[],"drafts":[]}""".toByteArray(),
            "receipts/$receiptHash.jpg" to receipt
        )
        val ok = BackupClassifier.inspect("backup.zip", validZip)
        assertEquals("moneylens", ok.appId)
        assertEquals(BackupValidationStatus.VALID, ok.status)
        assertFalse(ok.isEncrypted)

        val badZip = zipOf(
            "manifest.json" to """{"format":2,"currency":"MYR"}""".toByteArray(),
            "state.json" to """{"transactions":[],"receipts":[],"drafts":[]}""".toByteArray(),
            "receipts/$receiptHash.jpg" to "tampered!".toByteArray()
        )
        val bad = BackupClassifier.inspect("backup.zip", badZip)
        assertEquals(BackupValidationStatus.INVALID, bad.status)
    }

    @Test
    fun verifiesCarLensPlainZip() {
        val zip = zipOf(
            "manifest.json" to """{"formatVersion":1,"schemaVersion":5,"isEncrypted":false,"vehicles":["Saga"],"recordCounts":{"fuel":12,"services":3}}""".toByteArray(),
            "data.json" to """{"vehicles":[]}""".toByteArray()
        )
        val res = BackupClassifier.inspect("carlens.zip", zip)
        assertEquals("carlens", res.appId)
        assertEquals(BackupValidationStatus.VALID, res.status)
        assertTrue(res.summary.contains("12 fuel"))
    }

    @Test
    fun verifiesJsonSchemasForDealCareerAndBatteryLens() {
        val deal = BackupClassifier.inspect(
            "deallens.json",
            """{"version":1,"exportedAt":"2026-12-01T00:00:00Z","products":[{}],"vouchers":[{},{}],"scenarios":[],"purchases":[{}]}""".toByteArray()
        )
        assertEquals("deallens", deal.appId)
        assertEquals(BackupValidationStatus.VALID, deal.status)

        val career = BackupClassifier.inspect(
            "career.json",
            """{"version":2,"exportedAtEpoch":1700000000,"applications":[{}],"interviews":[],"offers":[],"currencies":[]}""".toByteArray()
        )
        assertEquals("careerlens", career.appId)
        assertEquals(BackupValidationStatus.VALID, career.status)

        val battery = BackupClassifier.inspect(
            "battery.json",
            """{"format":"batterylens-backup","schemaVersion":1,"sessions":[{},{}],"trends":[{}]}""".toByteArray()
        )
        assertEquals("batterylens", battery.appId)
        assertEquals(BackupValidationStatus.VALID, battery.status)
    }

    @Test
    fun rejectsZipSlipEntry() {
        val malicious = zipOf("../evil.txt" to "nope".toByteArray())
        assertEquals(BackupValidationStatus.INVALID, BackupClassifier.inspect("evil.zip", malicious).status)

        val nested = zipOf("sub/../../evil.txt" to "nope".toByteArray())
        assertEquals(BackupValidationStatus.INVALID, BackupClassifier.inspect("nested.zip", nested).status)

        val driveLetter = zipOf("C:/evil.txt" to "nope".toByteArray())
        assertEquals(BackupValidationStatus.INVALID, BackupClassifier.inspect("drive.zip", driveLetter).status)
    }

    @Test
    fun mlbMagicTakesPrecedenceOverZipExtensionAndDoubleDotsAllowedInFilename() {
        val mlAsZipName = byteArrayOf(77, 76, 66, 1) + ByteArray(64)
        val res = BackupClassifier.inspect("MoneyLens-backup-2026.zip", mlAsZipName)
        assertEquals("moneylens", res.appId)
        assertEquals(BackupFormatKind.MONEYLENS, res.format)
        assertTrue(res.isEncrypted)
        assertEquals(BackupValidationStatus.ENCRYPTED_HEADER_OK, res.status)

        val benignZip = zipOf(
            "manifest.json" to """{"formatVersion":1,"schemaVersion":2,"isEncrypted":false,"vehicles":["Myvi"],"recordCounts":{"fuel":1,"services":0}}""".toByteArray(),
            "data.json" to """{"vehicles":[]}""".toByteArray(),
            "attachments/note..v2.txt" to "ok".toByteArray()
        )
        assertEquals(BackupValidationStatus.VALID, BackupClassifier.inspect("carlens.zip", benignZip).status)
    }

    @Test
    fun inspectStreamMatchesInMemoryInspectorAndHashesCorrectly() {
        val receipt = "stream-receipt-bytes".toByteArray(StandardCharsets.UTF_8)
        val receiptHash = BackupClassifier.sha256Hex(receipt)
        val zip = zipOf(
            "manifest.json" to """{"format":2,"currency":"MYR"}""".toByteArray(),
            "state.json" to """{"transactions":[],"receipts":[],"drafts":[]}""".toByteArray(),
            "receipts/$receiptHash.jpg" to receipt
        )
        val streamed = BackupClassifier.inspectStream("money.zip") { zip.inputStream() }!!
        assertEquals("moneylens", streamed.inspection.appId)
        assertEquals(BackupValidationStatus.VALID, streamed.inspection.status)
        assertEquals(BackupClassifier.sha256Hex(zip), streamed.sha256Hex)
        assertEquals(zip.size.toLong(), streamed.bytesRead)
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
