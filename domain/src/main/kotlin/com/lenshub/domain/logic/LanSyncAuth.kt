package com.lenshub.domain.logic

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Constant-time authentication & private-LAN checks for LensHub's on-demand Wi-Fi PC Sync server.
 */
object LanSyncAuth {

    private val rng = SecureRandom()

    fun generatePin(): String = (rng.nextInt(900_000) + 100_000).toString()

    fun generateToken(): String {
        val bytes = ByteArray(24)
        rng.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun constantTimeEquals(expected: String, supplied: String?): Boolean {
        if (supplied.isNullOrEmpty() || expected.isEmpty()) return false
        return MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.UTF_8),
            supplied.toByteArray(StandardCharsets.UTF_8)
        )
    }

    fun isAuthorized(
        authHeader: String?,
        pinHeader: String?,
        expectedToken: String,
        expectedPin: String
    ): Boolean {
        val bearer = authHeader
            ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
            ?.substring(7)
            ?.trim()
        if (constantTimeEquals(expectedToken, bearer)) return true
        return constantTimeEquals(expectedPin, pinHeader?.trim())
    }

    fun isPrivateLanIpv4(ip: String?): Boolean {
        if (ip.isNullOrBlank()) return false
        val parts = ip.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        return when {
            octets[0] == 10 -> true
            octets[0] == 172 && octets[1] in 16..31 -> true
            octets[0] == 192 && octets[1] == 168 -> true
            else -> false
        }
    }
}
