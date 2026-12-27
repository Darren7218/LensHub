package com.lenshub.domain.logic

import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.ReleaseAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionAndAssetTest {

    @Test
    fun versionComparator_handlesTagsAndPrereleases() {
        assertTrue(VersionComparator.isNewer("v0.21.0", "0.20.0"))
        assertTrue(VersionComparator.isNewer("3.5", "3.4"))
        assertTrue(VersionComparator.isNewer("v4.0.0", "4.0.0-preview"))
        assertFalse(VersionComparator.isNewer("v4.0.0-preview", "4.0.0"))
        assertFalse(VersionComparator.isNewer("v2.0.0", "2.0.0"))
        assertFalse(VersionComparator.isNewer("v1.9.9", "2.0.0"))
        assertTrue(VersionComparator.isNewer("release-2.0.1", "2.0"))
    }

    @Test
    fun assetSelector_prefersMatchingAbiAndSkipsDebug() {
        val assets = listOf(
            ReleaseAsset("app-debug.apk", "https://example.com/debug.apk", sizeBytes = 10),
            ReleaseAsset("app-x86_64-release.apk", "https://example.com/x86.apk", sizeBytes = 10),
            ReleaseAsset("app-universal-release.apk", "https://example.com/uni.apk", sizeBytes = 10),
            ReleaseAsset("app-arm64-v8a-release.apk", "https://example.com/arm64.apk", sizeBytes = 10),
            ReleaseAsset("SHA256SUMS.txt", "https://example.com/sums.txt", sizeBytes = 1)
        )
        val picked = AssetSelector.selectBestApk(assets, listOf("arm64-v8a", "armeabi-v7a"), AppPlatform.ANDROID)
        assertEquals("app-arm64-v8a-release.apk", picked?.name)

        val fallback = AssetSelector.selectBestApk(assets, listOf("riscv64"), AppPlatform.ANDROID)
        assertEquals("app-universal-release.apk", fallback?.name)

        assertTrue(AssetSelector.isChecksumAsset("SHA256SUMS.txt"))
        assertTrue(AssetSelector.isChecksumAsset("MoneyLens-arm64.apk.sha256"))
        assertFalse(AssetSelector.isChecksumAsset("MoneyLens-arm64.apk"))
    }

    @Test
    fun assetSelector_wearOsAndEmptyHandling() {
        val wearAssets = listOf(
            ReleaseAsset("phone-release.apk", "https://example.com/p.apk", sizeBytes = 10),
            ReleaseAsset("watch-wear-release.apk", "https://example.com/w.apk", sizeBytes = 10)
        )
        assertEquals(
            "watch-wear-release.apk",
            AssetSelector.selectBestApk(wearAssets, listOf("arm64-v8a"), AppPlatform.WEAR_OS)?.name
        )
        assertNull(AssetSelector.selectBestApk(listOf(ReleaseAsset("notes.txt", "u", sizeBytes = 1)), listOf("arm64-v8a"), AppPlatform.ANDROID))
    }

    @Test
    fun checksumParser_parsesCommonFormats() {
        val hashA = "a".repeat(64)
        val hashB = "b".repeat(64)
        val hashC = "C".repeat(64)
        val text = """
            # comment
            $hashA  app-arm64-v8a-release.apk
            $hashB *app-universal-release.apk
            SHA256 (app-x86_64-release.apk) = $hashC
        """.trimIndent()
        val map = ChecksumParser.parse(text)
        assertEquals(hashA, ChecksumParser.lookup(map, "app-arm64-v8a-release.apk"))
        assertEquals(hashB, ChecksumParser.lookup(map, "app-universal-release.apk"))
        assertEquals(hashC.lowercase(), ChecksumParser.lookup(map, "app-x86_64-release.apk"))

        val single = ChecksumParser.parse(hashA, "MoneyLens.apk.sha256")
        assertEquals(hashA, ChecksumParser.lookup(single, "MoneyLens.apk"))
    }
}
