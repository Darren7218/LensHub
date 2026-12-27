package com.lenshub.domain.logic

import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.InstalledAppInfo
import com.lenshub.domain.model.SigningHealthStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewPackageFallbackTest {

    @Test
    fun batteryLensMatchesBothStableAndPreviewPackageIds() {
        val battery = BuiltInSuite.byId("batterylens")!!
        assertEquals(
            listOf("com.darren.batterylens", "com.darren.batterylens.preview33"),
            battery.candidatePackageNames
        )
        assertTrue(battery.matchesPackage("com.darren.batterylens"))
        assertTrue(battery.matchesPackage("com.darren.batterylens.preview33"))
        assertFalse(battery.matchesPackage("com.example.other"))
        assertEquals("batterylens", BuiltInSuite.byPackage("com.darren.batterylens.preview33")?.id)
    }

    @Test
    fun signingAuditorReportsResolvedInstalledPackageName() {
        val battery = BuiltInSuite.byId("batterylens")!!
        val item = AppSuiteItem(
            descriptor = battery,
            installed = InstalledAppInfo(
                packageName = "com.darren.batterylens.preview33",
                isInstalled = true,
                versionName = "3.4-preview",
                versionCode = 8L,
                signingCertSha256 = "abcd1234"
            ),
            latestRelease = null,
            hasUpdate = false,
            selectedAsset = null,
            latestBackup = null,
            backupAgeDays = null,
            isBackupStale = false
        )
        val audits = SigningAuditor.audit("abcd1234", listOf(item))
        assertEquals(1, audits.size)
        assertEquals("com.darren.batterylens.preview33", audits[0].packageName)
        assertEquals(SigningHealthStatus.MATCHES_HUB, audits[0].status)
    }
}
