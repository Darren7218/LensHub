package com.lenshub.domain.logic

import com.lenshub.domain.model.BackupArtifact
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

data class BackupDiffReport(
    val appId: String,
    val newerFile: String,
    val olderFile: String,
    val sizeDeltaBytes: Long,
    val schemaChanged: Boolean,
    val newerSchema: String?,
    val olderSchema: String?,
    val itemDeltaLines: List<String>,
    val isIdenticalHash: Boolean
)

/**
 * Pure-JVM backup snapshot diff inspector.
 * Compares metadata, ZIP entry counts, and top-level JSON collection counts between two backups.
 */
object BackupDiffInspector {

    private val json = Json { ignoreUnknownKeys = true }
    private const val MAX_JSON_BYTES = 16 * 1024 * 1024
    private const val MAX_ZIP_ENTRIES = 50_000

    fun compare(
        newer: BackupArtifact,
        older: BackupArtifact,
        openStream: (BackupArtifact) -> InputStream?
    ): BackupDiffReport {
        val deltas = mutableListOf<String>()
        val identical = newer.sha256 == older.sha256
        if (!identical && !newer.isEncrypted && !older.isEncrypted) {
            val lowerNew = newer.fileName.lowercase()
            val lowerOld = older.fileName.lowercase()
            if (lowerNew.endsWith(".zip") && lowerOld.endsWith(".zip")) {
                val nCounts = countZipEntries(openStream(newer))
                val oCounts = countZipEntries(openStream(older))
                if (nCounts != null && oCounts != null) {
                    val totalDelta = nCounts.total - oCounts.total
                    deltas.add("ZIP entries: ${nCounts.total} (${signed(totalDelta)})")
                    if (nCounts.receipts > 0 || oCounts.receipts > 0) {
                        deltas.add("Receipts/media: ${nCounts.receipts} (${signed(nCounts.receipts - oCounts.receipts)})")
                    }
                }
            } else if (lowerNew.endsWith(".json") && lowerOld.endsWith(".json")) {
                val nMap = countJsonArrays(openStream(newer))
                val oMap = countJsonArrays(openStream(older))
                val allKeys = (nMap.keys + oMap.keys).sorted()
                for (k in allKeys) {
                    val nv = nMap[k] ?: 0
                    val ov = oMap[k] ?: 0
                    val d = nv - ov
                    if (d != 0 || nv > 0) {
                        deltas.add("$k: $nv (${signed(d)})")
                    }
                }
            }
        } else if (newer.isEncrypted || older.isEncrypted) {
            deltas.add("Encrypted archive — contents diff requires password inside app")
        } else {
            deltas.add("Identical SHA-256 content")
        }

        return BackupDiffReport(
            appId = newer.appId ?: older.appId ?: "unknown",
            newerFile = newer.fileName,
            olderFile = older.fileName,
            sizeDeltaBytes = newer.sizeBytes - older.sizeBytes,
            schemaChanged = newer.schemaVersion != older.schemaVersion,
            newerSchema = newer.schemaVersion,
            olderSchema = older.schemaVersion,
            itemDeltaLines = deltas,
            isIdenticalHash = identical
        )
    }

    private data class ZipCounts(val total: Int, val receipts: Int)

    private fun countZipEntries(stream: InputStream?): ZipCounts? {
        if (stream == null) return null
        return runCatching {
            ZipInputStream(BufferedInputStream(stream, 16 * 1024)).use { zis ->
                var total = 0
                var receipts = 0
                var entry = zis.nextEntry
                while (entry != null && total < MAX_ZIP_ENTRIES) {
                    if (!entry.isDirectory) {
                        total++
                        val n = entry.name.lowercase()
                        if (n.startsWith("receipts/") || n.startsWith("attachments/") || n.endsWith(".jpg") || n.endsWith(".png")) {
                            receipts++
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
                ZipCounts(total, receipts)
            }
        }.getOrNull()
    }

    private fun countJsonArrays(stream: InputStream?): Map<String, Int> {
        if (stream == null) return emptyMap()
        return runCatching {
            val bytes = stream.use { s ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = s.read(buf)
                    if (n == -1) break
                    total += n
                    if (total > MAX_JSON_BYTES) return emptyMap()
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            val root = json.parseToJsonElement(String(bytes, StandardCharsets.UTF_8))
            val obj = root as? JsonObject ?: return emptyMap()
            val counts = linkedMapOf<String, Int>()
            for ((k, v) in obj) {
                if (v is JsonArray) counts[k] = v.size
                else if (v is JsonObject) {
                    for ((ck, cv) in v) {
                        if (cv is JsonArray) counts["$k.$ck"] = cv.size
                    }
                }
            }
            counts
        }.getOrDefault(emptyMap())
    }

    private fun signed(delta: Int): String = when {
        delta > 0 -> "+$delta"
        else -> "$delta"
    }
}
