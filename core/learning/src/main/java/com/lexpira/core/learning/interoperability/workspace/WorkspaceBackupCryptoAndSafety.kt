package com.lexpira.core.learning.interoperability.workspace

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiProviderProfile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic, integrity, path-safety, and secret-exclusion primitives for `.tomevo-backup`.
 */
object WorkspaceBackupCryptoAndSafety {

    const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    const val CIPHER_ALGORITHM = "AES/GCM/NoPadding"
    const val DEFAULT_KDF_ITERATIONS = 150_000
    const val MIN_KDF_ITERATIONS = 10_000
    const val MAX_KDF_ITERATIONS = 2_000_000
    const val SALT_BYTES = 16
    const val IV_BYTES = 12
    const val KEY_BITS = 256
    const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    private val ALLOWED_ROOT_FILES = setOf(
        WorkspaceBackupFormat.ENTRY_MANIFEST,
        WorkspaceBackupFormat.ENTRY_ENCRYPTED_PAYLOAD,
        WorkspaceBackupFormat.ENTRY_LIBRARY,
        WorkspaceBackupFormat.ENTRY_INK,
        WorkspaceBackupFormat.ENTRY_RESEARCH,
        WorkspaceBackupFormat.ENTRY_LEARNING,
        WorkspaceBackupFormat.ENTRY_AI_CONFIG,
    )

    private val FORBIDDEN_SECRET_PATTERNS = listOf(
        Regex("""sk-ant-[A-Za-z0-9_-]{8,}"""),
        Regex("""sk-proj-[A-Za-z0-9_-]{8,}"""),
        Regex("""sk-svcacct-[A-Za-z0-9_-]{8,}"""),
        Regex("""sk-or-v1-[A-Za-z0-9_-]{8,}"""),
        Regex("""AIza[0-9A-Za-z_-]{20,}"""),
        Regex("""gsk_[A-Za-z0-9]{16,}"""),
        Regex(""""(apiKey|api_key|bearerToken|accessToken|clientSecret|privateKey|webdavPassword)"\s*:""", RegexOption.IGNORE_CASE),
    )

    data class EncryptedPayloadResult(
        val ciphertext: ByteArray,
        val saltBase64: String,
        val ivBase64: String,
        val kdfIterations: Int,
        val ciphertextSha256: String,
    )

    fun encryptInnerArchive(
        innerZipBytes: ByteArray,
        password: CharArray,
        createdAtMillis: Long,
        formatVersion: Int = WorkspaceBackupFormat.CURRENT_FORMAT_VERSION,
        kdfIterations: Int = DEFAULT_KDF_ITERATIONS,
    ): AppResult<EncryptedPayloadResult> {
        if (password.isEmpty()) {
            return AppResult.Err(AppError.Security("Encryption password must not be empty."))
        }
        val iterations = kdfIterations.coerceIn(MIN_KDF_ITERATIONS, MAX_KDF_ITERATIONS)
        val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val saltB64 = Base64.getEncoder().encodeToString(salt)
        val ivB64 = Base64.getEncoder().encodeToString(iv)

        return try {
            val secretKey = deriveAes256Key(password, salt, iterations)
            val cipher = Cipher.getInstance(CIPHER_ALGORITHM)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(buildAad(formatVersion, createdAtMillis, iterations, saltB64, ivB64))
            val ciphertext = cipher.doFinal(innerZipBytes)
            AppResult.Ok(
                EncryptedPayloadResult(
                    ciphertext = ciphertext,
                    saltBase64 = saltB64,
                    ivBase64 = ivB64,
                    kdfIterations = iterations,
                    ciphertextSha256 = sha256Hex(ciphertext),
                ),
            )
        } catch (e: Exception) {
            AppResult.Err(AppError.Security("Failed to encrypt backup archive", e))
        }
    }

