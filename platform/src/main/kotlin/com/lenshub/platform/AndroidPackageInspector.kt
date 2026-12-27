package com.lenshub.platform

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.lenshub.domain.model.ApkArchiveInfo
import com.lenshub.domain.model.InstalledAppInfo
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.repository.PackageInspector
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidPackageInspector @Inject constructor(
    @ApplicationContext private val context: Context
) : PackageInspector {

    override fun getDeviceAbis(): List<String> = Build.SUPPORTED_ABIS.toList()

    override fun getOwnSigningCertSha256(): String? {
        val info = queryPackageInfo(context.packageManager, context.packageName) ?: return null
        return extractFirstSignerSha256(info)
    }

    override fun inspectInstalled(descriptor: LensAppDescriptor): InstalledAppInfo {
        val pm = context.packageManager
        for (pkg in descriptor.candidatePackageNames) {
            val info = queryPackageInfo(pm, pkg) ?: continue
            return InstalledAppInfo(
                packageName = pkg,
                isInstalled = true,
                versionName = info.versionName,
                versionCode = info.longVersionCode,
                lastUpdateTimeMs = info.lastUpdateTime,
                signingCertSha256 = extractFirstSignerSha256(info)
            )
        }
        return InstalledAppInfo(packageName = descriptor.packageName, isInstalled = false)
    }

    override fun inspectApkArchive(apkFile: File): ApkArchiveInfo? {
        if (!apkFile.isFile) return null
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
        } ?: return null

        return ApkArchiveInfo(
            packageName = info.packageName,
            versionName = info.versionName,
            versionCode = info.longVersionCode,
            signingCertSha256 = extractFirstSignerSha256(info)
        )
    }

    override fun isPackageInstalled(packageName: String): Boolean {
        return queryPackageInfo(context.packageManager, packageName) != null
    }

    private fun queryPackageInfo(pm: PackageManager, pkg: String): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    pkg,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
            }
        }.getOrNull()
    }

    private fun extractFirstSignerSha256(info: PackageInfo): String? {
        val signingInfo = info.signingInfo ?: return null
        val signatures = if (signingInfo.hasMultipleSigners()) {
            signingInfo.apkContentsSigners
        } else {
            signingInfo.signingCertificateHistory
        }
        val first = signatures?.firstOrNull() ?: return null
        val digest = MessageDigest.getInstance("SHA-256").digest(first.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
