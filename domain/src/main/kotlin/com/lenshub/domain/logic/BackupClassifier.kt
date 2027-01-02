package com.lenshub.domain.logic

import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.BackupValidationStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

data class StreamBackupInspection(
    val inspection: BackupInspectionResult,
    val sha256Hex: String,
    val bytesRead: Long
)

data class BackupInspectionResult(
    val appId: String?,
    val format: BackupFormatKind,
    val isEncrypted: Boolean,
    val status: BackupValidationStatus,
    val summary: String,
    val schemaVersion: String? = null
)

/**
 * Pure-JVM classifier & integrity validator for the exact backup formats written by
 * MoneyLens, CarLens, DealLens, CareerLens, and BatteryLens.
 */
object BackupClassifier {

    private val MONEYLENS_MAGIC = byteArrayOf(77, 76, 66, 1) // "MLB\x01"
    private val CARLENS_MAGIC = "CLENC1".toByteArray(StandardCharsets.UTF_8)
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val RECEIPT_PATH_REGEX = Regex("""^receipts/[a-f0-9]{64}\.jpg$""")
    private const val MAX_ZIP_STREAM_BYTES = 256L * 1024L * 1024L
    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_JSON_INSPECT_BYTES = 16 * 1024 * 1024

    private val json = Json { ignoreUnknownKeys = true }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Zero-OOM streaming backup inspector & single-pass SHA-256 hasher.
     * Uses fixed 32 KB buffers so even 200 MB receipt vaults scan with ~1 MB heap.
     */
    fun inspectStream(
        fileName: String,
        streamProvider: () -> InputStream?
    ): StreamBackupInspection? {
        val lowerName = fileName.lowercase(Locale.ROOT)
        val firstStream = streamProvider() ?: return null
        val md = MessageDigest.getInstance("SHA-256")
        val header = ByteArray(128)
        var headerLen = 0
        var totalBytes = 0L

        DigestInputStream(BufferedInputStream(firstStream, 32 * 1024), md).use { dis ->
            while (headerLen < header.size) {
                val n = dis.read(header, headerLen, header.size - headerLen)
                if (n == -1) break
                headerLen += n
            }
            totalBytes = headerLen.toLong()
            val drainBuf = ByteArray(32 * 1024)
            while (true) {
                val n = dis.read(drainBuf)
                if (n == -1) break
                totalBytes += n
            }
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        val headBytes = header.copyOf(headerLen)

        if (totalBytes == 0L) {
            return StreamBackupInspection(
                BackupInspectionResult(inferAppIdFromFileName(lowerName), BackupFormatKind.NONE, false, BackupValidationStatus.INVALID, "File is empty"),
                sha,
                0L
            )
        }
        if (startsWith(headBytes, MONEYLENS_MAGIC)) {
            val ok = totalBytes >= 50L
            return StreamBackupInspection(
                BackupInspectionResult(
                    "moneylens", BackupFormatKind.MONEYLENS, true,
                    if (ok) BackupValidationStatus.ENCRYPTED_HEADER_OK else BackupValidationStatus.INVALID,
                    if (ok) "Encrypted MoneyLens archive (MLB v1, AES-256-GCM)" else "Truncated MoneyLens encrypted header",
                    "MLB1"
                ),
                sha, totalBytes
            )
        }
        if (startsWith(headBytes, CARLENS_MAGIC)) {
            val ok = totalBytes >= 34L
            return StreamBackupInspection(
                BackupInspectionResult(
                    "carlens", BackupFormatKind.CARLENS, true,
                    if (ok) BackupValidationStatus.ENCRYPTED_HEADER_OK else BackupValidationStatus.INVALID,
                    if (ok) "Encrypted CarLens archive (CLENC1, AES-256-GCM)" else "Truncated CarLens encrypted header",
                    "CLENC1"
                ),
                sha, totalBytes
            )
        }
        if (startsWith(headBytes, ZIP_MAGIC) || lowerName.endsWith(".zip")) {
            val zipStream = streamProvider() ?: return null
            val res = zipStream.use { inspectZipStream(lowerName, BufferedInputStream(it, 32 * 1024)) }
            if (res.format == BackupFormatKind.LEGADO) {
                val stats = streamProvider()?.use { runCatching { LegadoZipInspector.inspect(BufferedInputStream(it, 32 * 1024)) }.getOrNull() }
                if (stats != null) {
                    return StreamBackupInspection(
                        res.copy(summary = stats.toSummary()),
                        sha,
                        totalBytes
                    )
                }
            }
            return StreamBackupInspection(res, sha, totalBytes)
        }
        val firstNonWs = firstNonWhitespaceByte(headBytes)
        if (firstNonWs == '{'.code.toByte() || lowerName.endsWith(".json")) {
            if (totalBytes > MAX_JSON_INSPECT_BYTES) {
                return StreamBackupInspection(
                    BackupInspectionResult(inferAppIdFromFileName(lowerName), BackupFormatKind.NONE, false, BackupValidationStatus.INVALID, "JSON backup exceeds 16 MB inspection limit"),
                    sha, totalBytes
                )
            }
            val jsonStream = streamProvider() ?: return null
            val raw = jsonStream.use { it.readBytes() }
            return StreamBackupInspection(inspectJson(lowerName, String(raw, StandardCharsets.UTF_8)), sha, totalBytes)
        }
        return StreamBackupInspection(
            BackupInspectionResult(inferAppIdFromFileName(lowerName), BackupFormatKind.NONE, false, BackupValidationStatus.UNSUPPORTED, "Unrecognized backup format"),
            sha, totalBytes
        )
    }

    fun inspect(fileName: String, bytes: ByteArray): BackupInspectionResult {
        val lowerName = fileName.lowercase(Locale.ROOT)
        if (bytes.isEmpty()) {
            return BackupInspectionResult(
                appId = inferAppIdFromFileName(lowerName),
                format = BackupFormatKind.NONE,
                isEncrypted = false,
                status = BackupValidationStatus.INVALID,
                summary = "File is empty"
            )
        }

        // 1. MoneyLens encrypted archive ("MLB\x01" + 16B salt + 1B ivLen + 12B IV + AES-GCM)
        if (startsWith(bytes, MONEYLENS_MAGIC)) {
            val validHeader = bytes.size >= 50
            return BackupInspectionResult(
                appId = "moneylens",
                format = BackupFormatKind.MONEYLENS,
                isEncrypted = true,
                status = if (validHeader) BackupValidationStatus.ENCRYPTED_HEADER_OK else BackupValidationStatus.INVALID,
                summary = if (validHeader) {
                    "Encrypted MoneyLens archive (MLB v1, AES-256-GCM)"
                } else {
                    "Truncated MoneyLens encrypted header"
                },
                schemaVersion = "MLB1"
            )
        }

        // 2. CarLens encrypted archive ("CLENC1" + 16B salt + 12B IV + AES-GCM)
        if (startsWith(bytes, CARLENS_MAGIC)) {
            val validHeader = bytes.size >= 34
            return BackupInspectionResult(
                appId = "carlens",
                format = BackupFormatKind.CARLENS,
                isEncrypted = true,
                status = if (validHeader) BackupValidationStatus.ENCRYPTED_HEADER_OK else BackupValidationStatus.INVALID,
                summary = if (validHeader) {
                    "Encrypted CarLens archive (CLENC1, AES-256-GCM)"
                } else {
                    "Truncated CarLens encrypted header"
                },
                schemaVersion = "CLENC1"
            )
        }

        // 3. Plain ZIP archives (MoneyLens v2 plain ZIP, CarLens plain ZIP, or Legado backup ZIP)
        if (startsWith(bytes, ZIP_MAGIC) || lowerName.endsWith(".zip")) {
            val res = inspectZip(lowerName, bytes)
            if (res.format == BackupFormatKind.LEGADO) {
                val stats = runCatching { LegadoZipInspector.inspect(ByteArrayInputStream(bytes)) }.getOrNull()
                if (stats != null) return res.copy(summary = stats.toSummary())
            }
            return res
        }

        // 4. JSON backups (DealLens, CareerLens, BatteryLens, or legacy MoneyLens JSON)
        val trimmedFirstChar = firstNonWhitespaceByte(bytes)
        if (trimmedFirstChar == '{'.code.toByte() || lowerName.endsWith(".json")) {
            if (bytes.size > MAX_JSON_INSPECT_BYTES) {
                return BackupInspectionResult(
                    appId = inferAppIdFromFileName(lowerName),
                    format = BackupFormatKind.NONE,
                    isEncrypted = false,
                    status = BackupValidationStatus.INVALID,
                    summary = "JSON backup exceeds inspection limit"
                )
            }
            return inspectJson(lowerName, String(bytes, StandardCharsets.UTF_8))
        }

        return BackupInspectionResult(
            appId = inferAppIdFromFileName(lowerName),
            format = BackupFormatKind.NONE,
            isEncrypted = false,
            status = BackupValidationStatus.UNSUPPORTED,
            summary = "Unrecognized backup format"
        )
    }

    private fun inspectZip(lowerName: String, bytes: ByteArray): BackupInspectionResult =
        inspectZipStream(lowerName, ByteArrayInputStream(bytes))

    private fun inspectZipStream(lowerName: String, input: InputStream): BackupInspectionResult {
        var manifestBytes: ByteArray? = null
        var hasStateJson = false
        var hasDataJson = false
        var receiptCount = 0
        var attachmentCount = 0
        val legadoMarkers = mutableSetOf<String>()
        var totalExpanded = 0L
        val seenEntries = mutableSetOf<String>()

        try {
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (isUnsafeZipPath(name)) {
                        return BackupInspectionResult(
                            appId = inferAppIdFromFileName(lowerName),
                            format = BackupFormatKind.NONE,
                            isEncrypted = false,
                            status = BackupValidationStatus.INVALID,
                            summary = "Unsafe ZIP path entry detected"
                        )
                    }
                    if (!seenEntries.add(name) || seenEntries.size > 15_000) {
                        return BackupInspectionResult(
                            appId = inferAppIdFromFileName(lowerName),
                            format = BackupFormatKind.NONE,
                            isEncrypted = false,
                            status = BackupValidationStatus.INVALID,
                            summary = "Duplicate or excessive ZIP entries"
                        )
                    }
                    if (!entry.isDirectory) {
                        when {
                            name == "manifest.json" -> {
                                val data = readBounded(zis, minOf(MAX_MANIFEST_BYTES.toLong(), MAX_ZIP_STREAM_BYTES - totalExpanded).toInt())
                                totalExpanded += data.size
                                manifestBytes = data
                            }
                            name == "state.json" -> {
                                totalExpanded += drainAndCount(zis, MAX_ZIP_STREAM_BYTES - totalExpanded)
                                hasStateJson = true
                            }
                            name == "data.json" -> {
                                totalExpanded += drainAndCount(zis, MAX_ZIP_STREAM_BYTES - totalExpanded)
                                hasDataJson = true
                            }
                            RECEIPT_PATH_REGEX.matches(name) -> {
                                val expectedHash = name.substring(9, 73)
                                val (entrySize, actualHash) = hashAndCount(zis, MAX_ZIP_STREAM_BYTES - totalExpanded)
                                totalExpanded += entrySize
                                if (expectedHash != actualHash) {
                                    return BackupInspectionResult(
                                        appId = "moneylens",
                                        format = BackupFormatKind.MONEYLENS,
                                        isEncrypted = false,
                                        status = BackupValidationStatus.INVALID,
                                        summary = "Receipt SHA-256 mismatch: $name"
                                    )
                                }
                                receiptCount++
                            }
                            name.startsWith("attachments/") -> {
                                totalExpanded += drainAndCount(zis, MAX_ZIP_STREAM_BYTES - totalExpanded)
                                attachmentCount++
                            }
                            name.substringAfterLast('/') in LEGADO_BACKUP_MARKERS -> {
                                totalExpanded += drainAndCount(zis, MAX_ZIP_STREAM_BYTES - totalExpanded)
                                legadoMarkers.add(name.substringAfterLast('/'))
                            }
                            else -> {
                                totalExpanded += drainAndCount(zis, MAX_ZIP_STREAM_BYTES - totalExpanded)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } catch (e: Exception) {
            return BackupInspectionResult(
                appId = inferAppIdFromFileName(lowerName),
                format = BackupFormatKind.NONE,
                isEncrypted = false,
                status = BackupValidationStatus.INVALID,
                summary = "Corrupt or unreadable ZIP: ${e.message ?: "error"}"
            )
        }

        val manifestObj = manifestBytes?.let {
            runCatching { json.parseToJsonElement(String(it, StandardCharsets.UTF_8)).jsonObject }.getOrNull()
        }

        // MoneyLens ZIP format 2
        if (manifestObj != null && manifestObj["format"]?.primitiveInt() == 2 && hasStateJson) {
            val currency = manifestObj["currency"]?.primitiveString() ?: "MYR"
            return BackupInspectionResult(
                appId = "moneylens",
                format = BackupFormatKind.MONEYLENS,
                isEncrypted = false,
                status = BackupValidationStatus.VALID,
                summary = "MoneyLens ZIP v2 ($currency, $receiptCount receipts verified)",
                schemaVersion = "2"
            )
        }

        // CarLens ZIP format
        if (manifestObj != null && manifestObj.containsKey("formatVersion") && hasDataJson) {
            val schemaVer = manifestObj["schemaVersion"]?.primitiveInt()?.toString()
            val vehicleCount = (manifestObj["vehicles"] as? JsonArray)?.size ?: 0
            val countsObj = manifestObj["recordCounts"] as? JsonObject
            val fuelCount = countsObj?.get("fuel")?.primitiveInt() ?: 0
            val serviceCount = countsObj?.get("services")?.primitiveInt() ?: 0
            val isEncFlag = manifestObj["isEncrypted"]?.primitiveString() == "true"
            return BackupInspectionResult(
                appId = "carlens",
                format = BackupFormatKind.CARLENS,
                isEncrypted = isEncFlag,
                status = BackupValidationStatus.VALID,
                summary = "CarLens ZIP ($vehicleCount vehicles, $fuelCount fuel, $serviceCount services, $attachmentCount files)",
                schemaVersion = schemaVer
            )
        }

        // Legado fork backup ZIP (bookshelf.json, bookSource.json, readRecord.json, etc.)
        if (legadoMarkers.isNotEmpty() && (legadoMarkers.size >= 2 || "bookshelf.json" in legadoMarkers || "bookSource.json" in legadoMarkers)) {
            return BackupInspectionResult(
                appId = "legado",
                format = BackupFormatKind.LEGADO,
                isEncrypted = false,
                status = BackupValidationStatus.VALID,
                summary = "Legado backup ZIP (${legadoMarkers.size} section${if (legadoMarkers.size == 1) "" else "s"}: ${legadoMarkers.sorted().take(3).joinToString(", ")})",
                schemaVersion = "legado-zip"
            )
        }

        return BackupInspectionResult(
            appId = inferAppIdFromFileName(lowerName),
            format = BackupFormatKind.NONE,
            isEncrypted = false,
            status = BackupValidationStatus.UNSUPPORTED,
            summary = "ZIP archive does not match a known DarrenHub backup schema"
        )
    }

    private fun inspectJson(lowerName: String, raw: String): BackupInspectionResult {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrElse {
            return BackupInspectionResult(
                appId = inferAppIdFromFileName(lowerName),
                format = BackupFormatKind.NONE,
                isEncrypted = false,
                status = BackupValidationStatus.INVALID,
                summary = "Malformed JSON file"
            )
        }

        // BatteryLens
        if (root["format"]?.primitiveString() == "batterylens-backup") {
            val schemaVer = root["schemaVersion"]?.primitiveInt() ?: 0
            val sessions = (root["sessions"] as? JsonArray)?.size ?: 0
            val trends = (root["trends"] as? JsonArray)?.size ?: 0
            val valid = schemaVer >= 1
            return BackupInspectionResult(
                appId = "batterylens",
                format = BackupFormatKind.BATTERYLENS,
                isEncrypted = false,
                status = if (valid) BackupValidationStatus.VALID else BackupValidationStatus.INVALID,
                summary = if (valid) {
                    "BatteryLens v$schemaVer ($sessions sessions, $trends trend points)"
                } else {
                    "Unsupported BatteryLens schema version: $schemaVer"
                },
                schemaVersion = schemaVer.toString()
            )
        }

        // CareerLens
        if (root.containsKey("applications") && root.containsKey("interviews") && root.containsKey("offers")) {
            val ver = root["version"]?.primitiveInt() ?: 1
            val apps = (root["applications"] as? JsonArray)?.size ?: 0
            val interviews = (root["interviews"] as? JsonArray)?.size ?: 0
            val offers = (root["offers"] as? JsonArray)?.size ?: 0
            return BackupInspectionResult(
                appId = "careerlens",
                format = BackupFormatKind.CAREERLENS,
                isEncrypted = false,
                status = BackupValidationStatus.VALID,
                summary = "CareerLens v$ver ($apps applications, $interviews interviews, $offers offers)",
                schemaVersion = ver.toString()
            )
        }

        // DealLens
        if (root.containsKey("products") && root.containsKey("vouchers") && root.containsKey("scenarios")) {
            val ver = root["version"]?.primitiveInt() ?: 1
            val products = (root["products"] as? JsonArray)?.size ?: 0
            val vouchers = (root["vouchers"] as? JsonArray)?.size ?: 0
            val purchases = (root["purchases"] as? JsonArray)?.size ?: 0
            return BackupInspectionResult(
                appId = "deallens",
                format = BackupFormatKind.DEALLENS,
                isEncrypted = false,
                status = BackupValidationStatus.VALID,
                summary = "DealLens v$ver ($products products, $vouchers vouchers, $purchases purchases)",
                schemaVersion = ver.toString()
            )
        }

        // Legacy plain MoneyLens JSON ledger
        if (root.containsKey("transactions") && root.containsKey("receipts") && root.containsKey("drafts")) {
            val txs = (root["transactions"] as? JsonArray)?.size ?: 0
            return BackupInspectionResult(
                appId = "moneylens",
                format = BackupFormatKind.MONEYLENS,
                isEncrypted = false,
                status = BackupValidationStatus.VALID,
                summary = "MoneyLens plain JSON ($txs transactions)",
                schemaVersion = "json"
            )
        }

        return BackupInspectionResult(
            appId = inferAppIdFromFileName(lowerName),
            format = BackupFormatKind.NONE,
            isEncrypted = false,
            status = BackupValidationStatus.UNSUPPORTED,
            summary = "JSON does not match a known *Lens backup schema"
        )
    }

    fun inferAppIdFromFileName(lowerName: String): String? = when {
        lowerName.contains("moneylens") || lowerName.endsWith(".moneylens") || lowerName.endsWith(".mlbak") -> "moneylens"
        lowerName.contains("carlens") -> "carlens"
        lowerName.contains("deallens") -> "deallens"
        lowerName.contains("careerlens") -> "careerlens"
        lowerName.contains("batterylens") || lowerName.contains("battery-lens") -> "batterylens"
        lowerName.contains("legado") -> "legado"
        else -> null
    }

    private fun isUnsafeZipPath(raw: String): Boolean {
        if (raw.isBlank() || raw.startsWith("/") || raw.startsWith("\\") || raw.contains(':')) return true
        return raw.split('/', '\\').any { it == ".." || it == "." }
    }

    private fun startsWith(data: ByteArray, prefix: ByteArray): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }

    private fun firstNonWhitespaceByte(bytes: ByteArray): Byte? {
        val limit = minOf(bytes.size, 64)
        for (i in 0 until limit) {
            val b = bytes[i]
            if (b != ' '.code.toByte() && b != '\t'.code.toByte() && b != '\n'.code.toByte() && b != '\r'.code.toByte()) {
                return b
            }
        }
        return null
    }

    private fun readBounded(zis: ZipInputStream, maxRemaining: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = zis.read(buf)
            if (n == -1) break
            total += n
            if (total > maxRemaining) {
                throw IllegalArgumentException("Backup exceeds inspection limit")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun drainAndCount(zis: ZipInputStream, maxRemaining: Long): Long {
        val buf = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val n = zis.read(buf)
            if (n == -1) break
            total += n
            if (total > maxRemaining) {
                throw IllegalArgumentException("Backup exceeds 256 MB expanded ZIP limit")
            }
        }
        return total
    }

    private fun hashAndCount(zis: ZipInputStream, maxRemaining: Long): Pair<Long, String> {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val n = zis.read(buf)
            if (n == -1) break
            total += n
            if (total > maxRemaining) {
                throw IllegalArgumentException("Backup exceeds 256 MB expanded ZIP limit")
            }
            md.update(buf, 0, n)
        }
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        return total to hex
    }

    private val LEGADO_BACKUP_MARKERS = setOf(
        "bookshelf.json",
        "bookSource.json",
        "bookGroup.json",
        "bookMemo.json",
        "bookmark.json",
        "highlight.json",
        "rssSources.json",
        "replaceRule.json",
        "readRecord.json",
        "searchHistory.json"
    )

    private fun JsonElement.primitiveString(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.primitiveInt(): Int? = (this as? JsonPrimitive)?.intOrNull
}
