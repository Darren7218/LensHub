package com.lenshub.domain.logic

import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.ReleaseInfo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

@Serializable
private data class GitLabLinkDto(
    val name: String = "",
    val url: String = "",
    @SerialName("direct_asset_url") val directAssetUrl: String = ""
)

@Serializable
private data class GitLabAssetsDto(
    val links: List<GitLabLinkDto> = emptyList()
)

@Serializable
private data class GitLabReleaseDto(
    val name: String? = null,
    @SerialName("tag_name") val tagName: String = "",
    val description: String? = null,
    @SerialName("released_at") val releasedAt: String? = null,
    @SerialName("upcoming_release") val upcomingRelease: Boolean = false,
    val assets: GitLabAssetsDto = GitLabAssetsDto()
)

/**
 * Pure-JVM parser and endpoint builder for GitLab Releases API v4 (`gitlab.com` or self-hosted).
 */
object GitLabReleaseParser {

    private val json = Json { ignoreUnknownKeys = true }
    private val hostRegex = Regex("""^[A-Za-z0-9.\-]+$""")
    private val segmentRegex = Regex("""^[A-Za-z0-9_.\-]+$""")

    fun buildReleasesUrl(host: String, namespace: String, project: String, perPage: Int = 10): String {
        val cleanHost = host.trim().removePrefix("https://").removePrefix("http://").trimEnd('/').ifBlank { "gitlab.com" }
        val cleanNs = namespace.trim()
        val cleanProj = project.trim()
        require(hostRegex.matches(cleanHost)) { "Invalid GitLab host: $cleanHost" }
        require(segmentRegex.matches(cleanNs) && segmentRegex.matches(cleanProj)) {
            "Invalid GitLab project path: $cleanNs/$cleanProj"
        }
        val encoded = URLEncoder.encode("$cleanNs/$cleanProj", StandardCharsets.UTF_8.name())
        return "https://$cleanHost/api/v4/projects/$encoded/releases?per_page=${perPage.coerceIn(1, 20)}"
    }

    fun parseReleases(
        app: LensAppDescriptor,
        rawJson: String,
        host: String = app.sourceHost,
        fetchedAtMs: Long = System.currentTimeMillis()
    ): List<ReleaseInfo> {
        val dtos = json.decodeFromString<List<GitLabReleaseDto>>(rawJson)
        val cleanHost = host.trim().removePrefix("https://").removePrefix("http://").trimEnd('/').ifBlank { "gitlab.com" }
        return dtos.mapNotNull { dto ->
            if (dto.tagName.isBlank()) return@mapNotNull null
            val assets = dto.assets.links.mapNotNull { link ->
                val dl = link.directAssetUrl.ifBlank { link.url }
                if (dl.isBlank() || !dl.startsWith("https://", ignoreCase = true)) return@mapNotNull null
                val name = link.name.ifBlank { dl.substringAfterLast('/') }
                ReleaseAsset(
                    name = name,
                    downloadUrl = dl,
                    apiAssetUrl = "",
                    sizeBytes = 0L,
                    contentType = if (name.endsWith(".apk", ignoreCase = true)) {
                        "application/vnd.android.package-archive"
                    } else {
                        "text/plain"
                    }
                )
            }
            ReleaseInfo(
                appId = app.id,
                tagName = dto.tagName,
                releaseName = dto.name?.takeIf { it.isNotBlank() } ?: dto.tagName,
                body = dto.description.orEmpty(),
                htmlUrl = "https://$cleanHost/${app.githubOwner}/${app.githubRepo}/-/releases/${dto.tagName}",
                publishedAtIso = dto.releasedAt.orEmpty(),
                isPrerelease = dto.upcomingRelease,
                assets = assets,
                fetchedAtMs = fetchedAtMs
            )
        }
    }
}
