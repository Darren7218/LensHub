package com.lenshub.domain.logic

import com.lenshub.domain.model.BackupArtifact
import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.BackupValidationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupDiffInspectorTest {

    private fun art(
        name: String,
        size: Long,
        sha: String,
        enc: Boolean = false,
        schema: String? = "2"
    ) = BackupArtifact("id_$name", "deallens", BackupFormatKind.DEALLENS, name, "uri:$name", name, size, 1000L, sha, enc, BackupValidationStatus.VALID, "", schema)

    @Test
    fun detectsIdenticalHash() {
        val a = art("a.json", 100, "abc")
        val b = art("b.json", 100, "abc")
        val diff = BackupDiffInspector.compare(a, b) { null }
        assertTrue(diff.isIdenticalHash)
        assertEquals(0L, diff.sizeDeltaBytes)
    }

    @Test
    fun diffsJsonArrayCounts() {
        val oldJson = """{"products":[1,2],"vouchers":[1]}""".toByteArray(StandardCharsets.UTF_8)
        val newJson = """{"products":[1,2,3,4],"vouchers":[]}""".toByteArray(StandardCharsets.UTF_8)
        val diff = BackupDiffInspector.compare(art("new.json", newJson.size.toLong(), "h2"), art("old.json", oldJson.size.toLong(), "h1")) {
            ByteArrayInputStream(if (it.fileName == "new.json") newJson else oldJson)
        }
        assertFalse(diff.isIdenticalHash)
        assertTrue(diff.itemDeltaLines.any { it == "products: 4 (+2)" })
        assertTrue(diff.itemDeltaLines.any { it == "vouchers: 0 (-1)" })
    }

    @Test
    fun diffsZipEntriesAndReceipts() {
        val oldZip = zipOf("manifest.json", "receipts/a.jpg")
        val newZip = zipOf("manifest.json", "receipts/a.jpg", "receipts/b.jpg", "ledger.json")
        val diff = BackupDiffInspector.compare(art("new.zip", newZip.size.toLong(), "z2"), art("old.zip", oldZip.size.toLong(), "z1")) {
            ByteArrayInputStream(if (it.fileName == "new.zip") newZip else oldZip)
        }
        assertTrue(diff.itemDeltaLines.any { it.contains("ZIP entries: 4 (+2)") })
        assertTrue(diff.itemDeltaLines.any { it.contains("Receipts/media: 2 (+1)") })
    }

    @Test
    fun skipsContentDiffWhenEncrypted() {
        val diff = BackupDiffInspector.compare(art("n.enc", 500, "h2", enc = true), art("o.enc", 400, "h1", enc = true)) { null }
        assertTrue(diff.itemDeltaLines.first().contains("Encrypted archive"))
        assertEquals(100L, diff.sizeDeltaBytes)
    }

    @Test
    fun flagsSchemaVersionChange() {
        val diff = BackupDiffInspector.compare(art("n.json", 100, "h2", schema = "3"), art("o.json", 100, "h1", schema = "2")) { null }
        assertTrue(diff.schemaChanged)
        assertEquals("3", diff.newerSchema)
        assertEquals("2", diff.olderSchema)
    }

    private fun zipOf(vararg entries: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { name ->
                zos.putNextEntry(ZipEntry(name))
                zos.write("x".toByteArray())
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
