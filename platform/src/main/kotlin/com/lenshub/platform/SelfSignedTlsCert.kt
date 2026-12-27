package com.lenshub.platform

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

data class EphemeralTlsMaterial(
    val sslContext: SSLContext,
    val certificate: X509Certificate,
    val sha256Fingerprint: String
)

/**
 * Pure-Kotlin ephemeral self-signed EC P-256 X.509 v3 certificate builder.
 * Zero external dependencies — works identically on JVM tests and Android API 29+.
 */
object SelfSignedTlsCert {

    fun generate(hostIp: String, validityDays: Int = 2): EphemeralTlsMaterial {
        val kp = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        }.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 60_000L)
        val notAfter = Date(now + validityDays * 86_400_000L)
        val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)

        val subject = buildDn(cn = "LensHub LAN $hostIp")
        val sanExt = buildSanExtension(hostIp)

        val tbs = derSeq(
            derContextExplicit(0, derInt(BigInteger.valueOf(2))), // v3
            derInt(serial),
            ecdsaSha256AlgId(),
            subject,
            derSeq(derUtcTime(notBefore), derUtcTime(notAfter)),
            subject,
            kp.public.encoded, // already SubjectPublicKeyInfo DER
            derContextExplicit(3, derSeq(sanExt))
        )

        val sigBytes = Signature.getInstance("SHA256withECDSA").run {
            initSign(kp.private)
            update(tbs)
            sign()
        }

        val certDer = derSeq(tbs, ecdsaSha256AlgId(), derBitString(sigBytes))
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate

        val pass = "ephemeral".toCharArray()
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, pass)
            setKeyEntry("lenshub_lan", kp.private, pass, arrayOf(cert))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(ks, pass)
        }
        val ctx = SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, null, SecureRandom())
        }
        val fp = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            .joinToString(":") { "%02X".format(it) }
        return EphemeralTlsMaterial(ctx, cert, fp)
    }

    private fun ecdsaSha256AlgId(): ByteArray =
        derSeq(derOid(1, 2, 840, 10045, 4, 3, 2)) // ecdsa-with-SHA256

    private fun buildDn(cn: String): ByteArray {
        val cnAttr = derSeq(derOid(2, 5, 4, 3), derUtf8(cn))
        return derSeq(derSet(cnAttr))
    }

    private fun buildSanExtension(hostIp: String): ByteArray {
        val ipBytes = runCatching { InetAddress.getByName(hostIp).address }.getOrNull()
        val sanItems = ByteArrayOutputStream()
        if (ipBytes != null) {
            sanItems.write(derImplicit(7, ipBytes)) // iPAddress [7]
        }
        sanItems.write(derImplicit(2, "lenshub.local".toByteArray(StandardCharsets.US_ASCII))) // dNSName [2]
        val generalNames = derSeq(sanItems.toByteArray())
        return derSeq(
            derOid(2, 5, 29, 17), // subjectAltName
            derOctet(generalNames)
        )
    }

    private fun derUtcTime(date: Date): ByteArray {
        val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return derTlv(0x17, fmt.format(date).toByteArray(StandardCharsets.US_ASCII))
    }

    private fun derInt(value: BigInteger): ByteArray = derTlv(0x02, value.toByteArray())
    private fun derBitString(bytes: ByteArray): ByteArray = derTlv(0x03, byteArrayOf(0) + bytes)
    private fun derOctet(bytes: ByteArray): ByteArray = derTlv(0x04, bytes)
    private fun derUtf8(text: String): ByteArray = derTlv(0x0C, text.toByteArray(StandardCharsets.UTF_8))
    private fun derSeq(vararg parts: ByteArray): ByteArray = derTlv(0x30, concat(*parts))
    private fun derSet(vararg parts: ByteArray): ByteArray = derTlv(0x31, concat(*parts))
    private fun derContextExplicit(tag: Int, content: ByteArray): ByteArray = derTlv(0xA0 or tag, content)
    private fun derImplicit(tag: Int, content: ByteArray): ByteArray = derTlv(0x80 or tag, content)

    private fun derOid(vararg arcs: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(arcs[0] * 40 + arcs[1])
        for (i in 2 until arcs.size) {
            var v = arcs[i]
            val stack = ByteArrayOutputStream()
            stack.write(v and 0x7F)
            v = v ushr 7
            while (v > 0) {
                stack.write((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            val rev = stack.toByteArray()
            for (j in rev.size - 1 downTo 0) out.write(rev[j].toInt())
        }
        return derTlv(0x06, out.toByteArray())
    }

    private fun derTlv(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        when {
            len < 128 -> out.write(len)
            len < 256 -> { out.write(0x81); out.write(len) }
            len < 65536 -> { out.write(0x82); out.write(len ushr 8); out.write(len and 0xFF) }
            else -> {
                out.write(0x83)
                out.write((len ushr 16) and 0xFF)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in parts) out.write(p)
        return out.toByteArray()
    }
}
