package com.lenshub.domain.logic

import com.lenshub.domain.model.AppSigningAudit
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.SigningHealthStatus

/**
 * Compares every installed *Lens app's signing certificate SHA-256 against LensHub's own signer.
 * Any mismatch blocks Android `signature`-level `com.lenshub.permission.BRIDGE` IPC.
 */
object SigningAuditor {

    fun audit(
        hubCertSha256: String?,
        items: List<AppSuiteItem>
    ): List<AppSigningAudit> {
        val normHub = hubCertSha256?.trim()?.lowercase()
        return items.map { item ->
            val inst = item.installed
            val normApp = inst.signingCertSha256?.trim()?.lowercase()
            val status = when {
                !inst.isInstalled -> SigningHealthStatus.NOT_INSTALLED
                normHub.isNullOrBlank() || normApp.isNullOrBlank() -> SigningHealthStatus.UNKNOWN
                normHub == normApp -> SigningHealthStatus.MATCHES_HUB
                else -> SigningHealthStatus.MISMATCH
            }
            AppSigningAudit(
                appId = item.descriptor.id,
                displayName = item.descriptor.displayName,
                packageName = inst.packageName.ifBlank { item.descriptor.packageName },
                status = status,
                installedSha256 = inst.signingCertSha256
            )
        }
    }
}
