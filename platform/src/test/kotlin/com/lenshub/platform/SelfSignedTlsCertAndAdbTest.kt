package com.lenshub.platform

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.BufferedInputStream
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class SelfSignedTlsCertAndAdbTest {

    @Test
    fun generatesValidSelfSignedX509CertificateWithSan() {
        val mat = SelfSignedTlsCert.generate("127.0.0.1")
        val cert = mat.certificate
        cert.checkValidity()
        cert.verify(cert.publicKey)
        assertTrue(mat.sha256Fingerprint.matches(Regex("""^([0-9A-F]{2}:){31}[0-9A-F]{2}$""")))
        assertNotNull(cert.subjectAlternativeNames)
        assertTrue(cert.subjectAlternativeNames.any { it[1].toString() == "127.0.0.1" })
    }

    @Test
    fun tlsLoopbackHandshakeAndDataTransferWorks() {
        val mat = SelfSignedTlsCert.generate("127.0.0.1")
        val server = (mat.sslContext.serverSocketFactory.createServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")) as SSLServerSocket)
        server.use { srv ->
            val port = srv.localPort
            var received = ""
            val t = Thread {
                srv.accept().use { sock ->
                    received = sock.getInputStream().bufferedReader().readLine()
                    sock.getOutputStream().write("PONG\n".toByteArray())
                    sock.getOutputStream().flush()
                }
            }
            t.start()

            val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(c: Array<X509Certificate>?, a: String?) = Unit
                override fun checkServerTrusted(c: Array<X509Certificate>?, a: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            })
            val clientCtx = SSLContext.getInstance("TLS").apply { init(null, trustAll, SecureRandom()) }
            clientCtx.socketFactory.createSocket("127.0.0.1", port).use { sock ->
                sock.getOutputStream().write("PING\n".toByteArray())
                sock.getOutputStream().flush()
                val reply = sock.getInputStream().bufferedReader().readLine()
                assertEquals("PONG", reply)
            }
            t.join(3_000)
            assertEquals("PING", received)
        }
    }

    @Test
    fun adbPacketRoundTripsCleanly() {
        val payload = "shell:pm install -r -S 123\u0000".toByteArray()
        val wire = AdbProtocol.encodePacket(AdbProtocol.A_OPEN, 7, 0, payload)
        val parsed = AdbProtocol.readPacket(BufferedInputStream(ByteArrayInputStream(wire)))
        assertNotNull(parsed)
        assertEquals(AdbProtocol.A_OPEN, parsed!!.command)
        assertEquals(7, parsed.arg0)
        assertEquals(0, parsed.arg1)
        assertArrayEquals(payload, parsed.payload)
    }

    @Test
    fun adbReadPacketRejectsCorruptedMagic() {
        val wire = AdbProtocol.encodePacket(AdbProtocol.A_CNXN, 1, 2, ByteArray(0))
        wire[20] = (wire[20].toInt() xor 0xFF).toByte()
        assertNull(AdbProtocol.readPacket(BufferedInputStream(ByteArrayInputStream(wire))))
    }

    @Test
    fun adbReadPacketReturnsNullOnTruncatedStream() {
        assertNull(AdbProtocol.readPacket(BufferedInputStream(ByteArrayInputStream(byteArrayOf(1, 2, 3)))))
    }

    @Test
    fun encodesRsa2048AdbPublicKeyWithLabelAndNullTerminator() {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val encoded = AdbProtocol.encodeAdbPublicKey(kp.public as RSAPublicKey, "lenshub@s25")
        val text = String(encoded)
        assertTrue(text.endsWith(" lenshub@s25\u0000"))
        assertTrue(text.length > 500)
    }
}
