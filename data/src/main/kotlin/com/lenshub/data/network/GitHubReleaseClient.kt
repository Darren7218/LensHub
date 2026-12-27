package com.lenshub.data.network

import com.lenshub.domain.logic.AssetSelector
import com.lenshub.domain.logic.ChecksumParser
import com.lenshub.domain.model.DiscoveredGitHubApp
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.ReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class GitHubAssetDto(
    val name: String = "",
    val url: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
    @SerialName("content_type") val contentType: String = ""
)

@Serializable
private data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String? = null,
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("published_at") val publishedAt: String? = null,
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList()
)

@Serializable
private data class GitHubRepoDto(
    val name: String = "",
    val description: String? = null,
    val fork: Boolean = false,
    val archived: Boolean = false,
    @SerialName("pushed_at") val pushedAt: String? = null
)

sealed interface FetchReleaseOutcome {
    data object NotModified : FetchReleaseOutcome
    data object NotFound : FetchReleaseOutcome
    data class Updated(val info: ReleaseInfo, val etag: String) : FetchReleaseOutcome
}

private data class HttpTextResponse(
    val status: Int,
    val body: String?,
    val etag: String
)

class GitHubApiException(message: String, val statusCode: Int = 0) : Exception(message)

/**
 * HTTPS-only GitHub Releases API client with ETag `304 Not Modified` support.
 * Security: PAT & API-version headers are ONLY attached to requests targeting `api.github.com`
 * and are never forwarded across redirects to CDN hosts like `objects.githubusercontent.com`.
 */
@Singleton
class GitHubReleaseClient @Inject constructor() {

    private val json = Json { ignoreUnknownKeys = true }
    private val repoSegmentRegex = Regex("""^[A-Za-z0-9_.\-]+$""")

    suspend fun fetchLatestReleaseConditional(
        app: LensAppDescriptor,
        includePrereleases: Boolean,
        pat: String?,
        previousEtag: String?
    ): FetchReleaseOutcome = withContext(Dispatchers.IO) {
        if (!app.hasGitHubRepo) return@withContext FetchReleaseOutcome.NotFound
        validateRepo(app)

        val endpoint = if (includePrereleases) {
            "https://api.github.com/repos/${app.githubOwner}/${app.githubRepo}/releases?per_page=10"
        } else {
            "https://api.github.com/repos/${app.githubOwner}/${app.githubRepo}/releases/latest"
        }

        val resp = executeTextGet(
            urlStr = endpoint,
            accept = "application/vnd.github+json",
            pat = pat,
            ifNoneMatch = previousEtag?.takeIf { it.isNotBlank() }
        )
        when (resp.status) {
            304 -> FetchReleaseOutcome.NotModified
            404 -> FetchReleaseOutcome.NotFound
            else -> {
                val body = resp.body ?: return@withContext FetchReleaseOutcome.NotFound
                val dto = if (includePrereleases) {
                    json.decodeFromString<List<GitHubReleaseDto>>(body).firstOrNull { !it.draft }
                        ?: return@withContext FetchReleaseOutcome.NotFound
                } else {
                    json.decodeFromString<GitHubReleaseDto>(body)
                }
                FetchReleaseOutcome.Updated(
                    info = buildReleaseInfo(app, dto, resp.etag, pat),
                    etag = resp.etag
                )
            }
        }
    }

    suspend fun fetchReleaseHistory(
        app: LensAppDescriptor,
        limit: Int,
        pat: String?
    ): List<ReleaseInfo> = withContext(Dispatchers.IO) {
        if (!app.hasGitHubRepo) return@withContext emptyList()
        validateRepo(app)
        val capped = limit.coerceIn(1, 15)
        val endpoint = "https://api.github.com/repos/${app.githubOwner}/${app.githubRepo}/releases?per_page=$capped"
        val resp = executeTextGet(endpoint, "application/vnd.github+json", pat)
        if (resp.status == 404 || resp.body.isNullOrBlank()) return@withContext emptyList()
        val list = json.decodeFromString<List<GitHubReleaseDto>>(resp.body)
        list.filter { !it.draft }.map { dto ->
            buildReleaseInfo(app, dto, etag = "", pat = pat, fetchChecksums = false)
        }
    }

