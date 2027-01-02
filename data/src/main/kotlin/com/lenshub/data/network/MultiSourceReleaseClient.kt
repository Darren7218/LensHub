package com.lenshub.data.network

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.lenshub.domain.logic.AssetSelector
import com.lenshub.domain.logic.ChecksumParser
import com.lenshub.domain.logic.DriverAssetSelector
import com.lenshub.domain.logic.GitLabReleaseParser
import com.lenshub.domain.model.DriverReleaseItem
import com.lenshub.domain.model.DriverSourceDescriptor
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.ReleaseInfo
import com.lenshub.domain.model.ReleaseSourceType
import com.lenshub.domain.model.SavedDriverRecord
import com.lenshub.domain.repository.DriverSourceClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Multi-source release resolver supporting GitHub Releases, GitLab Releases API v4
 * (with automatic fallback to a GitHub mirror), and direct HTTPS APK URLs.
 */
@Singleton
class MultiSourceReleaseClient @Inject constructor(
    private val githubClient: GitHubReleaseClient
) {

    suspend fun fetchLatest(
        app: LensAppDescriptor,
        includePrereleases: Boolean,
        pat: String?,
        previousEtag: String?
    ): FetchReleaseOutcome = withContext(Dispatchers.IO) {
        when (app.sourceType) {
            ReleaseSourceType.LOCAL_ONLY -> FetchReleaseOutcome.NotFound
            ReleaseSourceType.GITHUB_RELEASE ->
                githubClient.fetchLatestReleaseConditional(app, includePrereleases, pat, previousEtag)
            ReleaseSourceType.GITLAB_RELEASE -> {
                val primary = runCatching { fetchGitLabLatest(app, includePrereleases) }
                val primaryOk = primary.getOrNull()
                if (primaryOk is FetchReleaseOutcome.Updated) {
                    return@withContext primaryOk
                }
                // Automatic mirror fallback (e.g., Darren7218/DroidDeck on GitHub if GitLab is down)
                val fb = app.fallbackGithubRepo.trim()
                if (fb.contains('/')) {
                    val fbOwner = fb.substringBefore('/')
                    val fbRepo = fb.substringAfter('/')
                    val mirrorDesc = app.copy(
                        sourceType = ReleaseSourceType.GITHUB_RELEASE,
                        githubOwner = fbOwner,
                        githubRepo = fbRepo
                    )
                    return@withContext githubClient.fetchLatestReleaseConditional(mirrorDesc, includePrereleases, pat, previousEtag)
                }
                primary.getOrThrow()
            }
            ReleaseSourceType.DIRECT_APK_URL -> fetchDirectApk(app)
        }
    }

    suspend fun fetchHistory(
        app: LensAppDescriptor,
        limit: Int,
        pat: String?
    ): List<ReleaseInfo> = withContext(Dispatchers.IO) {
        when (app.sourceType) {
            ReleaseSourceType.LOCAL_ONLY -> emptyList()
            ReleaseSourceType.GITHUB_RELEASE -> githubClient.fetchReleaseHistory(app, limit, pat)
            ReleaseSourceType.GITLAB_RELEASE -> {
                runCatching {
                    val url = GitLabReleaseParser.buildReleasesUrl(app.sourceHost, app.githubOwner, app.githubRepo, limit)
                    val body = getTextHttps(url) ?: return@runCatching emptyList()
                    GitLabReleaseParser.parseReleases(app, body, app.sourceHost)
                }.getOrElse {
                    val fb = app.fallbackGithubRepo.trim()
                    if (fb.contains('/')) {
                        val mirrorDesc = app.copy(
                            sourceType = ReleaseSourceType.GITHUB_RELEASE,
                            githubOwner = fb.substringBefore('/'),
                            githubRepo = fb.substringAfter('/')
                        )
                        githubClient.fetchReleaseHistory(mirrorDesc, limit, pat)
                    } else emptyList()
                }
            }
            ReleaseSourceType.DIRECT_APK_URL -> {
                (fetchDirectApk(app) as? FetchReleaseOutcome.Updated)?.let { listOf(it.info) } ?: emptyList()
            }
        }
    }

    private fun fetchGitLabLatest(app: LensAppDescriptor, includePrereleases: Boolean): FetchReleaseOutcome {
        val url = GitLabReleaseParser.buildReleasesUrl(app.sourceHost, app.githubOwner, app.githubRepo, perPage = 10)
        val body = getTextHttps(url) ?: return FetchReleaseOutcome.NotFound
        val releases = GitLabReleaseParser.parseReleases(app, body, app.sourceHost)
        val chosen = releases.firstOrNull { includePrereleases || !it.isPrerelease } ?: return FetchReleaseOutcome.NotFound
        val checksums = linkedMapOf<String, String>()
        for (asset in chosen.assets.filter { AssetSelector.isChecksumAsset(it.name) }) {
            runCatching {
                getTextHttps(asset.downloadUrl, maxBytes = 65_536)?.let { txt ->
                    checksums.putAll(ChecksumParser.parse(txt, asset.name))
                }
            }
        }
        return FetchReleaseOutcome.Updated(
            info = chosen.copy(checksums = checksums),
            etag = ""
        )
    }

    private fun fetchDirectApk(app: LensAppDescriptor): FetchReleaseOutcome {
        val url = app.sourceHost.trim()
        if (!url.startsWith("https://", ignoreCase = true)) return FetchReleaseOutcome.NotFound
        val fileName = url.substringAfterLast('/').substringBefore('?').ifBlank { "${app.id}.apk" }
        val info = ReleaseInfo(
            appId = app.id,
            tagName = "direct",
            releaseName = "Direct APK",
            body = "Direct HTTPS APK source: $url",
            htmlUrl = url,
            publishedAtIso = "",
            isPrerelease = false,
            assets = listOf(ReleaseAsset(fileName, url, "", 0L, "application/vnd.android.package-archive")),
            fetchedAtMs = System.currentTimeMillis()
        )
        return FetchReleaseOutcome.Updated(info, "")
    }

    private fun getTextHttps(urlStr: String, maxBytes: Int = 2 * 1024 * 1024): String? {
        var current = URL(urlStr)
        var hops = 0
        while (hops < 5) {
            require(current.protocol.equals("https", ignoreCase = true)) { "Refusing non-HTTPS URL: $current" }
            val conn = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 25_000
                setRequestProperty("Accept", "application/json, text/plain, */*")
                setRequestProperty("User-Agent", "DarrenHub-Android/6.0")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) return null
                current = URL(current, loc)
                hops++
                continue
            }
            return try {
                if (code == 404) return null
                if (code !in 200..299) throw GitHubApiException("Remote source error (HTTP $code)", code)
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        total += n
                        if (total > maxBytes) throw GitHubApiException("Response too large.")
                        out.write(buf, 0, n)
                    }
                    String(out.toByteArray(), StandardCharsets.UTF_8)
                }
            } finally {
                conn.disconnect()
            }
        }
        return null
    }
}

