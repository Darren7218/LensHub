package com.lenshub.data.crypto

import com.lenshub.domain.model.LensBundleEntry
import com.lenshub.domain.model.LensBundleManifest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.DigestInputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class BundleSourceFile(
    val entry: LensBundleEntry,
    val bytes: ByteArray
)

data class BundleStreamSource(
    val entry: LensBundleEntry,
    val openStream: () -> InputStream?
)

data class OpenedLensBundle(
    val manifest: LensBundleManifest,
    val files: Map<String, ByteArray>
)

/**
 * Encrypts and decrypts portable `.lensbundle` archives using:
 *   Header (32 bytes, authenticated as GCM AAD): "LHB1" (4) + salt (16) + iv (12)
 *   Key derivation: PBKDF2WithHmacSHA256, 120,000 iterations, 256-bit AES key
 *   Cipher: AES/GCM/NoPadding with 128-bit auth tag
 *
 * Includes both streaming APIs ([packStream] / [unpackStream]) for zero-OOM mobile vaults
 * and in-memory helpers ([pack] / [unpack]) for unit tests.
 */
object LensBundleCodec {

    private val MAGIC = "LHB1".toByteArray(StandardCharsets.UTF_8)
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val MIN_PASSWORD_LEN = 8
    private const val MAX_ENTRY_BYTES = 200L * 1024L * 1024L
    private const val MAX_TOTAL_BYTES = 1024L * 1024L * 1024L
    private const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
    private const val BUFFER_BYTES = 32 * 1024
    private const val MANIFEST_PATH = "vault-manifest.json"

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun pack(
        manifest: LensBundleManifest,
        sources: List<BundleSourceFile>,
        password: CharArray,
        output: OutputStream
    ) {
        packStream(
            manifest = manifest,
            sources = sources.map { BundleStreamSource(it.entry) { it.bytes.inputStream() } },
            password = password,
            output = output
        )
    }

