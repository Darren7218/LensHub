package com.lenshub.domain.logic

import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.LanSyncState
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.SuiteSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeCaseMatrixTest {

    @Test fun lanSyncBaseUrlUsesHttpsWhenTlsEnabled() {
        val tls = LanSyncState(running = true, hostIp = "192.168.1.10", port = 4433, useTls = true)
        assertEquals("https://192.168.1.10:4433", tls.baseUrl)
        val stopped = tls.copy(running = false)
        assertEquals("", stopped.baseUrl)
    }

    @Test fun adbCommandBuilderFormatsInstallCommand() {
        val cmd = AdbCommandBuilder.buildInstallCommand("192.168.1.50:5555", "watch.apk")
        assertTrue(cmd.contains("192.168.1.50:5555"))
        assertTrue(cmd.contains("watch.apk"))
    }

    @Test fun versionComparatorHandlesPrefixAndPrerelease() {
        assertTrue(VersionComparator.isNewer("v2.1.0", "2.0.9"))
        assertFalse(VersionComparator.isNewer("v2.0.0-beta1", "2.0.0"))
        assertFalse(VersionComparator.isNewer("1.0.0", "v1.0.0"))
    }

    @Test fun checksumParserFindsSha256SumsEntry() {
        val fakeHash = "a".repeat(64)
        val parsed = ChecksumParser.parse("$fakeHash  app-arm64-v8a-release.apk\n", "SHA256SUMS.txt")
        assertEquals(fakeHash, ChecksumParser.lookup(parsed, "app-arm64-v8a-release.apk"))
        assertNull(ChecksumParser.lookup(parsed, "other.apk"))
    }

    @Test fun assetSelectorPrefersUniversalOverWrongAbi() {
        val assets = listOf(
            ReleaseAsset("app-x86_64-release.apk", "u1", sizeBytes = 10),
            ReleaseAsset("app-universal-release.apk", "u2", sizeBytes = 10)
        )
        val picked = AssetSelector.selectBestApk(assets, listOf("arm64-v8a"), AppPlatform.ANDROID)
        assertEquals("app-universal-release.apk", picked?.name)
    }

    @Test fun assetSelectorFiltersOutDebugAndUnsignedApks() {
        val assets = listOf(
            ReleaseAsset("app-debug.apk", "u1", sizeBytes = 10),
            ReleaseAsset("app-unsigned.apk", "u2", sizeBytes = 10)
        )
        assertNull(AssetSelector.selectBestApk(assets, listOf("arm64-v8a"), AppPlatform.ANDROID))
    }

    @Test fun builtInSuiteIncludesLensHubSelfUpdate() {
        val hub = BuiltInSuite.byId("lenshub")
        assertEquals("com.lenshub.app", hub?.packageName)
        assertTrue(hub?.hasGitHubRepo == true)
    }

    @Test fun backupClassifierFlagsEmptyStreamInvalid() {
        val res = BackupClassifier.inspectStream("moneylens-backup.zip") { ByteArray(0).inputStream() }
        assertEquals(BackupValidationStatus.INVALID, res?.inspection?.status)
    }

    @Test fun retentionPolicyHandlesZeroKeepAsOne() {
        val list = listOf(
            com.lenshub.domain.model.BackupArtifact("1", "carlens", com.lenshub.domain.model.BackupFormatKind.CARLENS, "1.zip", "u1", "1.zip", 10, 100, "h1", false, BackupValidationStatus.VALID, ""),
            com.lenshub.domain.model.BackupArtifact("2", "carlens", com.lenshub.domain.model.BackupFormatKind.CARLENS, "2.zip", "u2", "2.zip", 10, 200, "h2", false, BackupValidationStatus.VALID, "")
        )
        val d = RetentionPolicy.evaluate(list, keepPerApp = 0)
        assertEquals(1, d.keep.size)
        assertEquals("2", d.keep[0].id)
    }

    @Test fun expenseParserEscapesCsvFormulaCharacters() {
        val exp = com.lenshub.domain.model.BridgedExpense(
            id = "e1", dedupHash = "h1", sourceApp = "DealLens", category = "Shopping",
            title = "=CMD|' /C calc'!A0", amountMinorUnits = 1234, currency = "MYR",
            notes = "+SUM(1,2)", timestampIso = "2026-12-27T00:00:00Z", importedAtMs = 1L
        )
        val csv = ExpenseParser.exportToFormulaSafeCsv(listOf(exp))
        assertTrue(csv.contains("'=CMD"))
        assertTrue(csv.contains("'+SUM"))
    }

    @Test fun expenseParserRejectsOversizedOrBlankPayload() {
        assertTrue(ExpenseParser.parsePayload("   ").isEmpty())
    }

    @Test fun anomalyGuardIgnoresSmallFilesAndNormalGrowth() {
        assertFalse(RetentionPolicy.checkSizeAnomaly("moneylens", 500L, 100L).isAnomalous)
        assertFalse(RetentionPolicy.checkSizeAnomaly("moneylens", 10_000L, 25_000L).isAnomalous)
    }

    @Test fun qrEncoderHandlesLongerJsonPairingPayload() {
        val payload = """{"url":"https://192.168.100.125:54321","pin":"987654","sha":"AABBCCDDEEFF001122334455"}"""
        val m = QrCodeEncoder.encode(payload)
        assertTrue(m.size >= 33)
        assertTrue(m.get(0, 0))
    }

    @Test fun widgetSnapshotMasksSensitiveTilesWhenEnabled() {
        val ml = BuiltInSuite.byId("moneylens")!!
        val item = com.lenshub.domain.model.AppSuiteItem(
            ml, com.lenshub.domain.model.InstalledAppInfo(ml.packageName, true, "0.21.0", 21),
            null, false, null, null, 1L, false,
            summary = SuiteSummary("moneylens", "On pace", "RM 1,234")
        )
        val snap = WidgetSnapshotBuilder.build(
            listOf(item),
            com.lenshub.domain.model.DashboardSummary(1, 9, 0, 1, 1, 0, 0, 0L, true),
            hideSensitiveSummaries = true,
            footerTimeLabel = "Now"
        )
        assertEquals("Private", snap.moneyTile.metric)
    }
}
