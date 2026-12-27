package com.lenshub.platform.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.lenshub.domain.model.ShizukuAvailability
import com.lenshub.domain.repository.ShizukuInstaller
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.system.exitProcess

/**
 * Shizuku UserService running in shell UID (2000).
 * Streams the caller's APK ParcelFileDescriptor into `pm install-create` / `install-write` / `install-commit`
 * without relying on fragile Android hidden-API Java stubs.
 */
class LensHubShizukuUserService : ILensHubShizukuService.Stub() {
    override fun destroy() {
        exitProcess(0)
    }

    override fun installApkFromFd(
        fd: ParcelFileDescriptor?,
        sizeBytes: Long,
        installerPkg: String?
    ): String {
        if (fd == null || sizeBytes <= 0L) return "ERROR:Invalid APK descriptor"
        return try {
            fd.use { pfd ->
                val installer = installerPkg?.takeIf { it.matches(Regex("""^[A-Za-z0-9._]+$""")) } ?: "com.lenshub.app"
                val cmd = arrayOf(
                    "pm", "install", "-r", "-i", installer, "-S", sizeBytes.toString()
                )
                val proc = ProcessBuilder(*cmd).redirectErrorStream(true).start()
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    proc.outputStream.use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            out.write(buf, 0, n)
                        }
                        out.flush()
                    }
                }
                val output = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText().trim() }
                val exit = proc.waitFor()
                if (exit == 0 && output.contains("Success", ignoreCase = true)) {
                    "OK:Success"
                } else {
                    "ERROR:${output.ifBlank { "pm install exited with code $exit" }}"
                }
            }
        } catch (e: Exception) {
            "ERROR:${e.message ?: e.javaClass.simpleName}"
        }
    }
}

@Singleton
class ShizukuInstallerImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : ShizukuInstaller {

    override fun availability(): ShizukuAvailability {
        val installed = runCatching {
            context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
        }.isSuccess
        if (!installed) return ShizukuAvailability.NOT_INSTALLED
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) return ShizukuAvailability.NOT_RUNNING
        val granted = runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (granted) ShizukuAvailability.READY else ShizukuAvailability.PERMISSION_REQUIRED
    }

    override fun requestPermission() {
        runCatching {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
            ) {
                Shizuku.requestPermission(SHIZUKU_REQ_CODE)
            }
        }
    }

    override suspend fun installApkSilently(apkFile: File): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            check(availability() == ShizukuAvailability.READY) {
                "Shizuku is not ready (check app & permission)."
            }
            require(apkFile.isFile && apkFile.length() > 0L) {
                "APK file missing or empty."
            }
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, LensHubShizukuUserService::class.java.name)
            )
                .daemon(false)
                .processNameSuffix("shizuku_installer")
                .debuggable(false)
                .version(1)

            val serviceDeferred = CompletableDeferred<ILensHubShizukuService>()
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    val iface = ILensHubShizukuService.Stub.asInterface(service)
                    if (iface != null) serviceDeferred.complete(iface)
                    else serviceDeferred.completeExceptionally(IllegalStateException("Null Shizuku binder"))
                }
                override fun onServiceDisconnected(name: ComponentName?) {
                    if (!serviceDeferred.isCompleted) {
                        serviceDeferred.completeExceptionally(IllegalStateException("Shizuku service disconnected"))
                    }
                }
            }
            Shizuku.bindUserService(args, conn)
            try {
                val remote = withTimeoutOrNull(15_000L) { serviceDeferred.await() }
                    ?: throw IllegalStateException("Timed out connecting to Shizuku service.")
                val pfd = ParcelFileDescriptor.open(apkFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val resp = pfd.use { remote.installApkFromFd(it, apkFile.length(), context.packageName) }
                if (resp.startsWith("OK:")) {
                    resp.removePrefix("OK:")
                } else {
                    throw IllegalStateException(resp.removePrefix("ERROR:"))
                }
            } finally {
                runCatching { Shizuku.unbindUserService(args, conn, true) }
            }
        }
    }

    private companion object {
        const val SHIZUKU_REQ_CODE = 7420
    }
}
