package com.lenshub.domain.logic

import com.lenshub.domain.model.AppCategory
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.TrustPinResult
import com.lenshub.domain.model.TrustPinStatus
import java.util.Locale

/**
 * Pure-JVM signing trust evaluator:
 * - `LENS_SUITE` apps must share DarrenHub's signing certificate (`com.lenshub.permission.BRIDGE`).
 * - Third-party / forked apps (`DroidDeck`, `Legado`, GitHub/GitLab discoveries) use TOFU pinning
 *   against `descriptor.pinnedCertSha256` so hijacked mirrors or unexpected re-signs are caught loudly.
 */
object TrustPinEvaluator {

    fun evaluateAll(hubCertSha256: String?, items: List<AppSuiteItem>): List<TrustPinResult> =
        items.filter { it.descriptor.id != "lenshub" }.map { evaluate(hubCertSha256, it) }

    fun evaluate(hubCertSha256: String?, item: AppSuiteItem): TrustPinResult {
        val desc = item.descriptor
        val inst = item.installed
        val pkg = inst.packageName.ifBlank { desc.packageName }
        val isSuite = desc.category == AppCategory.LENS_SUITE
        val normInst = inst.signingCertSha256?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }

        if (!inst.isInstalled) {
            return TrustPinResult(
                appId = desc.id,
                displayName = desc.displayName,
                packageName = pkg,
                status = TrustPinStatus.NOT_INSTALLED,
                expectedSha256 = if (isSuite) hubCertSha256 else desc.pinnedCertSha256.ifBlank { null },
                isSuiteApp = isSuite
            )
        }
        if (normInst == null) {
            return TrustPinResult(
                appId = desc.id,
                displayName = desc.displayName,
                packageName = pkg,
                status = TrustPinStatus.UNKNOWN,
                isSuiteApp = isSuite
            )
        }
        return if (isSuite) {
            val normHub = hubCertSha256?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
            val status = when {
                normHub == null -> TrustPinStatus.UNKNOWN
                normHub == normInst -> TrustPinStatus.MATCH_HUB
                else -> TrustPinStatus.MISMATCH_HUB
            }
            TrustPinResult(desc.id, desc.displayName, pkg, status, normInst, normHub, true)
        } else {
            val normPin = desc.pinnedCertSha256.trim().lowercase(Locale.ROOT).takeIf { it.isNotBlank() }
            val status = when {
                normPin == null -> TrustPinStatus.UNPINNED
                normPin == normInst -> TrustPinStatus.PINNED_OK
                else -> TrustPinStatus.PINNED_MISMATCH
            }
            TrustPinResult(desc.id, desc.displayName, pkg, status, normInst, normPin, false)
        }
    }

    fun matchesPinnedOrInstalled(
        pinnedSha256: String?,
        installedSha256: String?,
        candidateArchiveSha256: String?
    ): Boolean {
        val arch = candidateArchiveSha256?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: return true
        val expected = pinnedSha256?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
            ?: installedSha256?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
            ?: return true
        return expected == arch
    }
}
