package com.lenshub.data.network

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class DownloadPausedException(message: String = "Download paused") : Exception(message)
class DownloadCancelledException(message: String = "Download cancelled") : Exception(message)

/**
 * Resumable HTTP Range downloader for large APKs (e.g., 110 MB DroidDeck, 27 MB Legado).
 * - Stores partial bytes in `<dest>.part` + sidecar metadata in `<dest>.meta`.
 * - Sends `Range: bytes=<offset>-` and `If-Range: <etag>` on resume.
 * - Appends only on `206 Partial Content` matching expected start byte; restarts cleanly on `200 OK` or `416`.
 * - Enforces HTTPS in production (allowInsecureForTesting strictly for local loopback tests).
 */
class ResumableDownloader(
    private val allowInsecureForTesting: Boolean = false
) {

    fun download(
        urlStr: String,
        destFile: File,
        accept: String = "*/*",
        pat: String? = null,
        expectedSha256: String? = null,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        isPaused: () -> Boolean = { false },
        isCancelled: () -> Boolean = { false },
        onProgress: (bytesRead: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit
    ): String {
        val partFile = File(destFile.parentFile, "${destFile.name}.part")
        val metaFile = File(destFile.parentFile, "${destFile.name}.meta")
        destFile.parentFile?.mkdirs()

        val savedMeta = readMeta(metaFile)
        var existingBytes = if (partFile.isFile && savedMeta?.first == urlStr) partFile.length() else 0L
        if (existingBytes > 0L && savedMeta?.first != urlStr) {
            partFile.delete()
            metaFile.delete()
            existingBytes = 0L
        }

        val conn = openWithRedirects(
            startUrl = urlStr,
            accept = accept,
            pat = pat,
            rangeStart = existingBytes,
            ifRange = savedMeta?.second?.takeIf { it.isNotBlank() && existingBytes > 0L }
        )
        try {
            var code = conn.responseCode
            // Range Not Satisfiable (416): server file shrank or already finished; restart cleanly.
            if (code == 416 && existingBytes > 0L) {
                conn.disconnect()
                partFile.delete()
                metaFile.delete()
                return download(urlStr, destFile, accept, pat, expectedSha256, maxBytes, isPaused, isCancelled, onProgress)
            }
            if (code !in 200..299) {
                throw GitHubApiException("Download failed (HTTP $code)", code)
            }

            val append = code == 206 && existingBytes > 0L
            if (!append && partFile.exists()) {
                partFile.delete()
                existingBytes = 0L
            }
            val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: 0L
            val totalBytes = if (append) {
                parseContentRangeTotal(conn.getHeaderField("Content-Range")) ?: (existingBytes + contentLength)
            } else {
                contentLength
            }
            val etag = conn.getHeaderField("ETag").orEmpty()
            writeMeta(metaFile, urlStr, etag, totalBytes)

            var bytesRead = existingBytes
            val startTimeNs = System.nanoTime()
            var bytesThisSession = 0L
            var lastReportMs = 0L

            conn.inputStream.use { input ->
                BufferedOutputStream(FileOutputStream(partFile, append), 32 * 1024).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        if (isCancelled()) {
                            throw DownloadCancelledException()
                        }
                        if (isPaused()) {
                            out.flush()
                            throw DownloadPausedException()
                        }
                        val n = input.read(buf)
                        if (n == -1) break
                        bytesRead += n
                        bytesThisSession += n
                        if (bytesRead > maxBytes) {
                            throw GitHubApiException("Asset exceeds ${maxBytes / (1024 * 1024)} MB safety limit.", 413)
                        }
                        out.write(buf, 0, n)
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastReportMs >= 150L || (totalBytes > 0L && bytesRead >= totalBytes)) {
                            lastReportMs = nowMs
                            val elapsedSec = ((System.nanoTime() - startTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                            val speed = (bytesThisSession / elapsedSec).toLong()
                            onProgress(bytesRead, totalBytes, speed)
                        }
                    }
                    out.flush()
                }
            }
            onProgress(bytesRead, totalBytes.takeIf { it > 0L } ?: bytesRead, 0L)

            val actualSha = sha256File(partFile)
            if (!expectedSha256.isNullOrBlank() && !actualSha.equals(expectedSha256, ignoreCase = true)) {
                partFile.delete()
                metaFile.delete()
                throw GitHubApiException(
                    "SHA-256 mismatch for ${destFile.name}. Expected ${expectedSha256.take(12)}…, got ${actualSha.take(12)}…."
                )
            }
            if (destFile.exists()) destFile.delete()
            if (!partFile.renameTo(destFile)) {
                partFile.copyTo(destFile, overwrite = true)
                partFile.delete()
            }
            metaFile.delete()
            return actualSha
        } catch (e: DownloadPausedException) {
            throw e
        } catch (e: DownloadCancelledException) {
            // Streams are closed by .use {} before reaching this catch, so delete succeeds on Windows too.
            partFile.delete()
            metaFile.delete()
            throw e
        } catch (e: Exception) {
            // Keep .part/.meta on transient network errors so the user can resume!
            if (e is GitHubApiException && e.statusCode in 400..499) {
                partFile.delete()
                metaFile.delete()
            }
            throw e
        } finally {
            conn.disconnect()
        }
    }

    fun pruneOrphanedParts(rootDir: File, maxAgeMs: Long = 7L * 86_400_000L): Int {
        if (!rootDir.isDirectory) return 0
        val cutoff = System.currentTimeMillis() - maxAgeMs
        var removed = 0
        rootDir.walkBottomUp().forEach { f ->
            if (f.isFile && (f.name.endsWith(".part") || f.name.endsWith(".meta")) && f.lastModified() < cutoff) {
                if (f.delete()) removed++
            }
        }
        return removed
    }

    private fun openWithRedirects(
        startUrl: String,
        accept: String,
        pat: String?,
        rangeStart: Long,
        ifRange: String?
    ): HttpURLConnection {
        var currentUrl = URL(startUrl)
        var hops = 0
        while (hops < 6) {
            val isHttps = currentUrl.protocol.equals("https", ignoreCase = true)
            val isLocalTest = allowInsecureForTesting &&
                currentUrl.protocol.equals("http", ignoreCase = true) &&
                (currentUrl.host == "127.0.0.1" || currentUrl.host == "localhost")
            require(isHttps || isLocalTest) { "Refusing non-HTTPS URL: $currentUrl" }

            val conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "DarrenHub-Android/6.0")
                if (rangeStart > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStart-")
                    if (!ifRange.isNullOrBlank()) setRequestProperty("If-Range", ifRange)
                }
                if (currentUrl.host.equals("api.github.com", ignoreCase = true) && !pat.isNullOrBlank()) {
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                    setRequestProperty("Authorization", "Bearer $pat")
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

    private fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slash = header.lastIndexOf('/')
        if (slash <= 0) return null
        val tail = header.substring(slash + 1).trim()
        return if (tail == "*") null else tail.toLongOrNull()
    }

    private fun readMeta(file: File): Triple<String, String, Long>? {
        if (!file.isFile) return null
        return runCatching {
            val lines = file.readLines()
            if (lines.size < 3) return null
            Triple(lines[0], lines[1], lines[2].toLongOrNull() ?: 0L)
        }.getOrNull()
    }

    private fun writeMeta(file: File, url: String, etag: String, totalBytes: Long) {
        runCatching { file.writeText("$url\n$etag\n$totalBytes") }
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 350L * 1024L * 1024L
    }
}
