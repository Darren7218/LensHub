package com.lenshub.domain.logic

/**
 * Generates safe, copy-ready Wireless ADB install commands for Wear OS APK sideloading
 * (e.g., Galaxy Watch8 Classic).
 */
object AdbCommandBuilder {

    private val hostPortRegex = Regex("""^[A-Za-z0-9.\-:\[\]]+$""")

    fun sanitizeAddress(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.isNotEmpty() && hostPortRegex.matches(trimmed)) trimmed else "<watch-ip>:<port>"
    }

    fun buildInstallCommand(
        watchAddress: String,
        apkFileName: String
    ): String {
        val addr = sanitizeAddress(watchAddress)
        val safeName = apkFileName.replace(Regex("""[^A-Za-z0-9._\-]"""), "_")
        return "adb connect $addr; adb -s $addr install -r \"$safeName\""
    }
}
