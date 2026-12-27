package com.lenshub.platform

import android.content.Context
import com.lenshub.domain.model.WatchInstallProgress
import com.lenshub.domain.repository.WatchAdbClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-Kotlin ADB TCP wire-protocol framing & client (for Wear OS / Galaxy Watch8 Classic
 * over Wireless Debugging TCP `5555` fallback / pre-authorized adb bridge).
 *
 * Note: Android 11+ Wireless Debugging *TLS pairing* uses SPAKE2 + mTLS pairing codes;
 * after enabling TCP mode (`adb tcpip 5555`) or pairing via `tools/lensdeck.ps1 adb-watch`,
 * LensHub pushes APKs & reads back installed versions directly from the Galaxy S25 with no PC.
 */
object AdbProtocol {
    const val A_CNXN = 0x4E584E43
    const val A_AUTH = 0x48545541
    const val A_OPEN = 0x4E45504F
    const val A_OKAY = 0x59414B4F
    const val A_CLSE = 0x45534C43
    const val A_WRTE = 0x45545257

    const val AUTH_TOKEN = 1
    const val AUTH_SIGNATURE = 2
    const val AUTH_RSAPUBLICKEY = 3

    const val VERSION = 0x01000001
    const val MAX_DATA = 4096

    data class Packet(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray)

    fun encodePacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val checksum = payload.sumOf { it.toInt() and 0xFF }
        val buf = ByteBuffer.allocate(24 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(command)
        buf.putInt(arg0)
        buf.putInt(arg1)
        buf.putInt(payload.size)
        buf.putInt(checksum)
        buf.putInt(command xor -1)
        if (payload.isNotEmpty()) buf.put(payload)
        return buf.array()
    }

    fun readPacket(input: BufferedInputStream): Packet? {
        val header = ByteArray(24)
        var off = 0
        while (off < 24) {
            val n = input.read(header, off, 24 - off)
            if (n == -1) return null
            off += n
        }
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = buf.int
        val arg0 = buf.int
        val arg1 = buf.int
        val dataLen = buf.int
        buf.int // checksum
        val magic = buf.int
        if (magic != (cmd xor -1) || dataLen < 0 || dataLen > 1024 * 1024) return null
        val payload = ByteArray(dataLen)
        var read = 0
        while (read < dataLen) {
            val n = input.read(payload, read, dataLen - read)
            if (n == -1) return null
            read += n
        }
        return Packet(cmd, arg0, arg1, payload)
    }

    /** Formats an RSA public key into Android's `adbd` RSAPublicKey binary struct (Base64 + label). */
    fun encodeAdbPublicKey(pub: RSAPublicKey, label: String = "lenshub@s25"): ByteArray {
        val out = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(64) // RSANUMWORDS for 2048-bit key
        val r32 = java.math.BigInteger.ONE.shiftLeft(32)
        val n = pub.modulus
        val n0inv = r32.subtract(n.modInverse(r32)).toInt()
        out.putInt(n0inv)
        val nBytes = leFixed(n.toByteArray(), 256)
        out.put(nBytes)
        val rr = java.math.BigInteger.ONE.shiftLeft(2048 * 2).mod(n)
        out.put(leFixed(rr.toByteArray(), 256))
        out.putInt(pub.publicExponent.toInt())
        val b64 = java.util.Base64.getEncoder().encodeToString(out.array())
        return "$b64 $label\u0000".toByteArray(StandardCharsets.US_ASCII)
    }

    private fun leFixed(bigEndianTwosComp: ByteArray, size: Int): ByteArray {
        val unsigned = if (bigEndianTwosComp.size > 1 && bigEndianTwosComp[0].toInt() == 0) {
            bigEndianTwosComp.copyOfRange(1, bigEndianTwosComp.size)
        } else bigEndianTwosComp
        val out = ByteArray(size)
        for (i in unsigned.indices) {
            if (i >= size) break
            out[i] = unsigned[unsigned.size - 1 - i]
        }
        return out
    }
}

@Singleton
class WatchAdbClientImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : WatchAdbClient {

    private val _progress = MutableStateFlow(WatchInstallProgress())
    override val progress: StateFlow<WatchInstallProgress> = _progress.asStateFlow()

    private val keyDir = File(context.noBackupFilesDir, "adb_keys").apply { mkdirs() }

