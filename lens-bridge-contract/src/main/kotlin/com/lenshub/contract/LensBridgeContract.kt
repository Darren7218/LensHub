package com.lenshub.contract

/**
 * Zero-dependency canonical IPC contract for `lens-bridge-v3`.
 * Compatible with both Java (`MoneyLens`, `BatteryLens`) and Kotlin (`CarLens`, `DealLens`,
 * `CareerLens`, `StorageLens`) apps via Gradle `includeBuild` or `mavenLocal()`.
 */
object LensBridgeContract {
    const val PROTOCOL_VERSION = 3
    const val PERMISSION = "com.lenshub.permission.BRIDGE"
    const val HUB_PACKAGE = "com.lenshub.app"

    const val ACTION_EXPORT_BACKUP = "com.lenshub.action.EXPORT_BACKUP"
    const val ACTION_BACKUP_RESULT = "com.lenshub.action.BACKUP_RESULT"
    const val ACTION_RESTORE_BACKUP = "com.lenshub.action.RESTORE_BACKUP"
    const val ACTION_RESTORE_RESULT = "com.lenshub.action.RESTORE_RESULT"
    const val ACTION_IMPORT_EXPENSE = "com.lenshub.action.IMPORT_EXPENSE"
    const val ACTION_REQUEST_SUMMARY = "com.lenshub.action.REQUEST_SUMMARY"
    const val ACTION_PUBLISH_SUMMARY = "com.lenshub.action.PUBLISH_SUMMARY"
    const val ACTION_PUBLISH_ALERT = "com.lenshub.action.PUBLISH_ALERT"
    const val ACTION_SYNC_ALERTS = "com.lenshub.action.SYNC_ALERTS"

    const val EXTRA_REQUEST_ID = "extra_request_id"
    const val EXTRA_APP_ID = "extra_app_id"
    const val EXTRA_TARGET_URI = "extra_target_uri"
    const val EXTRA_REPLY_PACKAGE = "extra_reply_package"
    const val EXTRA_SUCCESS = "extra_success"
    const val EXTRA_MESSAGE = "extra_message"
    const val EXTRA_BYTES = "extra_bytes"
    const val EXTRA_PAYLOAD_JSON = "extra_payload_json"
    const val EXTRA_SUMMARY_JSON = "extra_summary_json"
    const val EXTRA_ALERT_JSON = "extra_alert_json"
    const val EXTRA_ALERTS_JSON = "extra_alerts_json"

    @JvmStatic
    fun buildSummaryJson(
        appId: String,
        metric: String,
        headline: String,
        detail: String = "",
        updatedAtMs: Long = System.currentTimeMillis()
    ): String = buildString {
        append('{')
        append("\"appId\":\"").append(escapeJson(appId)).append("\",")
        append("\"metric\":\"").append(escapeJson(metric)).append("\",")
        append("\"headline\":\"").append(escapeJson(headline)).append("\",")
        append("\"detail\":\"").append(escapeJson(detail)).append("\",")
        append("\"updatedAtMs\":").append(updatedAtMs)
        append('}')
    }

    @JvmStatic
    fun buildAlertJson(
        id: String,
        appId: String,
        category: String,
        title: String,
        dueAtEpochMs: Long,
        severity: String = "INFO",
        detail: String = ""
    ): String = buildString {
        append('{')
        append("\"id\":\"").append(escapeJson(id)).append("\",")
        append("\"appId\":\"").append(escapeJson(appId)).append("\",")
        append("\"category\":\"").append(escapeJson(category)).append("\",")
        append("\"title\":\"").append(escapeJson(title)).append("\",")
        append("\"detail\":\"").append(escapeJson(detail)).append("\",")
        append("\"dueAtEpochMs\":").append(dueAtEpochMs).append(',')
        append("\"severity\":\"").append(escapeJson(severity)).append("\",")
        append("\"dismissed\":false")
        append('}')
    }

    @JvmStatic
    fun buildAlertsArrayJson(alertJsonObjects: List<String>): String =
        alertJsonObjects.joinToString(prefix = "[", postfix = "]", separator = ",")

    private fun escapeJson(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }
}
