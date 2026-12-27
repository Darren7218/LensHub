package com.lenshub.domain.logic

import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.AppSuiteItem

/**
 * Pure-JVM planner for multi-app "Update All" batches.
 * Guarantee: `lenshub` self-update is ALWAYS placed last so LensHub never kills itself mid-queue.
 */
object UpdateQueuePlanner {

    fun plan(items: List<AppSuiteItem>): List<AppSuiteItem> {
        val eligible = items.filter {
            it.hasUpdate &&
                it.descriptor.platform == AppPlatform.ANDROID &&
                it.selectedAsset != null
        }
        val others = eligible.filter { it.descriptor.id != "lenshub" }
            .sortedBy { it.descriptor.displayName.lowercase() }
        val self = eligible.filter { it.descriptor.id == "lenshub" }
        return others + self
    }
}
