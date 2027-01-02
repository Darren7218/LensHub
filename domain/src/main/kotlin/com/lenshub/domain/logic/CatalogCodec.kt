package com.lenshub.domain.logic

import com.lenshub.domain.model.HubCatalogExport
import com.lenshub.domain.model.LensAppDescriptor
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Portable JSON exporter/importer for DarrenHub's entire tracked app catalog (`darrenhub-catalog.json`).
 */
object CatalogCodec {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun export(apps: List<LensAppDescriptor>, exportedAtMs: Long = System.currentTimeMillis()): String {
        val payload = HubCatalogExport(
            schemaVersion = 1,
            exportedAtMs = exportedAtMs,
            appName = "DarrenHub",
            apps = apps
        )
        return json.encodeToString(payload)
    }

    fun import(rawJson: String): List<LensAppDescriptor> {
        val parsed = json.decodeFromString<HubCatalogExport>(rawJson)
        require(parsed.schemaVersion == 1) { "Unsupported catalog schema version: ${parsed.schemaVersion}" }
        return parsed.apps.filter { it.id.isNotBlank() && it.displayName.isNotBlank() }
    }
}
