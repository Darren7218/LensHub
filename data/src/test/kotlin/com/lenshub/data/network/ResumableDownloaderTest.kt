package com.lenshub.data.network

import com.lenshub.domain.logic.BackupClassifier
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ResumableDownloaderTest {

    private lateinit var tempDir: File
    private lateinit var server: HttpServer
    private lateinit var payload: ByteArray
    private lateinit var payloadSha: String
    private var baseUrl: String = ""
    private val lastRangeHeader = AtomicReference<String>("")
    private val ignoreRange = java.util.concurrent.atomic.AtomicBoolean(false)

    @Before
    fun setup() {
        tempDir = Files.createTempDirectory("darrenhub_dl_test").toFile()
        payload = ByteArray(128 * 1024) { (it * 37 + 11).toByte() }
        payloadSha = BackupClassifier.sha256Hex(payload)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/file.apk") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range").orEmpty()
            lastRangeHeader.set(range)
            exchange.responseHeaders.add("ETag", "\"etag-v1\"")
            if (!ignoreRange.get() && range.startsWith("bytes=")) {
                val start = range.removePrefix("bytes=").substringBefore('-').toIntOrNull() ?: 0
                if (start >= payload.size) {
                    exchange.sendResponseHeaders(416, -1)
                    exchange.close()
                    return@createContext
                }
                val slice = payload.copyOfRange(start, payload.size)
                exchange.responseHeaders.add("Content-Range", "bytes $start-${payload.size - 1}/${payload.size}")
                exchange.sendResponseHeaders(206, slice.size.toLong())
                exchange.responseBody.use { it.write(slice) }
            } else {
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}/file.apk"
    }

    @After
    fun tearDown() {
        server.stop(0)
        tempDir.deleteRecursively()
    }

    @Test
    fun resumesUsingHttpRange206AndVerifiesSha256() {
        val dest = File(tempDir, "droiddeck.apk")
        val dl = ResumableDownloader(allowInsecureForTesting = true)
        val reads = AtomicInteger(0)

        var paused = false
        try {
            dl.download(
                urlStr = baseUrl,
                destFile = dest,
                isPaused = { reads.incrementAndGet() >= 3 },
                onProgress = { _, _, _ -> }
            )
        } catch (_: DownloadPausedException) {
            paused = true
        }
        assertTrue(paused)
        val part = File(tempDir, "droiddeck.apk.part")
        assertTrue(part.isFile && part.length() in 1 until payload.size.toLong())

        val sha = dl.download(
            urlStr = baseUrl,
            destFile = dest,
            expectedSha256 = payloadSha,
            onProgress = { _, _, _ -> }
        )
        assertTrue(lastRangeHeader.get().startsWith("bytes="))
        assertEquals(payloadSha, sha)
        assertArrayEquals(payload, dest.readBytes())
        assertFalse(part.exists())
    }

    @Test
    fun restartsCleanlyWhenServerIgnoresRangeWith200() {
        ignoreRange.set(true)
        val dest = File(tempDir, "full.apk")
        val part = File(tempDir, "full.apk.part")
        val meta = File(tempDir, "full.apk.meta")
        part.writeBytes(ByteArray(2048) { 0x42 })
        meta.writeText("$baseUrl\n\"old-etag\"\n${payload.size}")

        val sha = ResumableDownloader(allowInsecureForTesting = true).download(
            urlStr = baseUrl,
            destFile = dest,
            expectedSha256 = payloadSha,
            onProgress = { _, _, _ -> }
        )
        assertEquals(payloadSha, sha)
        assertArrayEquals(payload, dest.readBytes())
    }

    @Test
    fun restartsCleanlyOnHttp416() {
        val dest = File(tempDir, "oversize.apk")
        val part = File(tempDir, "oversize.apk.part")
        val meta = File(tempDir, "oversize.apk.meta")
        part.writeBytes(ByteArray(payload.size + 4096) { 0x01 })
        meta.writeText("$baseUrl\n\"etag-v1\"\n${payload.size}")

        val sha = ResumableDownloader(allowInsecureForTesting = true).download(
            urlStr = baseUrl,
            destFile = dest,
            expectedSha256 = payloadSha,
            onProgress = { _, _, _ -> }
        )
        assertEquals(payloadSha, sha)
        assertArrayEquals(payload, dest.readBytes())
    }

    @Test
    fun cancelDeletesPartAndMetaFiles() {
        val dest = File(tempDir, "cancel.apk")
        var cancelled = false
        try {
            ResumableDownloader(allowInsecureForTesting = true).download(
                urlStr = baseUrl,
                destFile = dest,
                isCancelled = { true },
                onProgress = { _, _, _ -> }
            )
        } catch (_: DownloadCancelledException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertFalse(File(tempDir, "cancel.apk.part").exists())
        assertFalse(File(tempDir, "cancel.apk.meta").exists())
        assertFalse(dest.exists())
    }
}