    override suspend fun pushAndInstall(hostPort: String, apkFile: File, packageName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(apkFile.isFile && apkFile.length() > 0L) { "APK file missing." }
                val (host, port) = parseHostPort(hostPort)
                _progress.value = WatchInstallProgress(active = true, stage = "Connecting to $host:$port…", totalBytes = apkFile.length())

                openAdbSession(host, port).use { session ->
                    val size = apkFile.length()
                    _progress.value = _progress.value.copy(stage = "Streaming ${apkFile.name} to Watch…")
                    val localId = 1
                    val remoteId = session.openStream(localId, "shell:pm install -r -S $size")
                    val buf = ByteArray(AdbProtocol.MAX_DATA)
                    var sent = 0L
                    FileInputStream(apkFile).use { fis ->
                        while (true) {
                            val n = fis.read(buf)
                            if (n == -1) break
                            session.writeStream(localId, remoteId, buf.copyOf(n))
                            sent += n
                            _progress.value = _progress.value.copy(bytesSent = sent)
                        }
                    }
                    val output = session.readStreamUntilClose(localId, remoteId)
                    if (!output.contains("Success", ignoreCase = true)) {
                        throw IllegalStateException(output.ifBlank { "Watch install returned no confirmation." })
                    }
                    val ver = queryInstalledVersionInternal(session, 2, packageName)
                    val msg = "Installed on Watch${if (ver != null) " (v$ver)" else ""}."
                    _progress.value = WatchInstallProgress(active = false, stage = msg, bytesSent = size, totalBytes = size, installedVersion = ver)
                    msg
                }
            }.onFailure { err ->
                _progress.value = WatchInstallProgress(active = false, error = err.message ?: "Watch ADB push failed.")
            }
        }

    override suspend fun queryInstalledVersion(hostPort: String, packageName: String): Result<String?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (host, port) = parseHostPort(hostPort)
                openAdbSession(host, port).use { session ->
                    queryInstalledVersionInternal(session, 1, packageName)
                }
            }
        }

    private fun queryInstalledVersionInternal(session: AdbSession, localId: Int, pkg: String): String? {
        if (!pkg.matches(Regex("""^[A-Za-z0-9._]+$"""))) return null
        val remoteId = session.openStream(localId, "shell:dumpsys package $pkg | grep versionName")
        val text = session.readStreamUntilClose(localId, remoteId)
        val match = Regex("""versionName=([^\s]+)""").find(text)
        return match?.groupValues?.getOrNull(1)
    }

    private fun parseHostPort(raw: String): Pair<String, Int> {
        val trimmed = raw.trim()
        val colon = trimmed.lastIndexOf(':')
        require(colon > 0) { "Enter Watch IP:port (e.g. 192.168.1.50:5555)." }
        val host = trimmed.substring(0, colon).trim()
        val port = trimmed.substring(colon + 1).trim().toIntOrNull()
            ?: throw IllegalArgumentException("Invalid port number.")
        require(port in 1..65535) { "Port out of range." }
        return host to port
    }

    private fun openAdbSession(host: String, port: Int): AdbSession {
        val socket = Socket()
        socket.soTimeout = 30_000
        socket.connect(InetSocketAddress(host, port), 8_000)
        val session = AdbSession(socket)
        val kp = loadOrCreateKeyPair()
        session.send(
            AdbProtocol.A_CNXN,
            AdbProtocol.VERSION,
            AdbProtocol.MAX_DATA,
            "host::\u0000".toByteArray(StandardCharsets.US_ASCII)
        )
        var sentPubKey = false
        while (true) {
            val pkt = session.receive() ?: throw IllegalStateException("Watch closed ADB connection.")
            when (pkt.command) {
                AdbProtocol.A_CNXN -> return session
                AdbProtocol.A_AUTH -> {
                    if (pkt.arg0 == AdbProtocol.AUTH_TOKEN) {
                        if (!sentPubKey) {
                            val sig = Signature.getInstance("SHA1withRSA").run {
                                initSign(kp.private)
                                update(pkt.payload)
                                sign()
                            }
                            session.send(AdbProtocol.A_AUTH, AdbProtocol.AUTH_SIGNATURE, 0, sig)
                            sentPubKey = true
                        } else {
                            val pub = AdbProtocol.encodeAdbPublicKey(kp.public as RSAPublicKey)
                            session.send(AdbProtocol.A_AUTH, AdbProtocol.AUTH_RSAPUBLICKEY, 0, pub)
                        }
                    }
                }
                else -> throw IllegalStateException("Unexpected ADB reply: 0x${pkt.command.toString(16)}")
            }
        }
    }

    private fun loadOrCreateKeyPair(): KeyPair {
        val privFile = File(keyDir, "adb_rsa.priv")
        val pubFile = File(keyDir, "adb_rsa.pub")
        if (privFile.isFile && pubFile.isFile) {
            val kf = KeyFactory.getInstance("RSA")
            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
            val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
            return KeyPair(pub, priv)
        }
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        privFile.writeBytes(kp.private.encoded)
        pubFile.writeBytes(kp.public.encoded)
        return kp
    }

    private class AdbSession(private val socket: Socket) : java.io.Closeable {
        private val input = BufferedInputStream(socket.getInputStream(), 8192)
        private val output = BufferedOutputStream(socket.getOutputStream(), 8192)

        fun send(cmd: Int, arg0: Int, arg1: Int, payload: ByteArray = ByteArray(0)) {
            output.write(AdbProtocol.encodePacket(cmd, arg0, arg1, payload))
            output.flush()
        }

        fun receive(): AdbProtocol.Packet? = AdbProtocol.readPacket(input)

        fun openStream(localId: Int, service: String): Int {
            send(AdbProtocol.A_OPEN, localId, 0, "$service\u0000".toByteArray(StandardCharsets.US_ASCII))
            while (true) {
                val pkt = receive() ?: throw IllegalStateException("ADB stream open failed.")
                if (pkt.command == AdbProtocol.A_OKAY && pkt.arg1 == localId) return pkt.arg0
                if (pkt.command == AdbProtocol.A_CLSE) throw IllegalStateException("Watch rejected command: $service")
            }
        }

        fun writeStream(localId: Int, remoteId: Int, data: ByteArray) {
            send(AdbProtocol.A_WRTE, localId, remoteId, data)
            while (true) {
                val pkt = receive() ?: throw IllegalStateException("ADB write interrupted.")
                if (pkt.command == AdbProtocol.A_OKAY && pkt.arg1 == localId) return
                if (pkt.command == AdbProtocol.A_CLSE) return
            }
        }

        fun readStreamUntilClose(localId: Int, remoteId: Int): String {
            val sb = StringBuilder()
            while (true) {
                val pkt = receive() ?: break
                when (pkt.command) {
                    AdbProtocol.A_WRTE -> {
                        sb.append(String(pkt.payload, StandardCharsets.UTF_8))
                        send(AdbProtocol.A_OKAY, localId, remoteId)
                    }
                    AdbProtocol.A_CLSE -> {
                        send(AdbProtocol.A_CLSE, localId, remoteId)
                        break
                    }
                }
            }
            return sb.toString().trim()
        }

        override fun close() {
            runCatching { socket.close() }
        }
    }
}