    fun packStream(
        manifest: LensBundleManifest,
        sources: List<BundleStreamSource>,
        password: CharArray,
        output: OutputStream
    ) {
        require(password.size >= MIN_PASSWORD_LEN) {
            "Bundle password must be at least $MIN_PASSWORD_LEN characters."
        }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val header = ByteArray(MAGIC.size + SALT_BYTES + IV_BYTES)
        System.arraycopy(MAGIC, 0, header, 0, MAGIC.size)
        System.arraycopy(salt, 0, header, MAGIC.size, SALT_BYTES)
        System.arraycopy(iv, 0, header, MAGIC.size + SALT_BYTES, IV_BYTES)

        val keyBytes = deriveKey(password, salt)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
                updateAAD(header)
            }
            val bufferedOut = BufferedOutputStream(output, BUFFER_BYTES)
            bufferedOut.write(header)
            CipherOutputStream(bufferedOut, cipher).use { cos ->
                ZipOutputStream(cos).use { zos ->
                    val manifestBytes = json.encodeToString(manifest).toByteArray(StandardCharsets.UTF_8)
                    zos.putNextEntry(ZipEntry(MANIFEST_PATH))
                    zos.write(manifestBytes)
                    zos.closeEntry()

                    var totalWritten = manifestBytes.size.toLong()
                    val seen = mutableSetOf(MANIFEST_PATH)
                    val buf = ByteArray(BUFFER_BYTES)

                    for (src in sources) {
                        val path = sanitizeArchivePath(src.entry.archiveEntryPath)
                        require(seen.add(path)) { "Duplicate entry in bundle: $path" }
                        val rawStream = src.openStream()
                            ?: throw IllegalStateException("Cannot open stream for ${src.entry.originalFileName}.")
                        val md = MessageDigest.getInstance("SHA-256")
                        var entryBytes = 0L

                        zos.putNextEntry(ZipEntry(path))
                        DigestInputStream(BufferedInputStream(rawStream, BUFFER_BYTES), md).use { dis ->
                            while (true) {
                                val n = dis.read(buf)
                                if (n == -1) break
                                entryBytes += n
                                totalWritten += n
                                require(entryBytes <= MAX_ENTRY_BYTES) {
                                    "Backup ${src.entry.originalFileName} exceeds 200 MB entry limit."
                                }
                                require(totalWritten <= MAX_TOTAL_BYTES) {
                                    "Bundle exceeds 1 GB total limit."
                                }
                                zos.write(buf, 0, n)
                            }
                        }
                        zos.closeEntry()

                        val actualHash = md.digest().joinToString("") { "%02x".format(it) }
                        require(actualHash == src.entry.sha256) {
                            "Checksum changed while packaging ${src.entry.originalFileName}."
                        }
                    }
                    zos.finish()
                }
            }
            bufferedOut.flush()
        } finally {
            keyBytes.fill(0)
        }
    }

    fun unpack(input: InputStream, password: CharArray): OpenedLensBundle {
        val files = linkedMapOf<String, ByteArray>()
        val manifest = unpackStream(
            input = input,
            password = password,
            openEntryOutput = { _ -> ByteArrayOutputStream() },
            onEntryComplete = { path, stream ->
                files[path] = (stream as ByteArrayOutputStream).toByteArray()
            }
        )
        return OpenedLensBundle(manifest, files)
    }

    /**
     * Streams decrypted archive entries straight to caller-supplied OutputStreams
     * (e.g., SAF DocumentFiles), verifying AES-GCM auth tag and per-entry SHA-256 digests.
     */
    fun unpackStream(
        input: InputStream,
        password: CharArray,
        openEntryOutput: (entryPath: String) -> OutputStream,
        onEntryComplete: (entryPath: String, output: OutputStream) -> Unit = { _, _ -> },
        onEntryAbort: (entryPath: String) -> Unit = {}
    ): LensBundleManifest {
        val bufferedIn = BufferedInputStream(input, BUFFER_BYTES)
        val header = ByteArray(MAGIC.size + SALT_BYTES + IV_BYTES)
        readFully(bufferedIn, header)
        for (i in MAGIC.indices) {
            if (header[i] != MAGIC[i]) {
                throw IllegalArgumentException("Not a valid LensHub (.lensbundle) archive.")
            }
        }
        val salt = header.copyOfRange(MAGIC.size, MAGIC.size + SALT_BYTES)
        val iv = header.copyOfRange(MAGIC.size + SALT_BYTES, header.size)

        val keyBytes = deriveKey(password, salt)
        var manifest: LensBundleManifest? = null
        val hashes = linkedMapOf<String, String>()
        var totalExpanded = 0L
        val seen = mutableSetOf<String>()
        val buf = ByteArray(BUFFER_BYTES)

        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
                updateAAD(header)
            }
            CipherInputStream(bufferedIn, cipher).use { cis ->
                ZipInputStream(cis).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = sanitizeArchivePath(entry.name)
                        require(seen.add(name) && seen.size <= 250) {
                            "Invalid or duplicate bundle entry: $name"
                        }
                        if (!entry.isDirectory) {
                            if (name == MANIFEST_PATH) {
                                val bytes = readBounded(zis, MAX_MANIFEST_BYTES)
                                totalExpanded += bytes.size
                                manifest = json.decodeFromString<LensBundleManifest>(
                                    String(bytes, StandardCharsets.UTF_8)
                                )
                            } else {
                                val out = openEntryOutput(name)
                                val md = MessageDigest.getInstance("SHA-256")
                                var entryBytes = 0L
                                try {
                                    out.use { stream ->
                                        while (true) {
                                            val n = zis.read(buf)
                                            if (n == -1) break
                                            entryBytes += n
                                            totalExpanded += n
                                            require(entryBytes <= MAX_ENTRY_BYTES && totalExpanded <= MAX_TOTAL_BYTES) {
                                                "Bundle entry exceeds maximum allowed size."
                                            }
                                            md.update(buf, 0, n)
                                            stream.write(buf, 0, n)
                                        }
                                        stream.flush()
                                    }
                                    hashes[name] = md.digest().joinToString("") { "%02x".format(it) }
                                    onEntryComplete(name, out)
                                } catch (e: Exception) {
                                    onEntryAbort(name)
                                    throw e
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                // Drain remaining bytes to guarantee GCM tag verification completes.
                val tail = ByteArray(256)
                while (cis.read(tail) != -1) {
                    // draining
                }
            }
        } catch (e: IllegalArgumentException) {
            hashes.keys.forEach { onEntryAbort(it) }
            throw e
        } catch (e: Exception) {
            hashes.keys.forEach { onEntryAbort(it) }
            throw IllegalArgumentException("Wrong password or corrupted .lensbundle archive.", e)
        } finally {
            keyBytes.fill(0)
        }

        val parsedManifest = manifest
            ?: throw IllegalArgumentException("Bundle is missing vault-manifest.json.")
        require(parsedManifest.formatId == "lenshub-bundle") {
            "Unsupported bundle format: ${parsedManifest.formatId}"
        }
        for (entry in parsedManifest.entries) {
            val actualHash = hashes[entry.archiveEntryPath]
                ?: throw IllegalArgumentException("Missing backup in bundle: ${entry.originalFileName}")
            if (actualHash != entry.sha256) {
                hashes.keys.forEach { onEntryAbort(it) }
                throw IllegalArgumentException("Integrity check failed for ${entry.originalFileName}")
            }
        }
        return parsedManifest
    }

    /**
     * Non-destructive cryptographic integrity drill: decrypts, verifies GCM auth tag, manifest,
     * and every entry's SHA-256 digest without extracting any files to disk.
     */
    fun verifyStream(input: InputStream, password: CharArray): LensBundleManifest {
        return unpackStream(
            input = input,
            password = password,
            openEntryOutput = { NullOutputStream }
        )
    }

    private object NullOutputStream : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    fun isLensBundleHeader(headerBytes: ByteArray): Boolean {
        if (headerBytes.size < MAGIC.size) return false
        for (i in MAGIC.indices) {
            if (headerBytes[i] != MAGIC[i]) return false
        }
        return true
    }

    fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("""[^A-Za-z0-9._\-]"""), "_").take(120).ifBlank { "backup.bin" }
    }

    private fun sanitizeArchivePath(raw: String): String {
        require(
            raw.isNotBlank() &&
                !raw.startsWith("/") &&
                !raw.startsWith("\\") &&
                !raw.contains(':') &&
                raw.split('/', '\\').none { it == ".." || it == "." }
        ) {
            "Unsafe archive path: $raw"
        }
        return raw.replace('\\', '/')
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, PBKDF2_ITERATIONS, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read == -1) throw EOFException("Unexpected end of .lensbundle header.")
            offset += read
        }
    }

    private fun readBounded(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n == -1) break
            total += n
            require(total <= limit) { "Bundle manifest exceeds maximum allowed size." }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
