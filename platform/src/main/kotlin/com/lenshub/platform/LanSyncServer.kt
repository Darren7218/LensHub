package com.lenshub.platform

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.lenshub.domain.logic.LanSyncAuth
import com.lenshub.domain.model.LanSyncState
import com.lenshub.domain.model.LensBridgeProtocol
import com.lenshub.domain.repository.AppRegistryRepository
import com.lenshub.domain.repository.AuditLogRepository
import com.lenshub.domain.repository.BackupVaultRepository
import com.lenshub.domain.repository.LanSyncController
import com.lenshub.domain.repository.LensBridgeDispatcher
import com.lenshub.domain.repository.PackageInspector
import com.lenshub.domain.repository.ReleaseRepository
import com.lenshub.domain.repository.SettingsRepository
import com.lenshub.domain.repository.SuiteAlertRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLServerSocket

/**
 * On-demand, zero-cloud local Wi-Fi PC Sync Server v2:
 * - Ephemeral self-signed EC P-256 **TLS 1.3** (fingerprint shown & embedded in QR pairing).
 * - Advertised via Android NSD / mDNS (`_lenshub._tcp.`).
 * - Backed by [LanSyncForegroundService] so transfers survive screen-off/backgrounding.
 * - Zero-CDN embedded Web Control Console at `GET /`.
 * - Requires constant-time Bearer token OR 6-digit PIN (`X-LensHub-Pin`) on all `/api/` endpoints.
 * - Auto-stops after 10 minutes of inactivity.
 */
