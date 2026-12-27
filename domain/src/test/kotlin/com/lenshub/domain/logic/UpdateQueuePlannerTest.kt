package com.lenshub.domain.logic

import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.InstalledAppInfo
import com.lenshub.domain.model.ReleaseAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateQueuePlannerTest {

    private fun item(id: String, hasUpdate: Boolean, hasAsset: Boolean = true): AppSuiteItem {
        val d = BuiltInSuite.byId(id)!!
        return AppSuiteItem(
            descriptor = d,
            installed = InstalledAppInfo(d.packageName, true, "1.0.0", 1),
            latestRelease = null,
            hasUpdate = hasUpdate,
            selectedAsset = if (hasAsset) ReleaseAsset("$id.apk", "https://example.com/$id.apk", sizeBytes = 100L) else null,
            latestBackup = null,
            backupAgeDays = null,
            isBackupStale = false
        )
    }

    @Test
    fun placesLensHubSelfUpdateLast() {
        val planned = UpdateQueuePlanner.plan(
            listOf(item("lenshub", true), item("moneylens", true), item("carlens", true))
        )
        assertEquals(listOf("carlens", "moneylens", "lenshub"), planned.map { it.descriptor.id })
    }

    @Test
    fun filtersOutWearOsAndUpToDateAndMissingAsset() {
        val planned = UpdateQueuePlanner.plan(
            listOf(
                item("batterycompanion", true),
                item("moneylens", false),
                item("deallens", true, hasAsset = false),
                item("careerlens", true)
            )
        )
        assertEquals(listOf("careerlens"), planned.map { it.descriptor.id })
    }

    @Test
    fun returnsEmptyWhenAllUpToDate() {
        assertTrue(UpdateQueuePlanner.plan(listOf(item("moneylens", false))).isEmpty())
    }

    @Test
    fun assetSelectorRespectsRegexFilter() {
        val assets = listOf(
            ReleaseAsset("app-universal-release.apk", "u1", sizeBytes = 10L),
            ReleaseAsset("app-preview33-arm64-v8a.apk", "u2", sizeBytes = 10L)
        )
        val picked = AssetSelector.selectBestApk(assets, listOf("arm64-v8a"), AppPlatform.ANDROID, assetFilterRegex = "preview33")
        assertEquals("app-preview33-arm64-v8a.apk", picked?.name)
    }
}
