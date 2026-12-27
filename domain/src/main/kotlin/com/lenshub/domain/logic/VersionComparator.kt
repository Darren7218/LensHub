package com.lenshub.domain.logic

/**
 * Compares release tags (e.g. "v0.20.0", "3.4", "v4.0.0-preview") against installed versionNames.
 */
object VersionComparator {

    private data class ParsedVersion(
        val parts: List<Int>,
        val prereleaseTag: String?
    )

    private val leadingVersionRegex = Regex("""^[vV]?(?:release[-_]?)?(\d+(?:\.\d+)*)(?:[-_]([A-Za-z0-9.\-_]+))?""")

    fun normalizeTag(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val trimmed = raw.trim()
        return trimmed.removePrefix("v").removePrefix("V")
    }

    fun isNewer(remoteTag: String?, installedVersionName: String?): Boolean {
        val remote = parse(remoteTag) ?: return false
        val installed = parse(installedVersionName) ?: return false
        return compare(remote, installed) > 0
    }

    fun compareTags(a: String?, b: String?): Int {
        val pa = parse(a)
        val pb = parse(b)
        if (pa == null && pb == null) return 0
        if (pa == null) return -1
        if (pb == null) return 1
        return compare(pa, pb)
    }

    private fun compare(a: ParsedVersion, b: ParsedVersion): Int {
        val maxLen = maxOf(a.parts.size, b.parts.size)
        for (i in 0 until maxLen) {
            val av = a.parts.getOrElse(i) { 0 }
            val bv = b.parts.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        // Stable release > prerelease with same numeric version
        val aPre = a.prereleaseTag
        val bPre = b.prereleaseTag
        if (aPre == null && bPre == null) return 0
        if (aPre == null) return 1
        if (bPre == null) return -1
        return aPre.compareTo(bPre, ignoreCase = true)
    }

    private fun parse(raw: String?): ParsedVersion? {
        if (raw.isNullOrBlank()) return null
        val match = leadingVersionRegex.find(raw.trim()) ?: return null
        val numbers = match.groupValues[1]
            .split('.')
            .mapNotNull { it.toIntOrNull() }
        if (numbers.isEmpty()) return null
        val pre = match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
        return ParsedVersion(numbers, pre)
    }
}
