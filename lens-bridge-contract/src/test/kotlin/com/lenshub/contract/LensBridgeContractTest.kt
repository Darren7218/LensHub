package com.lenshub.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LensBridgeContractTest {

    @Test
    fun buildsEscapedSummaryAndAlertJson() {
        val summary = LensBridgeContract.buildSummaryJson(
            appId = "moneylens",
            metric = "RM \"42.00\"",
            headline = "Line1\nLine2",
            updatedAtMs = 123L
        )
        assertTrue(summary.contains("\\\"42.00\\\""))
        assertTrue(summary.contains("Line1\\nLine2"))
        assertEquals(3, LensBridgeContract.PROTOCOL_VERSION)

        val alert = LensBridgeContract.buildAlertJson(
            id = "a1",
            appId = "carlens",
            category = "doc",
            title = "Road tax due",
            dueAtEpochMs = 999L,
            severity = "WARNING"
        )
        assertTrue(alert.contains("\"severity\":\"WARNING\""))
        assertTrue(alert.contains("\"dismissed\":false"))
        val arr = LensBridgeContract.buildAlertsArrayJson(listOf(alert))
        assertTrue(arr.startsWith("[") && arr.endsWith("]"))
        assertEquals("com.lenshub.action.SYNC_ALERTS", LensBridgeContract.ACTION_SYNC_ALERTS)
        assertEquals("com.lenshub.action.RESTORE_RESULT", LensBridgeContract.ACTION_RESTORE_RESULT)
    }
}
