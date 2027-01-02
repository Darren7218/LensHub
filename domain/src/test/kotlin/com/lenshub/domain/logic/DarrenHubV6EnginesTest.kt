package com.lenshub.domain.logic

import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.InstalledAppInfo
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.ReleaseSourceType
import com.lenshub.domain.model.TrustPinStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DarrenHubV6EnginesTest {

    @Test
    fun gitLabReleaseParserHandlesDroidDeckApiPayload() {
        val url = GitLabReleaseParser.buildReleasesUrl("gitlab.com", "droiddeck", "DroidDeck", 5)
        assertEquals("https://gitlab.com/api/v4/projects/droiddeck%2FDroidDeck/releases?per_page=5", url)

        val dd = BuiltInSuite.byId("droiddeck")!!
        assertEquals(ReleaseSourceType.GITLAB_RELEASE, dd.sourceType)
        assertEquals("Darren7218/DroidDeck", dd.fallbackGithubRepo)

        val sampleJson = """
            [
              {
                "name": "DroidDeck 0.9.2",
                "tag_name": "0.9.2",
                "description": "Proton update",
                "released_at": "2026-12-31T20:21:36Z",
                "upcoming_release": false,
                "assets": {
                  "links": [
                    {"name": "DroidDeck-0.9.2.apk", "direct_asset_url": "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.2/downloads/DroidDeck-0.9.2.apk"},
                    {"name": "DroidDeck-0.9.2-antutu.apk", "direct_asset_url": "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.2/downloads/DroidDeck-0.9.2-antutu.apk"},
                    {"name": "insecure.apk", "direct_asset_url": "http://evil.example/a.apk"}
                  ]
                }
              }
            ]
        """.trimIndent()
        val parsed = GitLabReleaseParser.parseReleases(dd, sampleJson)
        assertEquals(1, parsed.size)
        assertEquals("0.9.2", parsed[0].tagName)
        assertEquals(2, parsed[0].assets.size) // insecure http link rejected
        assertEquals("DroidDeck-0.9.2.apk", parsed[0].assets[0].name)
    }

    @Test(expected = IllegalArgumentException::class)
    fun gitLabUrlRejectsInvalidHost() {
        GitLabReleaseParser.buildReleasesUrl("bad host/evil", "a", "b")
    }

    @Test
    fun trustPinEvaluatorDistinguishesSuiteAndThirdPartyTofu() {
        val money = BuiltInSuite.byId("moneylens")!!
        val dd = BuiltInSuite.byId("droiddeck")!!.copy(pinnedCertSha256 = "aaaa")

        val suiteMismatch = TrustPinEvaluator.evaluate(
            hubCertSha256 = "hub1",
            item = AppSuiteItem(money, InstalledAppInfo(money.packageName, true, "1.0", signingCertSha256 = "other"), null, false, null, null, null, false)
        )
        assertEquals(TrustPinStatus.MISMATCH_HUB, suiteMismatch.status)

        val ddOk = TrustPinEvaluator.evaluate(
            hubCertSha256 = "hub1",
            item = AppSuiteItem(dd, InstalledAppInfo(dd.packageName, true, "0.9.2", signingCertSha256 = "AAAA"), null, false, null, null, null, false)
        )
        assertEquals(TrustPinStatus.PINNED_OK, ddOk.status)

        val ddBad = TrustPinEvaluator.evaluate(
            hubCertSha256 = "hub1",
            item = AppSuiteItem(dd, InstalledAppInfo(dd.packageName, true, "0.9.2", signingCertSha256 = "bbbb"), null, false, null, null, null, false)
        )
        assertEquals(TrustPinStatus.PINNED_MISMATCH, ddBad.status)

        val unpinned = TrustPinEvaluator.evaluate(
            hubCertSha256 = "hub1",
            item = AppSuiteItem(dd.copy(pinnedCertSha256 = ""), InstalledAppInfo(dd.packageName, true, "0.9.2", signingCertSha256 = "cccc"), null, false, null, null, null, false)
        )
        assertEquals(TrustPinStatus.UNPINNED, unpinned.status)
        assertFalse(TrustPinEvaluator.matchesPinnedOrInstalled("aaaa", "aaaa", "bbbb"))
        assertTrue(TrustPinEvaluator.matchesPinnedOrInstalled("aaaa", null, "AAAA"))
    }

    @Test
    fun driverAssetSelectorPrioritizesAdrenoTurnipOverNonAdreno() {
        val picked = DriverAssetSelector.filterDriverAssets(
            listOf(
                ReleaseAsset("radv-xclipse-nonadreno.zip", "https://example.com/1.zip", sizeBytes = 10L),
                ReleaseAsset("checksums.txt", "https://example.com/c.txt", sizeBytes = 1L),
                ReleaseAsset("Qualcomm_840_adpkg.zip", "https://example.com/q.zip", sizeBytes = 20L),
                ReleaseAsset("turnip_a830_v32.adpkg.zip", "https://example.com/t.zip", sizeBytes = 25L)
            )
        )
        assertEquals(3, picked.size)
        assertEquals("turnip_a830_v32.adpkg.zip", picked[0].name)
        assertEquals("Qualcomm_840_adpkg.zip", picked[1].name)
        assertEquals("radv-xclipse-nonadreno.zip", picked[2].name)
    }

    @Test
    fun legadoZipInspectorCountsSectionsAndFormatsDiff() {
        fun zipBytes(books: String, sources: String, rss: String): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry("backup/bookshelf.json")); zos.write(books.toByteArray()); zos.closeEntry()
                zos.putNextEntry(ZipEntry("backup/bookSource.json")); zos.write(sources.toByteArray()); zos.closeEntry()
                zos.putNextEntry(ZipEntry("backup/rssSources.json")); zos.write(rss.toByteArray()); zos.closeEntry()
                zos.putNextEntry(ZipEntry("backup/readRecord.json")); zos.write("[]".toByteArray()); zos.closeEntry()
            }
            return out.toByteArray()
        }
        val older = LegadoZipInspector.inspect(ByteArrayInputStream(zipBytes("[{}]", "[{},{}]", "[]")))
        val newer = LegadoZipInspector.inspect(ByteArrayInputStream(zipBytes("[{},{},{}]", "[{},{},{}]", "[{}]")))
        assertEquals(3, newer.bookCount)
        assertEquals(3, newer.bookSourceCount)
        assertEquals(1, newer.rssSourceCount)
        assertTrue(newer.hasReadRecord)
        assertTrue(newer.toSummary().contains("3 books"))
        assertEquals("+2 books · +1 sources · +1 RSS", LegadoZipInspector.formatDiff(newer, older))
    }

    @Test
    fun catalogCodecRoundTripsBuiltInAppsAndRejectsBadSchema() {
        val exported = CatalogCodec.export(BuiltInSuite.apps, exportedAtMs = 123456L)
        val imported = CatalogCodec.import(exported)
        assertEquals(BuiltInSuite.apps.size, imported.size)
        assertEquals(ReleaseSourceType.GITLAB_RELEASE, imported.find { it.id == "droiddeck" }?.sourceType)

        var threw = false
        try {
            CatalogCodec.import("""{"schemaVersion":99,"exportedAtMs":1,"apps":[]}""")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }
}
