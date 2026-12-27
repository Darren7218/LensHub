package com.lenshub.domain.logic

import java.security.SecureRandom
import java.util.Locale

/**
 * Generates, normalizes, and validates human-readable Crockford Base32 Recovery Keys
 * for LensHub's unattended `.lensbundle` auto-backup archives.
 *
 * Format: `LENS-XXXXX-XXXXX-XXXXX-XXXXX-XXXXX` (25 data chars = 125 bits entropy)
 */
object RecoveryKey {

    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val PREFIX = "LENS"
    private const val GROUPS = 5
    private const val GROUP_LEN = 5
    private const val RAW_LEN = GROUPS * GROUP_LEN

    fun generate(random: SecureRandom = SecureRandom()): String {
        val chars = CharArray(RAW_LEN)
        for (i in 0 until RAW_LEN) {
            chars[i] = ALPHABET[random.nextInt(ALPHABET.length)]
        }
        return formatRaw(String(chars))
    }

    /**
     * Normalizes user-typed input (handles lowercase, spaces, omitted dashes, and Crockford
     * ambiguous substitutions O→0, I/L→1) and returns canonical `LENS-XXXXX-...` or null if invalid.
     */
    fun normalize(input: String): String? {
        val cleaned = input.trim().uppercase(Locale.ROOT)
            .replace("-", "")
            .replace(" ", "")
        val withoutPrefix = if (cleaned.startsWith(PREFIX) && cleaned.length == PREFIX.length + RAW_LEN) {
            cleaned.substring(PREFIX.length)
        } else {
            cleaned
        }
        if (withoutPrefix.length != RAW_LEN) return null
        val mapped = StringBuilder(RAW_LEN)
        for (ch in withoutPrefix) {
            val norm = when (ch) {
                'O' -> '0'
                'I', 'L' -> '1'
                else -> ch
            }
            if (ALPHABET.indexOf(norm) < 0) return null
            mapped.append(norm)
        }
        return formatRaw(mapped.toString())
    }

    fun isValid(input: String): Boolean = normalize(input) != null

    fun formatKitText(key: String, deviceName: String, createdIso: String): String = buildString {
        appendLine("========================================")
        appendLine("   LensHub Emergency Recovery Kit")
        appendLine("========================================")
        appendLine("Device  : $deviceName")
        appendLine("Created : $createdIso")
        appendLine()
        appendLine("Auto-Bundle Recovery Key:")
        appendLine("  $key")
        appendLine()
        appendLine("How to restore on a new phone or PC:")
        appendLine("1. Copy LensVault/auto-bundles/*.lensbundle")
        appendLine("2. Open LensHub -> Vault -> Open Bundle")
        appendLine("   OR run on Windows (PowerShell 7+):")
        appendLine("   pwsh .\\tools\\lensdeck.ps1 unpack <file.lensbundle>")
        appendLine("3. Enter the exact Recovery Key above as passphrase.")
        appendLine()
        appendLine("Keep this file offline / in your password manager.")
    }

    private fun formatRaw(raw: String): String {
        val parts = (0 until GROUPS).map { g ->
            raw.substring(g * GROUP_LEN, (g + 1) * GROUP_LEN)
        }
        return "$PREFIX-${parts.joinToString("-")}"
    }
}