@Singleton
class DriverSourceClientImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val githubClient: GitHubReleaseClient
) : DriverSourceClient {

    private val downloader = ResumableDownloader()
    private val sem = Semaphore(3)

    override suspend fun fetchLatestDrivers(sources: List<DriverSourceDescriptor>): Result<List<DriverReleaseItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                coroutineScope {
                    sources.map { src ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                val fakeDesc = LensAppDescriptor(
                                    id = src.id,
                                    displayName = src.displayName,
                                    packageName = "",
                                    platform = com.lenshub.domain.model.AppPlatform.ANDROID,
                                    githubOwner = src.owner,
                                    githubRepo = src.repo,
                                    backupFormat = com.lenshub.domain.model.BackupFormatKind.NONE,
                                    accentHex = 0xFF1E3A5FL,
                                    subtitle = src.subtitle
                                )
                                val history = runCatching { githubClient.fetchReleaseHistory(fakeDesc, limit = 3, pat = null) }
                                    .getOrDefault(emptyList())
                                history.flatMap { rel ->
                                    DriverAssetSelector.filterDriverAssets(rel.assets).take(3).map { asset ->
                                        DriverReleaseItem(
                                            sourceId = src.id,
                                            sourceName = src.displayName,
                                            tagName = rel.tagName,
                                            assetName = asset.name,
                                            downloadUrl = asset.downloadUrl,
                                            sizeBytes = asset.sizeBytes,
                                            publishedAtIso = rel.publishedAtIso,
                                            recommendedForS25 = src.recommendedForS25,
                                            notes = rel.body.take(240)
                                        )
                                    }
                                }
                            }
                        }
                    }.awaitAll().flatten()
                }
            }
        }

    override suspend fun downloadDriverToUri(item: DriverReleaseItem, treeUri: String): Result<SavedDriverRecord> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = item.assetName.replace(Regex("""[^A-Za-z0-9._\-]"""), "_").take(120)
                val temp = File(context.cacheDir, "drv_$safeName")
                val sha = downloader.download(
                    urlStr = item.downloadUrl,
                    destFile = temp,
                    onProgress = { _, _, _ -> }
                )
                val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
                    ?: throw IllegalStateException("Cannot open Drivers folder.")
                tree.findFile(safeName)?.delete()
                val doc = tree.createFile("application/zip", safeName)
                    ?: throw IllegalStateException("Cannot create $safeName in Drivers folder.")
                val out = context.contentResolver.openOutputStream(doc.uri)
                    ?: throw IllegalStateException("Cannot write $safeName.")
                out.use { dst -> FileInputStream(temp).use { src -> src.copyTo(dst) } }
                val size = temp.length()
                temp.delete()
                SavedDriverRecord(
                    id = "${item.sourceId}_${item.tagName}_$safeName",
                    sourceId = item.sourceId,
                    tagName = item.tagName,
                    fileName = safeName,
                    sha256 = sha,
                    savedUri = doc.uri.toString(),
                    sizeBytes = size,
                    savedAtMs = System.currentTimeMillis()
                )
            }
        }
}
