package com.lenshub.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class ReleaseSourceType(val label: String) {
    GITHUB_RELEASE("GitHub"),
    GITLAB_RELEASE("GitLab"),
    DIRECT_APK_URL("Direct URL"),
    LOCAL_ONLY("Local APK")
}

@Serializable
enum class TrustPinStatus {
    MATCH_HUB,
    MISMATCH_HUB,
    PINNED_OK,
    PINNED_MISMATCH,
    UNPINNED,
    NOT_INSTALLED,
    UNKNOWN
}

@Serializable
data class TrustPinResult(
    val appId: String,
    val displayName: String,
    val packageName: String,
    val status: TrustPinStatus,
    val installedSha256: String? = null,
    val expectedSha256: String? = null,
    val isSuiteApp: Boolean = false
)

@Serializable
data class DriverSourceDescriptor(
    val id: String,
    val displayName: String,
    val owner: String,
    val repo: String,
    val subtitle: String,
    val recommendedForS25: Boolean = true
)

@Serializable
data class DriverReleaseItem(
    val sourceId: String,
    val sourceName: String,
    val tagName: String,
    val assetName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val publishedAtIso: String,
    val recommendedForS25: Boolean = true,
    val notes: String = ""
)

@Serializable
data class SavedDriverRecord(
    val id: String,
    val sourceId: String,
    val tagName: String,
    val fileName: String,
    val sha256: String,
    val savedUri: String,
    val sizeBytes: Long,
    val savedAtMs: Long
)

@Serializable
enum class DownloadJobStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    VERIFYING,
    COMPLETED,
    CANCELLED,
    FAILED
}

@Serializable
data class DownloadJobState(
    val id: String,
    val appId: String,
    val fileName: String,
    val url: String,
    val bytesRead: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: DownloadJobStatus = DownloadJobStatus.QUEUED,
    val errorMessage: String = "",
    val updatedAtMs: Long = 0L
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Serializable
data class LegadoBackupStats(
    val bookCount: Int = 0,
    val bookSourceCount: Int = 0,
    val rssSourceCount: Int = 0,
    val bookmarkCount: Int = 0,
    val ruleCount: Int = 0,
    val hasReadRecord: Boolean = false,
    val markerCount: Int = 0
) {
    fun toSummary(): String {
        val parts = mutableListOf<String>()
        if (bookCount > 0) parts.add("$bookCount book${if (bookCount == 1) "" else "s"}")
        if (bookSourceCount > 0) parts.add("$bookSourceCount source${if (bookSourceCount == 1) "" else "s"}")
        if (rssSourceCount > 0) parts.add("$rssSourceCount RSS")
        if (bookmarkCount > 0) parts.add("$bookmarkCount bookmark${if (bookmarkCount == 1) "" else "s"}")
        if (ruleCount > 0) parts.add("$ruleCount rule${if (ruleCount == 1) "" else "s"}")
        if (hasReadRecord) parts.add("read history")
        return if (parts.isNotEmpty()) {
            "Legado ZIP (${parts.joinToString(", ")})"
        } else {
            "Legado ZIP ($markerCount section${if (markerCount == 1) "" else "s"})"
        }
    }
}

@Serializable
data class HubCatalogExport(
    val schemaVersion: Int = 1,
    val exportedAtMs: Long,
    val appName: String = "DarrenHub",
    val apps: List<LensAppDescriptor>
)
