package com.lenshub.domain.logic

import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BackupArtifact
import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.InstalledAppInfo
import com.lenshub.domain.model.SigningHealthStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetentionAndSigningAndLanTest {

    private fun artifact(
        id: String,
        appId: String,
        mtime: Long,
        size: Long = 10_000L,
        status: BackupValidationStatus = BackupValidationStatus.VALID
    ) = BackupArtifact(
        id = id,
        appId = appId,
        format = BackupFormatKind.DEALLENS,
        fileName = "$id.json",
        documentUri = "content://vault/$id.json",
        relativePath = "$appId/$id.json",
        sizeBytes = size,
        lastModifiedMs = mtime,
        sha256 = "0".repeat(64),
        isEncrypted = false,
        validationStatus = status,
        summary = "ok"
    )

    @Test
    fun retentionPolicyNeverDeletesLastHealthyBackup() {
        val list = listOf(
            artifact("bad_newest", "deallens", 400L, status = BackupValidationStatus.INVALID),
            artifact("bad_2", "deallens", 300L, status = BackupValidationStatus.INVALID),
            artifact("good_old", "deallens", 100L, status = BackupValidationStatus.VALID)
        )
        val decision = RetentionPolicy.evaluate(list, keepPerApp = 2)
        assertTrue(decision.keep.any { it.id == "good_old" })
        assertEquals(2, decision.keep.size)
        assertEquals(1, decision.delete.size)
        assertEquals("bad_2", decision.delete.first().id)
    }

    @Test
    fun backupAnomalyGuardDetectsSevereShrink() {
        val ok = RetentionPolicy.checkSizeAnomaly("moneylens", 100_000L, 85_000L)
        assertFalse(ok.isAnomalous)

        val bad = RetentionPolicy.checkSizeAnomaly("moneylens", 100_000L, 40_000L)
        assertTrue(bad.isAnomalous)
        assertEquals(60, bad.shrinkPercent)
    }

    @Test
    fun signingAuditorFlagsMismatches() {
        val ml = BuiltInSuite.byId("moneylens")!!
        val cl = BuiltInSuite.byId("carlens")!!
        val dl = BuiltInSuite.byId("deallens")!!
        val items = listOf(
            AppSuiteItem(ml, InstalledAppInfo(ml.packageName, true, "0.20.0", signingCertSha256 = "aaa"), null, false, null, null, null, false),
            AppSuiteItem(cl, InstalledAppInfo(cl.packageName, true, "2.0.0", signingCertSha256 = "bbb"), null, false, null, null, null, false),
            AppSuiteItem(dl, InstalledAppInfo(dl.packageName, false), null, false, null, null, null, false)
        )
        val results = SigningAuditor.audit("AAA", items)
        assertEquals(SigningHealthStatus.MATCHES_HUB, results[0].status)
        assertEquals(SigningHealthStatus.MISMATCH, results[1].status)
        assertEquals(SigningHealthStatus.NOT_INSTALLED, results[2].status)
    }

    @Test
    fun lanSyncAuthChecksPinTokenAndPrivateIpv4() {
        val pin = LanSyncAuth.generatePin()
        val token = LanSyncAuth.generateToken()
        assertEquals(6, pin.length)
        assertTrue(token.length >= 32)
        assertTrue(LanSyncAuth.isAuthorized("Bearer $token", null, token, pin))
        assertTrue(LanSyncAuth.isAuthorized(null, pin, token, pin))
        assertFalse(LanSyncAuth.isAuthorized("Bearer wrong", "000000", token, pin))
        assertTrue(LanSyncAuth.isPrivateLanIpv4("192.168.1.42"))
        assertTrue(LanSyncAuth.isPrivateLanIpv4("10.0.0.5"))
        assertTrue(LanSyncAuth.isPrivateLanIpv4("172.16.4.8"))
        assertFalse(LanSyncAuth.isPrivateLanIpv4("8.8.8.8"))
        assertFalse(LanSyncAuth.isPrivateLanIpv4("172.32.0.1"))
    }

    @Test
    fun markdownLinesParsesHeadingsBulletsAndFences() {
        val md = """
            ## Release v2.0
            - Added **streaming** vault
            * Fixed [bug](https://example.com)
            ```
            code line
            ```
            Summary text
        """.trimIndent()
        val blocks = MarkdownLines.parse(md)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertEquals("Added streaming vault", (blocks[1] as MarkdownBlock.Bullet).text)
        assertEquals("Fixed bug", (blocks[2] as MarkdownBlock.Bullet).text)
        assertEquals("code line", (blocks[3] as MarkdownBlock.CodeLine).text)
        assertEquals("Summary text", (blocks[4] as MarkdownBlock.Paragraph).text)
    }

    @Test
    fun retentionPolicyHoldsAllBackupsForExcludedApps() {
        val items = (1..6).map { i -> artifact("a$i", "carlens", i * 1000L, status = BackupValidationStatus.VALID) }
        val decision = RetentionPolicy.evaluate(items, keepPerApp = 2, excludeAppIds = setOf("carlens"))
        assertEquals(6, decision.keep.size)
        assertEquals(0, decision.delete.size)
    }

    @Test
    fun widgetSnapshotSupportsCustomSlotConfig() {
        val custom = com.lenshub.domain.model.WidgetConfig(
            appWidgetId = 42,
            slot1AppId = "deallens",
            slot2AppId = "storagelens",
            slot3AppId = "moneylens",
            slot4AppId = "carlens",
            hideSensitive = true
        )
        val summary = com.lenshub.domain.model.DashboardSummary(4, 9, 0, 2, 2, 0, 0, 0L, true)
        val snap = WidgetSnapshotBuilder.build(emptyList(), summary, hideSensitiveSummaries = false, footerTimeLabel = "Now", widgetConfig = custom)
        assertEquals("Deals", snap.moneyTile.label)
        assertEquals("Storage", snap.carTile.label)
        assertEquals("Money", snap.careerTile.label)
        assertEquals("Car", snap.batteryTile.label)
    }
}
