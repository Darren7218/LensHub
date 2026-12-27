package com.lenshub.domain.logic

import java.util.Locale

/**
 * Parses SHA-256 checksum files published alongside GitHub Releases.
 */
object ChecksumParser {

    private val hex64Regex = Regex("""^[a-fA-F0-9]{64}$""")
    private val lineWithFileRegex = Regex("""^([a-fA-F0-9]{64})\s+\*?(.+)$""")
    private val prefixedFileRegex = Regex("""^SHA256\s*\((.+?)\)\s*=\s*([a-fA-F0-9]{64})$""", RegexOption.IGNORE_CASE)

    fun parse(content: String, sourceAssetName: String? = null): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val lines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

        for (line in lines) {
            val match = lineWithFileRegex.matchEntire(line)
            if (match != null) {
                val hash = match.groupValues[1].lowercase(Locale.ROOT)
                val fileName = match.groupValues[2].trim().substringAfterLast('/').substringAfterLast('\\')
                result[fileName] = hash
                continue
            }
            val bsdMatch = prefixedFileRegex.matchEntire(line)
            if (bsdMatch != null) {
                val fileName = bsdMatch.groupValues[1].trim().substringAfterLast('/').substringAfterLast('\\')
                val hash = bsdMatch.groupValues[2].lowercase(Locale.ROOT)
                result[fileName] = hash
                continue
            }
            if (hex64Regex.matches(line) && sourceAssetName != null) {
                val inferredName = sourceAssetName
                    .removeSuffix(".sha256")
                    .removeSuffix(".SHA256")
                    .removeSuffix(".sha256sum")
                if (inferredName != sourceAssetName) {
                    result[inferredName] = line.lowercase(Locale.ROOT)
                }
            }
        }
        return result
    }

    fun lookup(checksums: Map<String, String>, assetName: String): String? {
        checksums[assetName]?.let { return it }
        return checksums.entries.firstOrNull { it.key.equals(assetName, ignoreCase = true) }?.value
    }
}
