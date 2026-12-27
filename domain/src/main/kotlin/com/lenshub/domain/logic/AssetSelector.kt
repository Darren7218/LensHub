package com.lenshub.domain.logic

import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.ReleaseAsset
import java.util.Locale

/**
 * Selects the best APK asset from a GitHub Release based on device ABIs and target platform.
 */
object AssetSelector {

    private val knownAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    fun selectBestApk(
        assets: List<ReleaseAsset>,
        deviceAbis: List<String>,
        platform: AppPlatform,
        includeDebug: Boolean = false,
        assetFilterRegex: String = ""
    ): ReleaseAsset? {
        val baseApkAssets = assets.filter { asset ->
            val lower = asset.name.lowercase(Locale.ROOT)
            lower.endsWith(".apk") && (includeDebug || !isDebugOrTestAsset(lower))
        }
        val filtered = if (assetFilterRegex.isNotBlank()) {
            val regex = runCatching { Regex(assetFilterRegex, RegexOption.IGNORE_CASE) }.getOrNull()
            if (regex != null) baseApkAssets.filter { regex.containsMatchIn(it.name) } else baseApkAssets
        } else {
            baseApkAssets
        }
        val apkAssets = if (filtered.isNotEmpty()) filtered else baseApkAssets
        if (apkAssets.isEmpty()) return null
        if (apkAssets.size == 1) return apkAssets.first()

        return if (platform == AppPlatform.WEAR_OS) {
            apkAssets.maxByOrNull { scoreWearAsset(it.name.lowercase(Locale.ROOT)) }
        } else {
            val normalizedAbis = deviceAbis.map { it.lowercase(Locale.ROOT) }
            apkAssets.maxByOrNull { scoreAndroidAsset(it.name.lowercase(Locale.ROOT), normalizedAbis) }
        }
    }

    fun isChecksumAsset(fileName: String): Boolean {
        val lower = fileName.lowercase(Locale.ROOT)
        return lower.endsWith(".sha256") ||
            lower.endsWith(".sha256sum") ||
            lower == "sha256sums" ||
            lower == "sha256sums.txt" ||
            lower == "checksums.txt" ||
            lower.contains("sha256") && lower.endsWith(".txt")
    }

    private fun isDebugOrTestAsset(lower: String): Boolean {
        return lower.contains("androidtest") ||
            lower.contains("-test") ||
            lower.contains("unsigned") ||
            lower.contains("debug")
    }

    private fun scoreWearAsset(lower: String): Int {
        var score = 0
        if (lower.contains("wear")) score += 40
        if (lower.contains("watch")) score += 30
        if (lower.contains("release")) score += 20
        if (lower.contains("universal")) score += 15
        if (lower.contains("arm64-v8a")) score += 10
        if (lower.contains("armeabi-v7a")) score += 8
        return score
    }

    private fun scoreAndroidAsset(lower: String, deviceAbis: List<String>): Int {
        val matchedAbi = knownAbis.firstOrNull { lower.contains(it) }
        var score = 0
        if (matchedAbi != null) {
            val idx = deviceAbis.indexOf(matchedAbi)
            score += if (idx >= 0) {
                1000 - (idx * 100)
            } else {
                // Explicitly targets an ABI not supported by this device
                -500
            }
        } else if (lower.contains("universal")) {
            score += 450
        } else if (lower.contains("release")) {
            score += 400
        } else {
            score += 350
        }

        if (lower.contains("release")) score += 20
        if (lower.contains("preview") || lower.contains("beta")) score -= 30
        if (lower.contains("wear") || lower.contains("watch")) score -= 200
        return score
    }
}
