package com.lenshub.domain.logic

import com.lenshub.domain.model.LegadoBackupStats
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

/**
 * Pure-JVM Legado backup ZIP inspector that counts books, book sources, RSS feeds,
 * bookmarks, replace rules, and reading history inside root or nested Legado backup ZIPs.
 */
object LegadoZipInspector {

    private const val MAX_JSON_ENTRY_BYTES = 16 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 64L * 1024L * 1024L
    private val json = Json { ignoreUnknownKeys = true }

    val MARKERS: Set<String> = setOf(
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

    fun inspect(input: InputStream): LegadoBackupStats {
        var books = 0
        var sources = 0
        var rss = 0
        var bookmarks = 0
        var rules = 0
        var hasReadRecord = false
        val seen = mutableSetOf<String>()
        var total = 0L

        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory && !name.contains("..") && !name.startsWith("/")) {
                    val base = name.substringAfterLast('/')
                    if (base in MARKERS) {
                        seen.add(base)
                        when (base) {
                            "bookshelf.json" -> {
                                val bytes = readBounded(zis, minOf(MAX_JSON_ENTRY_BYTES.toLong(), MAX_TOTAL_BYTES - total).toInt())
                                total += bytes.size
                                books = countJsonArray(bytes)
                            }
                            "bookSource.json" -> {
                                val bytes = readBounded(zis, minOf(MAX_JSON_ENTRY_BYTES.toLong(), MAX_TOTAL_BYTES - total).toInt())
                                total += bytes.size
                                sources = countJsonArray(bytes)
                            }
                            "rssSources.json" -> {
                                val bytes = readBounded(zis, minOf(MAX_JSON_ENTRY_BYTES.toLong(), MAX_TOTAL_BYTES - total).toInt())
                                total += bytes.size
                                rss = countJsonArray(bytes)
                            }
                            "bookmark.json" -> {
                                val bytes = readBounded(zis, minOf(MAX_JSON_ENTRY_BYTES.toLong(), MAX_TOTAL_BYTES - total).toInt())
                                total += bytes.size
                                bookmarks = countJsonArray(bytes)
                            }
                            "replaceRule.json" -> {
                                val bytes = readBounded(zis, minOf(MAX_JSON_ENTRY_BYTES.toLong(), MAX_TOTAL_BYTES - total).toInt())
                                total += bytes.size
                                rules = countJsonArray(bytes)
                            }
                            "readRecord.json" -> hasReadRecord = true
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        return LegadoBackupStats(
            bookCount = books,
            bookSourceCount = sources,
            rssSourceCount = rss,
            bookmarkCount = bookmarks,
            ruleCount = rules,
            hasReadRecord = hasReadRecord,
            markerCount = seen.size
        )
    }

    fun formatDiff(newer: LegadoBackupStats, older: LegadoBackupStats): String {
        val parts = mutableListOf<String>()
        fun delta(label: String, n: Int, o: Int) {
            val d = n - o
            if (d != 0) parts.add("${if (d > 0) "+" else ""}$d $label")
        }
        delta("books", newer.bookCount, older.bookCount)
        delta("sources", newer.bookSourceCount, older.bookSourceCount)
        delta("RSS", newer.rssSourceCount, older.rssSourceCount)
        delta("bookmarks", newer.bookmarkCount, older.bookmarkCount)
        delta("rules", newer.ruleCount, older.ruleCount)
        return if (parts.isEmpty()) "No item count delta" else parts.joinToString(" · ")
    }

    private fun countJsonArray(bytes: ByteArray): Int =
        runCatching {
            val el = json.parseToJsonElement(String(bytes, StandardCharsets.UTF_8))
            (el as? JsonArray)?.size ?: 0
        }.getOrDefault(0)

    private fun readBounded(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < limit) {
            val n = input.read(buf, 0, minOf(buf.size, limit - total))
            if (n == -1) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }
}
