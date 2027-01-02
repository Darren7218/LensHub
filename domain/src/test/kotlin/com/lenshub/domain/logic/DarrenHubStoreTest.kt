package com.lenshub.domain.logic

import com.lenshub.domain.model.AppCategory
import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.InstalledAppInfo
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.ReleaseInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DarrenHubStoreTest {

    private fun suiteItem(
        id: String,
        installed: Boolean = false,
        hasUpdate: Boolean = false,
        versionName: String? = null
    ): AppSuiteItem {
        val desc = BuiltInSuite.byId(id)!!
        return AppSuiteItem(
            descriptor = desc,
            installed = InstalledAppInfo(
                packageName = desc.packageName,
                isInstalled = installed,
                versionName = versionName
            ),
            latestRelease = if (hasUpdate) {
                ReleaseInfo(
                    appId = desc.id,
                    tagName = "9.9.9",
                    releaseName = "9.9.9",
                    body = "",
                    htmlUrl = "",
                    publishedAtIso = "",
                    isPrerelease = false,
                    assets = listOf(ReleaseAsset("app-release.apk", "https://example.com/a.apk", sizeBytes = 100L)),
                    fetchedAtMs = 1L
                )
            } else null,
            hasUpdate = hasUpdate,
            selectedAsset = null,
            latestBackup = null,
            backupAgeDays = null,
            isBackupStale = false
        )
    }

    @Test
    fun builtInCatalogIncludesLegadoForkAndWatchFaces() {
        val legado = BuiltInSuite.byId("legado")!!
        assertEquals("Darren7218", legado.githubOwner)
        assertEquals("legado", legado.githubRepo)
        assertEquals(AppCategory.READING, legado.category)
        assertEquals(BackupFormatKind.LEGADO, legado.backupFormat)
        assertTrue(legado.matchesPackage("com.legado.app.release"))
        assertTrue(legado.matchesPackage("com.legado.app"))
        assertTrue(legado.matchesPackage("com.legado.app.debug"))
        assertTrue(legado.matchesPackage("io.legado.app"))
        assertEquals("legado", BuiltInSuite.byPackage("com.legado.app.release")?.id)

        val cinna = BuiltInSuite.byId("cinnamoroll_watchface")!!
        val gard = BuiltInSuite.byId("gardevoir_watchface")!!
        assertEquals(AppCategory.WATCH_FACES, cinna.category)
        assertEquals(AppCategory.WATCH_FACES, gard.category)
        assertEquals("com.cinnamoroll.watch8classic", cinna.packageName)
        assertEquals("com.gardevoir.watch8classic", gard.packageName)
        assertEquals("DarrenHub", BuiltInSuite.byId("lenshub")!!.displayName)
    }

    @Test
    fun classifiesLegadoBackupZipIncludingNestedPath() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("backup2026-12-27/bookshelf.json"))
            zos.write("[]".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("backup2026-12-27/bookSource.json"))
            zos.write("[]".toByteArray())
            zos.closeEntry()
        }
        val result = BackupClassifier.inspect("backup2026-12-27.zip", baos.toByteArray())
        assertEquals("legado", result.appId)
        assertEquals(BackupFormatKind.LEGADO, result.format)
        assertEquals(BackupValidationStatus.VALID, result.status)
    }

    @Test
    fun selectsLegadoAppAppReleaseAsset() {
        val selected = AssetSelector.selectBestApk(
            assets = listOf(ReleaseAsset("app-app-release.apk", "https://example.com/legado.apk", sizeBytes = 27_537_742L)),
            deviceAbis = listOf("arm64-v8a"),
            platform = AppPlatform.ANDROID
        )
        assertEquals("app-app-release.apk", selected?.name)
    }

    @Test
    fun comparesLegadoDateBasedVersionTags() {
        assertTrue(VersionComparator.isNewer("3.26122718.1", "3.26120523"))
        assertFalse(VersionComparator.isNewer("3.26120523", "3.26122718.1"))
        assertTrue(VersionComparator.isNewer("3.26122718.2", "3.26122718.1"))
    }

    @Test
    fun storeFilterSupportsSearchCategoryQuickFiltersAndSort() {
        val items = listOf(
            suiteItem("moneylens", installed = true, hasUpdate = false, versionName = "0.22.0"),
            suiteItem("legado", installed = true, hasUpdate = true, versionName = "3.26120523"),
            suiteItem("cinnamoroll_watchface", installed = false, hasUpdate = false),
            suiteItem("batterylens", installed = false, hasUpdate = false)
        )
        val allSorted = StoreFilter.filterAndSort(items, "", null, StoreQuickFilter.ALL)
        assertEquals("legado", allSorted.first().descriptor.id) // updates first
        assertEquals("moneylens", allSorted[1].descriptor.id) // then installed

        val readingOnly = StoreFilter.filterAndSort(items, "", AppCategory.READING, StoreQuickFilter.ALL)
        assertEquals(listOf("legado"), readingOnly.map { it.descriptor.id })

        val searchPkg = StoreFilter.filterAndSort(items, "cinnamoroll", null, StoreQuickFilter.ALL)
        assertEquals(listOf("cinnamoroll_watchface"), searchPkg.map { it.descriptor.id })

        val updatesOnly = StoreFilter.filterAndSort(items, "", null, StoreQuickFilter.UPDATES)
        assertEquals(listOf("legado"), updatesOnly.map { it.descriptor.id })
    }

    @Test
    fun slugifyRepoProducesCleanIds() {
        assertEquals("legado_fork_2", StoreFilter.slugifyRepo("Legado-Fork 2!"))
        assertEquals("app", StoreFilter.slugifyRepo("---"))
    }

    @Test
    fun droidDeckSelectsStandardApkAndMatchesAllSpoofedPackages() {
        val dd = BuiltInSuite.byId("droiddeck")!!
        assertEquals("droiddeck", dd.githubOwner)
        assertEquals("DroidDeck", dd.githubRepo)
        assertEquals("Darren7218/DroidDeck", dd.fallbackGithubRepo)
        assertEquals(AppCategory.GAMING, dd.category)
        assertTrue(dd.matchesPackage("com.droiddeck.launcher"))
        assertTrue(dd.matchesPackage("com.antutu.benchmark.full"))
        assertTrue(dd.matchesPackage("com.ludashi.benchmark"))
        assertTrue(dd.matchesPackage("com.tencent.ig"))
        assertEquals("droiddeck", BuiltInSuite.byPackage("com.antutu.benchmark.full")?.id)

        val selected = AssetSelector.selectBestApk(
            assets = listOf(
                ReleaseAsset("DroidDeck-0.9.2-antutu.apk", "https://example.com/antutu.apk", sizeBytes = 110L),
                ReleaseAsset("DroidDeck-0.9.2-ludashi.apk", "https://example.com/ludashi.apk", sizeBytes = 110L),
                ReleaseAsset("DroidDeck-0.9.2-pubg.apk", "https://example.com/pubg.apk", sizeBytes = 110L),
                ReleaseAsset("DroidDeck-0.9.2.apk", "https://example.com/std.apk", sizeBytes = 110L)
            ),
            deviceAbis = listOf("arm64-v8a"),
            platform = AppPlatform.ANDROID,
            assetFilterRegex = dd.assetFilterRegex
        )
        assertEquals("DroidDeck-0.9.2.apk", selected?.name)
    }
}