    suspend fun discoverReposWithApks(
        owner: String,
        existingApps: List<LensAppDescriptor>,
        pat: String?
    ): List<DiscoveredGitHubApp> = withContext(Dispatchers.IO) {
        val cleanOwner = owner.trim()
        require(repoSegmentRegex.matches(cleanOwner)) { "Invalid GitHub username/org: $cleanOwner" }
        val resp = executeTextGet(
            urlStr = "https://api.github.com/users/$cleanOwner/repos?per_page=100&sort=pushed",
            accept = "application/vnd.github+json",
            pat = pat
        )
        if (resp.status == 404 || resp.body.isNullOrBlank()) return@withContext emptyList()
        val repos = json.decodeFromString<List<GitHubRepoDto>>(resp.body)
            .filter { !it.archived && it.name.isNotBlank() && repoSegmentRegex.matches(it.name) }
            .take(40)
        val sem = Semaphore(4)
        coroutineScope {
            repos.map { repo ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        runCatching {
                            val relResp = executeTextGet(
                                urlStr = "https://api.github.com/repos/$cleanOwner/${repo.name}/releases/latest",
                                accept = "application/vnd.github+json",
                                pat = pat
                            )
                            if (relResp.status != 200 || relResp.body.isNullOrBlank()) return@runCatching null
                            val dto = json.decodeFromString<GitHubReleaseDto>(relResp.body)
                            val apks = dto.assets
                                .filter {
                                    it.name.endsWith(".apk", ignoreCase = true) &&
                                        !it.name.contains("androidtest", ignoreCase = true) &&
                                        (it.browserDownloadUrl.isNotBlank() || it.url.isNotBlank())
                                }
                                .map {
                                    ReleaseAsset(
                                        name = it.name,
                                        downloadUrl = it.browserDownloadUrl,
                                        apiAssetUrl = it.url,
                                        sizeBytes = it.size,
                                        contentType = it.contentType
                                    )
                                }
                            if (apks.isEmpty()) return@runCatching null
                            val tracked = existingApps.any {
                                it.githubOwner.equals(cleanOwner, ignoreCase = true) &&
                                    it.githubRepo.equals(repo.name, ignoreCase = true)
                            }
                            DiscoveredGitHubApp(
                                owner = cleanOwner,
                                repo = repo.name,
                                description = repo.description.orEmpty().trim(),
                                isFork = repo.fork,
                                latestTag = dto.tagName,
                                apkAssets = apks,
                                alreadyTracked = tracked
                            )
                        }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }.sortedWith(compareBy<DiscoveredGitHubApp> { it.alreadyTracked }.thenBy { it.repo.lowercase() })
    }

    suspend fun downloadAssetToFile(
        asset: ReleaseAsset,
        destFile: File,
        pat: String?,
        expectedSha256: String?,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val useApiUrl = !pat.isNullOrBlank() && asset.apiAssetUrl.isNotBlank()
        val startUrl = if (useApiUrl) asset.apiAssetUrl else asset.downloadUrl
        if (startUrl.isBlank()) {
            throw GitHubApiException("Release asset '${asset.name}' has no downloadable URL.")
        }
        val accept = if (useApiUrl) "application/octet-stream" else "*/*"

        val tempFile = File(destFile.parentFile, "${destFile.name}.part")
        tempFile.parentFile?.mkdirs()

        val conn = openWithRedirects(startUrl, accept, pat, ifNoneMatch = null)
        try {
            val status = conn.responseCode
            if (status !in 200..299) {
                throw GitHubApiException("Download failed (HTTP $status)", status)
            }
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: asset.sizeBytes
            val md = MessageDigest.getInstance("SHA-256")
            var bytesRead = 0L

            conn.inputStream.use { input ->
                BufferedOutputStream(FileOutputStream(tempFile)).use { out ->
                    val buf = ByteArray(16 * 1024)
                    var lastReport = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        bytesRead += n
                        if (bytesRead > MAX_APK_BYTES) {
                            throw GitHubApiException("Asset exceeds 350 MB safety limit.")
                        }
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                        if (bytesRead - lastReport >= 65_536L || bytesRead == total) {
                            lastReport = bytesRead
                            onProgress(bytesRead, total)
                        }
                    }
                    out.flush()
                }
            }
            onProgress(bytesRead, total)

            val actualSha = md.digest().joinToString("") { "%02x".format(it) }
            if (!expectedSha256.isNullOrBlank() && !actualSha.equals(expectedSha256, ignoreCase = true)) {
                tempFile.delete()
                throw GitHubApiException(
                    "SHA-256 mismatch for ${asset.name}. Expected ${expectedSha256.take(12)}…, got ${actualSha.take(12)}…."
                )
            }
            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            actualSha
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    private fun buildReleaseInfo(
        app: LensAppDescriptor,
        dto: GitHubReleaseDto,
        etag: String,
        pat: String?,
        fetchChecksums: Boolean = true
    ): ReleaseInfo {
        val assets = dto.assets
            .filter { it.name.isNotBlank() && (it.browserDownloadUrl.isNotBlank() || it.url.isNotBlank()) }
            .map {
                ReleaseAsset(
                    name = it.name,
                    downloadUrl = it.browserDownloadUrl,
                    apiAssetUrl = it.url,
                    sizeBytes = it.size,
                    contentType = it.contentType
                )
            }

        val checksums = linkedMapOf<String, String>()
        if (fetchChecksums) {
            for (asset in assets.filter { AssetSelector.isChecksumAsset(it.name) && it.sizeBytes <= 65_536L }) {
                runCatching {
                    val targetUrl = if (!pat.isNullOrBlank() && asset.apiAssetUrl.isNotBlank()) {
                        asset.apiAssetUrl
                    } else {
                        asset.downloadUrl
                    }
                    if (targetUrl.isBlank()) return@runCatching
                    val accept = if (targetUrl == asset.apiAssetUrl) "application/octet-stream" else "*/*"
                    val res = executeTextGet(targetUrl, accept, pat, maxBytes = 65_536)
                    if (res.status == 200 && !res.body.isNullOrBlank()) {
                        checksums.putAll(ChecksumParser.parse(res.body, asset.name))
                    }
                }
            }
        }

        return ReleaseInfo(
            appId = app.id,
            tagName = dto.tagName,
            releaseName = dto.name?.takeIf { it.isNotBlank() } ?: dto.tagName,
            body = dto.body.orEmpty(),
            htmlUrl = dto.htmlUrl,
            publishedAtIso = dto.publishedAt.orEmpty(),
            isPrerelease = dto.prerelease,
            assets = assets,
            fetchedAtMs = System.currentTimeMillis(),
            checksums = checksums,
            etag = etag
        )
    }

    private fun validateRepo(app: LensAppDescriptor) {
        require(repoSegmentRegex.matches(app.githubOwner) && repoSegmentRegex.matches(app.githubRepo)) {
            "Invalid GitHub repository name: ${app.githubOwner}/${app.githubRepo}"
        }
    }

    private fun executeTextGet(
        urlStr: String,
        accept: String,
        pat: String?,
        maxBytes: Int = 2 * 1024 * 1024,
        ifNoneMatch: String? = null
    ): HttpTextResponse {
        val conn = openWithRedirects(urlStr, accept, pat, ifNoneMatch)
        return try {
            val status = conn.responseCode
            val etag = conn.getHeaderField("ETag").orEmpty()
            when (status) {
                200 -> {
                    val text = conn.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            total += n
                            if (total > maxBytes) {
                                throw GitHubApiException("Response too large.")
                            }
                            out.write(buf, 0, n)
                        }
                        String(out.toByteArray(), StandardCharsets.UTF_8)
                    }
                    HttpTextResponse(200, text, etag)
                }
                304 -> HttpTextResponse(304, null, etag.ifBlank { ifNoneMatch.orEmpty() })
                404 -> HttpTextResponse(404, null, "")
                403, 429 -> {
                    val remaining = conn.getHeaderField("X-RateLimit-Remaining")
                    val msg = if (remaining == "0") {
                        "GitHub API rate limit reached. Add a PAT in Settings or try later."
                    } else {
                        "GitHub access denied (HTTP $status)."
                    }
                    throw GitHubApiException(msg, status)
                }
                401 -> throw GitHubApiException("Invalid GitHub PAT (HTTP 401).", status)
                else -> throw GitHubApiException("GitHub API error (HTTP $status).", status)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openWithRedirects(
        startUrl: String,
        accept: String,
        pat: String?,
        ifNoneMatch: String?
    ): HttpURLConnection {
        var currentUrl = URL(startUrl)
        var hops = 0
        while (hops < 6) {
            require(currentUrl.protocol.equals("https", ignoreCase = true)) {
                "Refusing non-HTTPS URL: $currentUrl"
            }
            val conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "DarrenHub-Android/5.0")
                if (currentUrl.host.equals("api.github.com", ignoreCase = true)) {
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                    if (!pat.isNullOrBlank()) {
                        setRequestProperty("Authorization", "Bearer $pat")
                    }
                    if (!ifNoneMatch.isNullOrBlank()) {
                        setRequestProperty("If-None-Match", ifNoneMatch)
                    }
                }
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw GitHubApiException("Redirect without Location header.", code)
                currentUrl = URL(currentUrl, loc)
                hops++
                continue
            }
            return conn
        }
        throw GitHubApiException("Too many HTTP redirects.")
    }

    private companion object {
        const val MAX_APK_BYTES = 350L * 1024L * 1024L
    }
}
