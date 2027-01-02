package com.lenshub.domain.logic

import com.lenshub.domain.model.DriverSourceDescriptor
import com.lenshub.domain.model.ReleaseAsset
import java.util.Locale

/**
 * Built-in GPU driver sources and asset picker for Galaxy S25 Ultra (Adreno 830) / Eden / DroidDeck.
 */
object DriverAssetSelector {

    val defaultSources: List<DriverSourceDescriptor> = listOf(
        DriverSourceDescriptor(
            id = "adrenotools_k11mch1",
            displayName = "AdrenoTools / Qualcomm Drivers",
            owner = "K11MCH1",
            repo = "AdrenoToolsDrivers",
            subtitle = "Turnip & Qualcomm OEM drivers (.adpkg.zip) for Adreno GPUs",
            recommendedForS25 = true
        ),
        DriverSourceDescriptor(
            id = "droiddeck_nonadreno",
            displayName = "DroidDeck Non-Adreno Drivers",
            owner = "The412Banner",
            repo = "droiddeck-nonadreno-drivers",
            subtitle = "Experimental Mali / Xclipse drivers (skip on Snapdragon Adreno)",
            recommendedForS25 = false
        )
    )

    fun filterDriverAssets(assets: List<ReleaseAsset>): List<ReleaseAsset> =
        assets.filter { a ->
            val lower = a.name.lowercase(Locale.ROOT)
            (lower.endsWith(".adpkg.zip") || lower.endsWith(".zip")) &&
                !lower.contains("source") &&
                !lower.contains("debug") &&
                !lower.contains("checksum")
        }.sortedByDescending { scoreDriverAsset(it.name.lowercase(Locale.ROOT)) }

    private fun scoreDriverAsset(lower: String): Int {
        var score = 0
        if (lower.endsWith(".adpkg.zip")) score += 50
        if (lower.contains("830") || lower.contains("a8xx") || lower.contains("elite")) score += 30
        if (lower.contains("turnip")) score += 20
        if (lower.contains("qualcomm") || lower.contains("840")) score += 15
        if (lower.contains("nonadreno") || lower.contains("xclipse") || lower.contains("mali")) score -= 40
        return score
    }
}