@Singleton
class LanSyncServer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appRegistry: AppRegistryRepository,
    private val packageInspector: PackageInspector,
    private val vaultRepository: BackupVaultRepository,
    private val releaseRepository: ReleaseRepository,
    private val settingsRepository: SettingsRepository,
    private val suiteAlertRepository: SuiteAlertRepository,
    private val auditLogRepository: AuditLogRepository,
    private val bridgeDispatcher: LensBridgeDispatcher
) : LanSyncController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(LanSyncState())
    override val state: StateFlow<LanSyncState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var idleWatchJob: Job? = null
    private var nsdListener: NsdManager.RegistrationListener? = null
    private val failedPinCount = java.util.concurrent.atomic.AtomicInteger(0)
    private val lockoutUntilMs = java.util.concurrent.atomic.AtomicLong(0L)

    override fun start(): Result<LanSyncState> = runCatching {
        stop()
        val lanIp = findPrivateLanIp()
            ?: throw IllegalStateException("Connect to a private Wi-Fi LAN first.")
        val bindAddress = Inet4Address.getByName(lanIp)
        val tls = SelfSignedTlsCert.generate(lanIp)
        val socket = (tls.sslContext.serverSocketFactory.createServerSocket(0, 8, bindAddress) as SSLServerSocket).apply {
            enabledProtocols = supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
        }
        val pin = LanSyncAuth.generatePin()
        val token = LanSyncAuth.generateToken()
        val now = System.currentTimeMillis()
        serverSocket = socket

        val activeState = LanSyncState(
            running = true,
            hostIp = lanIp,
            port = socket.localPort,
            pin = pin,
            token = token,
            certFingerprintSha256 = tls.sha256Fingerprint,
            useTls = true,
            lastActivityMs = now,
            statusMessage = "TLS listening on $lanIp:${socket.localPort}"
        )
        _state.value = activeState
        LanSyncForegroundService.start(context)
        registerMdns(socket.localPort)

        scope.launch {
            auditLogRepository.record(
                "lan_sync",
                action = "TLS Server started",
                detail = "$lanIp:${socket.localPort} (cert ${tls.sha256Fingerprint.take(14)})"
            )
        }

        acceptJob = scope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }

        idleWatchJob = scope.launch {
            while (isActive) {
                delay(30_000L)
                val idleMs = System.currentTimeMillis() - _state.value.lastActivityMs
                if (idleMs > IDLE_TIMEOUT_MS) {
                    stop()
                    break
                }
            }
        }
        activeState
    }

    override fun stop() {
        idleWatchJob?.cancel()
        idleWatchJob = null
        acceptJob?.cancel()
        acceptJob = null
        unregisterMdns()
        runCatching { serverSocket?.close() }
        serverSocket = null
        if (_state.value.running) {
            _state.value = LanSyncState(statusMessage = "Stopped")
            LanSyncForegroundService.stop(context)
        }
    }

    private fun registerMdns(port: Int) {
        runCatching {
            val nsd = context.getSystemService(NsdManager::class.java) ?: return
            val info = NsdServiceInfo().apply {
                serviceName = "DarrenHub"
                serviceType = "_lenshub._tcp."
                setPort(port)
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            }
            nsdListener = listener
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private fun unregisterMdns() {
        val listener = nsdListener ?: return
        nsdListener = null
        runCatching {
            context.getSystemService(NsdManager::class.java)?.unregisterService(listener)
        }
    }

    private suspend fun handleClient(socket: Socket) {
        runCatching {
            socket.use { sock ->
                sock.soTimeout = 30_000
                val input = BufferedInputStream(sock.getInputStream(), 16 * 1024)
                val output = BufferedOutputStream(sock.getOutputStream(), 16 * 1024)

                val requestLine = readAsciiLine(input) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    writeJson(output, 400, """{"error":"Bad request"}""")
                    return
                }
                val method = parts[0].uppercase(Locale.ROOT)
                val rawTarget = parts[1]
                val path = rawTarget.substringBefore('?')
                val query = rawTarget.substringAfter('?', "")

                val headers = linkedMapOf<String, String>()
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] =
                            line.substring(colon + 1).trim()
                    }
                }

                // Serve the zero-CDN PC Web Control Console shell without exposing data (PIN required for /api/*)
                if (method == "GET" && (path == "/" || path == "/index.html")) {
                    writeHtml(output, LanSyncConsoleHtml.HTML.trimIndent())
                    return
                }

                val current = _state.value
                val nowMs = System.currentTimeMillis()
                if (nowMs < lockoutUntilMs.get()) {
                    writeJson(output, 429, """{"error":"Too many invalid PIN attempts. Wait 60s."}""")
                    return
                }
                val pinHeader = headers["x-darrenhub-pin"] ?: headers["x-lenshub-pin"]
                if (!LanSyncAuth.isAuthorized(
                        authHeader = headers["authorization"],
                        pinHeader = pinHeader,
                        expectedToken = current.token,
                        expectedPin = current.pin
                    )
                ) {
                    if (failedPinCount.incrementAndGet() >= MAX_FAILED_PINS) {
                        lockoutUntilMs.set(nowMs + PIN_LOCKOUT_MS)
                        failedPinCount.set(0)
                        scope.launch {
                            auditLogRepository.record("security", action = "LAN Sync PIN lockout", detail = "5 failed attempts (60s)", success = false)
                        }
                    }
                    writeJson(output, 401, """{"error":"Unauthorized"}""")
                    return
                }
                failedPinCount.set(0)

                _state.value = current.copy(lastActivityMs = nowMs)

                when {
                    method == "GET" && path == "/api/status" -> handleStatus(output)
                    method == "GET" && path == "/api/catalog" -> handleCatalog(output)
                    method == "GET" && path == "/api/alerts" -> handleAlerts(output)
                    method == "GET" && path == "/api/audit" -> handleAudit(output)
                    method == "POST" && path == "/api/backup/trigger" -> handleTriggerBackup(output)
                    method == "GET" && path == "/api/vault/latest.lensbundle" -> handleLatestBundle(output)
                    method == "POST" && path == "/api/apk/push" -> handleApkPush(input, headers, query, output)
                    else -> writeJson(output, 404, """{"error":"Not found"}""")
                }
            }
        }
    }

    private suspend fun handleStatus(output: BufferedOutputStream) {
        val apps = appRegistry.getApps().filter { it.enabled }
        val settings = settingsRepository.currentSettings()
        val appsArr = JSONArray()
        for (a in apps) {
            val inst = packageInspector.inspectInstalled(a)
            appsArr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("name", a.displayName)
                    .put("package", inst.packageName.ifBlank { a.packageName })
                    .put("installed", inst.isInstalled)
                    .put("versionName", inst.versionName ?: "")
                    .put("versionCode", inst.versionCode)
            )
        }
        val body = JSONObject()
            .put("vaultConfigured", !settings.vaultTreeUri.isNullOrBlank())
            .put("offlineOnly", settings.offlineOnlyMode)
            .put("integritySummary", settings.lastIntegritySummary)
            .put("apps", appsArr)
            .toString()
        writeJson(output, 200, body)
    }

    private suspend fun handleCatalog(output: BufferedOutputStream) {
        val json = com.lenshub.domain.logic.CatalogCodec.export(appRegistry.getApps())
        writeJson(output, 200, json)
    }

    private suspend fun handleAlerts(output: BufferedOutputStream) {
        val alerts = suiteAlertRepository.observeActiveAlerts().first()
        val arr = JSONArray()
        for (a in alerts) {
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("appId", a.appId)
                    .put("title", a.title)
                    .put("detail", a.detail)
                    .put("dueAtEpochMs", a.dueAtEpochMs)
                    .put("severity", a.severity.name)
            )
        }
        writeJson(output, 200, arr.toString())
    }

    private suspend fun handleAudit(output: BufferedOutputStream) {
        writeJson(output, 200, auditLogRepository.exportJson())
    }

    private suspend fun handleTriggerBackup(output: BufferedOutputStream) {
        val apps = appRegistry.getApps().filter {
            if (!it.enabled || !it.hasBackupSupport) return@filter false
            val installed = packageInspector.inspectInstalled(it)
            installed.isInstalled &&
                bridgeDispatcher.isBridgeCapable(installed.packageName, LensBridgeProtocol.ACTION_EXPORT_BACKUP)
        }
        var triggered = 0
        for (app in apps) {
            val uri = vaultRepository.createBackupTargetUri(app).getOrNull() ?: continue
            if (bridgeDispatcher.triggerBackupExport(app, uri, "lan_${app.id}_${System.currentTimeMillis()}")) {
                triggered++
            }
        }
        auditLogRepository.record("lan_sync", action = "Remote suite backup triggered", detail = "$triggered app(s)")
        writeJson(output, 200, JSONObject().put("triggered", triggered).toString())
    }

    private suspend fun handleLatestBundle(output: BufferedOutputStream) {
        val latest = vaultRepository.findLatestLensBundle()
        if (latest == null) {
            writeJson(output, 404, """{"error":"No .lensbundle found in LensVault"}""")
            return
        }
        val (uriStr, sizeBytes) = latest
        val stream = context.contentResolver.openInputStream(Uri.parse(uriStr))
        if (stream == null) {
            writeJson(output, 500, """{"error":"Could not open latest bundle"}""")
            return
        }
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/octet-stream\r\n")
            append("Content-Disposition: attachment; filename=\"latest.lensbundle\"\r\n")
            if (sizeBytes > 0L) append("Content-Length: $sizeBytes\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        stream.use { it.copyTo(output) }
        output.flush()
        auditLogRepository.record("lan_sync", action = "Bundle pulled by PC", detail = "$sizeBytes bytes")
    }

    private suspend fun handleApkPush(
        input: BufferedInputStream,
        headers: Map<String, String>,
        query: String,
        output: BufferedOutputStream
    ) {
        val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
        if (contentLength <= 0L || contentLength > MAX_PUSH_APK_BYTES) {
            writeJson(output, 400, """{"error":"Invalid Content-Length (max 350 MB)"}""")
            return
        }
        val params = parseQuery(query)
        val rawFile = params["file"]?.replace(Regex("""[^A-Za-z0-9._\-]"""), "_") ?: "pushed.apk"
        val fileName = if (rawFile.endsWith(".apk", true)) rawFile else "$rawFile.apk"
        val expectedSha = headers["x-sha256"]?.trim()?.lowercase(Locale.ROOT)
        val appIdHint = params["appId"]?.replace(Regex("""[^a-z0-9_]"""), "") ?: "lan_pushed"

        val tempFile = File.createTempFile("lan_apk_", ".apk", context.cacheDir)
        try {
            val md = MessageDigest.getInstance("SHA-256")
            var remaining = contentLength
            val buf = ByteArray(16 * 1024)
            FileOutputStream(tempFile).use { out ->
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val n = input.read(buf, 0, toRead)
                    if (n == -1) break
                    md.update(buf, 0, n)
                    out.write(buf, 0, n)
                    remaining -= n
                }
                out.flush()
            }
            if (remaining > 0L) {
                writeJson(output, 400, """{"error":"Incomplete upload"}""")
                return
            }
            val actualSha = md.digest().joinToString("") { "%02x".format(it) }
            if (!expectedSha.isNullOrBlank() && expectedSha != actualSha) {
                writeJson(output, 422, """{"error":"SHA-256 mismatch"}""")
                return
            }
            val stored = releaseRepository.importLocalApk(appIdHint, tempFile, fileName).getOrThrow()
            val archiveInfo = packageInspector.inspectApkArchive(stored)
            val hubCert = packageInspector.getOwnSigningCertSha256()
            val certNote = when {
                archiveInfo?.signingCertSha256 == null -> "unsigned/unknown cert"
                hubCert != null && archiveInfo.signingCertSha256.equals(hubCert, ignoreCase = true) -> "cert matches DarrenHub"
                else -> "different cert vs DarrenHub"
            }
            auditLogRepository.record(
                category = "lan_sync",
                appId = appIdHint,
                action = "APK pushed via LAN TLS",
                detail = "$fileName (SHA ${actualSha.take(12)}, $certNote)"
            )
            NotificationHelper.postNotification(
                context,
                NotificationHelper.CHANNEL_UPDATES,
                4205,
                "APK received from PC: $fileName",
                "${archiveInfo?.packageName ?: appIdHint} v${archiveInfo?.versionName ?: "?"} ($certNote). Open Updates → cached APKs to install."
            )
            _state.value = _state.value.copy(statusMessage = "Received $fileName (${stored.length()} bytes)")
            writeJson(
                output,
                200,
                JSONObject()
                    .put("ok", true)
                    .put("file", stored.name)
                    .put("sha256", actualSha)
                    .put("certStatus", certNote)
                    .toString()
            )
        } catch (e: Exception) {
            Log.w("LanSyncServer", "APK push failed", e)
            writeJson(output, 500, """{"error":"Upload failed"}""")
        } finally {
            tempFile.delete()
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val out = StringBuilder()
        while (out.length < 8192) {
            val b = input.read()
            if (b == -1) return if (out.isEmpty()) null else out.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) out.append(b.toChar())
        }
        return out.toString()
    }

    private fun writeHtml(output: BufferedOutputStream, html: String) {
        val bytes = html.toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun writeJson(output: BufferedOutputStream, status: Int, jsonBody: String) {
        val bytes = jsonBody.toByteArray(StandardCharsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            422 -> "Unprocessable Entity"
            429 -> "Too Many Requests"
            else -> "Internal Server Error"
        }
        val header = "HTTP/1.1 $status $reason\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null else pair.substring(0, eq) to Uri.decode(pair.substring(eq + 1))
        }.toMap()
    }

    private fun findPrivateLanIp(): String? {
        val ifaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull() ?: return null
        for (iface in ifaces) {
            if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
            for (addr in iface.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    val host = addr.hostAddress
                    if (LanSyncAuth.isPrivateLanIpv4(host)) return host
                }
            }
        }
        return null
    }

    private companion object {
        const val IDLE_TIMEOUT_MS = 10L * 60L * 1000L
        const val MAX_PUSH_APK_BYTES = 350L * 1024L * 1024L
        const val MAX_FAILED_PINS = 5
        const val PIN_LOCKOUT_MS = 60_000L
    }
}