    fun decryptInnerArchive(
        ciphertext: ByteArray,
        manifest: WorkspaceBackupManifest,
        password: CharArray,
    ): AppResult<ByteArray> {
        if (password.isEmpty()) {
            return AppResult.Err(AppError.Authentication("Archive is password-protected; enter the backup password."))
        }
        val saltB64 = manifest.saltBase64?.takeIf { it.isNotBlank() }
            ?: return AppResult.Err(AppError.Security("Encrypted archive manifest is missing KDF salt."))
        val ivB64 = manifest.ivBase64?.takeIf { it.isNotBlank() }
            ?: return AppResult.Err(AppError.Security("Encrypted archive manifest is missing AES-GCM IV."))
        val iterations = manifest.kdfIterations
            ?: return AppResult.Err(AppError.Security("Encrypted archive manifest is missing KDF iterations."))
        if (iterations !in MIN_KDF_ITERATIONS..MAX_KDF_ITERATIONS) {
            return AppResult.Err(AppError.Security("Unsupported KDF iteration count: $iterations"))
        }
        if (manifest.kdfAlgorithm != null && manifest.kdfAlgorithm != KDF_ALGORITHM) {
            return AppResult.Err(AppError.Security("Unsupported KDF algorithm: ${manifest.kdfAlgorithm}"))
        }
        if (manifest.cipherAlgorithm != null && manifest.cipherAlgorithm != CIPHER_ALGORITHM) {
            return AppResult.Err(AppError.Security("Unsupported cipher algorithm: ${manifest.cipherAlgorithm}"))
        }
        val expectedHash = manifest.ciphertextSha256
        if (!expectedHash.isNullOrBlank()) {
            val actualHash = sha256Hex(ciphertext)
            if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                return AppResult.Err(AppError.Security("Encrypted payload SHA-256 mismatch; archive is corrupted or tampered."))
            }
        }
        val salt = runCatching { Base64.getDecoder().decode(saltB64) }.getOrNull()
            ?.takeIf { it.size == SALT_BYTES }
            ?: return AppResult.Err(AppError.Security("Invalid KDF salt in backup manifest."))
        val iv = runCatching { Base64.getDecoder().decode(ivB64) }.getOrNull()
            ?.takeIf { it.size == IV_BYTES }
            ?: return AppResult.Err(AppError.Security("Invalid AES-GCM IV in backup manifest."))

        return try {
            val secretKey = deriveAes256Key(password, salt, iterations)
            val cipher = Cipher.getInstance(CIPHER_ALGORITHM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(buildAad(manifest.formatVersion, manifest.createdAtMillis, iterations, saltB64, ivB64))
            AppResult.Ok(cipher.doFinal(ciphertext))
        } catch (e: AEADBadTagException) {
            AppResult.Err(AppError.Authentication("Incorrect backup password or tampered encrypted archive."))
        } catch (e: Exception) {
            AppResult.Err(AppError.Security("Failed to decrypt backup archive", e))
        }
    }

