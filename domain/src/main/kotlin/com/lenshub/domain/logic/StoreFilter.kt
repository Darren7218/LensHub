package com.lenshub.domain.logic

import com.lenshub.domain.model.AppCategory
import com.lenshub.domain.model.AppSuiteItem
import java.util.Locale

enum class StoreQuickFilter(val label: String) {
    ALL("All"),
    INSTALLED("Installed"),
    UPDATES("Updates")
}

/**
 * Pure-JVM filtering and ordering for DarrenHub's App Store catalog.
 */
object StoreFilter {

    fun filterAndSort(
        items: List<AppSuiteItem>,
        query: String,
        selectedCategory: AppCategory?,
        quickFilter: StoreQuickFilter
    ): List<AppSuiteItem> {
        val q = query.trim().lowercase(Locale.ROOT)
        return items.filter { item ->
            val desc = item.descriptor
            val categoryMatch = selectedCategory == null || desc.category == selectedCategory
            val quickMatch = when (quickFilter) {
                StoreQuickFilter.ALL -> true
                StoreQuickFilter.INSTALLED -> item.installed.isInstalled
                StoreQuickFilter.UPDATES -> item.hasUpdate
            }
            val queryMatch = q.isEmpty() ||
                desc.displayName.lowercase(Locale.ROOT).contains(q) ||
                desc.subtitle.lowercase(Locale.ROOT).contains(q) ||
                desc.packageName.lowercase(Locale.ROOT).contains(q) ||
                desc.githubRepo.lowercase(Locale.ROOT).contains(q) ||
                desc.category.label.lowercase(Locale.ROOT).contains(q)
            categoryMatch && quickMatch && queryMatch
        }.sortedWith(
            compareByDescending<AppSuiteItem> { it.hasUpdate }
                .thenByDescending { it.descriptor.isFavorite }
                .thenByDescending { it.installed.isInstalled }
                .thenBy { it.descriptor.category.ordinal }
                .thenBy { it.descriptor.displayName.lowercase(Locale.ROOT) }
        )
    }

    fun slugifyRepo(repo: String): String =
        repo.lowercase(Locale.ROOT).replace(Regex("""[^a-z0-9]+"""), "_").trim('_').ifBlank { "app" }
}