    private fun deriveAes256Key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
            val keyBytes = factory.generateSecret(spec).encoded
            SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun buildAad(
        formatVersion: Int,
        createdAtMillis: Long,
        iterations: Int,
        saltB64: String,
        ivB64: String,
    ): ByteArray =
        "${WorkspaceBackupFormat.FORMAT_IDENTIFIER}|v=$formatVersion|ts=$createdAtMillis|iter=$iterations|salt=$saltB64|iv=$ivB64"
            .toByteArray(Charsets.UTF_8)

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Validates a ZIP entry name against path-traversal, Windows backslashes, drive letters,
     * absolute paths, URI schemes, and unexpected archive paths.
     */
    fun validateZipEntryPath(rawName: String): AppResult<String> {
        if (rawName.isBlank()) {
            return AppResult.Err(AppError.Security("Archive contains an empty entry path."))
        }
        if (rawName.startsWith("/") ||
            rawName.contains('\\') ||
            rawName.contains("..") ||
            rawName.contains(':') ||
            rawName.any { it.code < 32 }
        ) {
            return AppResult.Err(AppError.Security("Rejected unsafe archive entry path: '$rawName'"))
        }
        val segments = rawName.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
            // Allow directory entries only if explicitly skipped before calling validateZipEntryPath.
            return AppResult.Err(AppError.Security("Rejected malformed archive entry path: '$rawName'"))
        }
        if (rawName in ALLOWED_ROOT_FILES) {
            return AppResult.Ok(rawName)
        }
        if (rawName.startsWith(WorkspaceBackupFormat.DIR_EXCERPTS) && segments.size == 2) {
            val leaf = segments[1]
            if (isSafeLeafFileName(leaf)) return AppResult.Ok(rawName)
        }
        if (rawName.startsWith(WorkspaceBackupFormat.DIR_PDF_REVISIONS) && segments.size == 3) {
            val leaf = segments[2]
            if (isSafeLeafFileName(leaf)) return AppResult.Ok(rawName)
        }
        if (rawName.startsWith(WorkspaceBackupFormat.DIR_PDFS) && segments.size == 2) {
            val leaf = segments[1]
            if (isSafeLeafFileName(leaf)) return AppResult.Ok(rawName)
        }
        return AppResult.Err(AppError.Security("Rejected unexpected archive entry path: '$rawName'"))
    }

    fun isSafeLeafFileName(fileName: String?): Boolean {
        if (fileName.isNullOrBlank()) return false
        if (fileName.length > 180) return false
        if (fileName == "." || fileName == ".." || fileName.contains("..")) return false
        if (fileName.contains('/') || fileName.contains('\\') || fileName.contains(':')) return false
        if (fileName.contains("file://", ignoreCase = true) || fileName.contains("content://", ignoreCase = true)) return false
        return fileName.all { ch -> ch.isLetterOrDigit() || ch == '.' || ch == '_' || ch == '-' }
    }

    /** Resolves [leafName] strictly inside [directory], verifying canonical parent containment. */
    fun resolveContainedFile(directory: File, leafName: String): File? {
        if (!isSafeLeafFileName(leafName)) return null
        return runCatching {
            val base = directory.canonicalFile
            val target = File(base, leafName).canonicalFile
            if (target.parentFile == base) target else null
        }.getOrNull()
    }

    /** Reads at most [maxBytes] from [input], failing immediately if exceeded (anti-zip-bomb). */
    fun readBoundedBytes(input: InputStream, maxBytes: Long, entryLabel: String): AppResult<ByteArray> {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) {
                return AppResult.Err(
                    AppError.Storage("Archive entry '$entryLabel' exceeds safety size cap ($total > $maxBytes bytes)."),
                )
            }
            out.write(buf, 0, n)
        }
        return AppResult.Ok(out.toByteArray())
    }

    /** Strips any `user:pass@` authority from URLs so credentials embedded in URLs never leak. */
    fun sanitizeUrlNoCredentials(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed.substringAfter('@')
        if (uri.userInfo == null) return trimmed
        return runCatching {
            URI(uri.scheme, null, uri.host, uri.port, uri.path, uri.query, uri.fragment).toString()
        }.getOrDefault("")
    }

    fun sanitizeProviderProfile(profile: AiProviderProfile): AiProviderProfile =
        profile.copy(baseUrl = sanitizeUrlNoCredentials(profile.baseUrl))

    /**
     * Hard assertion that serialized AI configuration / metadata JSON contains zero secret tokens
     * or credential-shaped properties.
     */
    fun assertContainsNoSecrets(jsonPayload: String, sectionName: String): AppResult<Unit> {
        for (pattern in FORBIDDEN_SECRET_PATTERNS) {
            if (pattern.containsMatchIn(jsonPayload)) {
                return AppResult.Err(
                    AppError.Security("Blocked secret/credential pattern detected in backup section '$sectionName'."),
                )
            }
        }
        return AppResult.Ok(Unit)
    }
}
