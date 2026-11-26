package com.lexpira.core.learning.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiProviderPresets
import com.lexpira.core.learning.interoperability.workspace.WorkspaceBackupCryptoAndSafety
import com.lexpira.core.security.CredentialStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringReader
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/**
 * Transport abstraction for BYOS per-device append-only JSONL delta files (`device-<id>.jsonl`).
 *
 * Each device writes ONLY to its own `device-<localId>.jsonl` and reads ONLY other devices'
 * `device-<remoteId>.jsonl` files — eliminating multi-writer file conflicts on Syncthing,
 * Nextcloud, Google Drive, local folders, and WebDAV servers.
 */
interface SyncTransport {
    val backendType: SyncBackendType
    val endpointDescription: String

    suspend fun verifyConnection(): AppResult<Unit>
    suspend fun listDeviceFiles(): AppResult<List<RemoteDeltaFile>>
    suspend fun readDeviceFile(fileName: String): AppResult<String>
    suspend fun appendToLocalDeviceFile(fileName: String, newJsonlLines: String): AppResult<Unit>

    companion object {
        private val DELTA_FILE_REGEX = Regex("""^device-([A-Za-z0-9_-]{1,64})\.jsonl$""")
        const val MAX_DELTA_FILE_BYTES: Long = 64L * 1024L * 1024L

        fun deltaFileNameFor(deviceId: String): String {
            val clean = deviceId.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").take(48).ifEmpty { "local" }
            return "device-$clean.jsonl"
        }

        fun extractDeviceIdOrNull(fileName: String): String? =
            DELTA_FILE_REGEX.matchEntire(fileName.trim())?.groupValues?.getOrNull(1)
    }
}

/**
 * Direct filesystem directory transport (used in multi-device JVM/Robolectric tests and
 * app-accessible local folders). Enforces canonical path containment.
 */
class DirectorySyncTransport(
    private val rootDir: File,
) : SyncTransport {

    override val backendType: SyncBackendType = SyncBackendType.LOCAL_DIRECTORY
    override val endpointDescription: String get() = rootDir.name

    override suspend fun verifyConnection(): AppResult<Unit> = withContext(Dispatchers.IO) {
        if (!rootDir.exists() && !rootDir.mkdirs()) {
            return@withContext AppResult.Err(AppError.Storage("Sync directory cannot be created."))
        }
        if (!rootDir.isDirectory || !rootDir.canWrite()) {
            return@withContext AppResult.Err(AppError.PermissionRevoked("Sync directory is not writable."))
        }
        AppResult.Ok(Unit)
    }

    override suspend fun listDeviceFiles(): AppResult<List<RemoteDeltaFile>> = withContext(Dispatchers.IO) {
        if (!rootDir.exists()) return@withContext AppResult.Ok(emptyList())
        val files = rootDir.listFiles().orEmpty()
            .filter { it.isFile }
            .mapNotNull { file ->
                val remoteId = SyncTransport.extractDeviceIdOrNull(file.name) ?: return@mapNotNull null
                RemoteDeltaFile(fileName = file.name, remoteDeviceId = remoteId, sizeBytes = file.length())
            }
            .sortedBy { it.fileName }
        AppResult.Ok(files)
    }

    override suspend fun readDeviceFile(fileName: String): AppResult<String> = withContext(Dispatchers.IO) {
        if (SyncTransport.extractDeviceIdOrNull(fileName) == null) {
            return@withContext AppResult.Err(AppError.Security("Rejected invalid sync delta filename: '$fileName'"))
        }
        val safeFile = WorkspaceBackupCryptoAndSafety.resolveContainedFile(rootDir, fileName)
            ?: return@withContext AppResult.Err(AppError.Security("Path traversal rejected for '$fileName'"))
        if (!safeFile.exists()) return@withContext AppResult.Ok("")
        safeFile.inputStream().use { input ->
            when (val bytesRes = WorkspaceBackupCryptoAndSafety.readBoundedBytes(input, SyncTransport.MAX_DELTA_FILE_BYTES, fileName)) {
                is AppResult.Ok -> AppResult.Ok(String(bytesRes.value, Charsets.UTF_8))
                is AppResult.Err -> bytesRes
            }
        }
    }

    override suspend fun appendToLocalDeviceFile(
        fileName: String,
        newJsonlLines: String,
    ): AppResult<Unit> = withContext(Dispatchers.IO) {
        if (newJsonlLines.isBlank()) return@withContext AppResult.Ok(Unit)
        if (SyncTransport.extractDeviceIdOrNull(fileName) == null) {
            return@withContext AppResult.Err(AppError.Security("Rejected invalid sync delta filename: '$fileName'"))
        }
        if (!rootDir.exists()) rootDir.mkdirs()
        val safeFile = WorkspaceBackupCryptoAndSafety.resolveContainedFile(rootDir, fileName)
            ?: return@withContext AppResult.Err(AppError.Security("Path traversal rejected for '$fileName'"))
        try {
            val normalized = if (newJsonlLines.endsWith('\n')) newJsonlLines else "$newJsonlLines\n"
            FileOutputStream(safeFile, true).use { fos ->
                fos.write(normalized.toByteArray(Charsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            AppResult.Ok(Unit)
        } catch (e: IOException) {
            AppResult.Err(AppError.Storage("Could not append sync deltas: ${e.message}", e))
        }
    }
}

/**
 * Android Storage Access Framework (SAF) folder transport using `DocumentsContract` tree URIs
 * (compatible with Syncthing, Nextcloud Android client, Drive, and local shared storage).
 */
class SafFolderSyncTransport(
    private val context: Context,
    private val treeUri: Uri,
) : SyncTransport {

    override val backendType: SyncBackendType = SyncBackendType.SAF_FOLDER
    override val endpointDescription: String get() = treeUri.toString()

    override suspend fun verifyConnection(): AppResult<Unit> = withContext(Dispatchers.IO) {
        try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { /* readable */ }
                ?: return@withContext AppResult.Err(AppError.PermissionRevoked("Cannot access selected SAF sync folder."))
            AppResult.Ok(Unit)
        } catch (e: SecurityException) {
            AppResult.Err(AppError.PermissionRevoked("SAF folder permission was revoked; re-select the sync folder."))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Failed to access SAF sync folder: ${e.message}", e))
        }
    }

    override suspend fun listDeviceFiles(): AppResult<List<RemoteDeltaFile>> = withContext(Dispatchers.IO) {
        try {
            val entries = queryChildren().mapNotNull { child ->
                val remoteId = SyncTransport.extractDeviceIdOrNull(child.displayName) ?: return@mapNotNull null
                RemoteDeltaFile(
                    fileName = child.displayName,
                    remoteDeviceId = remoteId,
                    sizeBytes = child.sizeBytes,
                )
            }.sortedBy { it.fileName }
            AppResult.Ok(entries)
        } catch (e: SecurityException) {
            AppResult.Err(AppError.PermissionRevoked("SAF folder permission revoked."))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not list SAF sync folder: ${e.message}", e))
        }
    }

    override suspend fun readDeviceFile(fileName: String): AppResult<String> = withContext(Dispatchers.IO) {
        if (SyncTransport.extractDeviceIdOrNull(fileName) == null) {
            return@withContext AppResult.Err(AppError.Security("Rejected invalid sync delta filename: '$fileName'"))
        }
        try {
            val child = queryChildren().firstOrNull { it.displayName == fileName }
                ?: return@withContext AppResult.Ok("")
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, child.documentId)
            context.contentResolver.openInputStream(docUri)?.use { input ->
                when (val bytesRes = WorkspaceBackupCryptoAndSafety.readBoundedBytes(input, SyncTransport.MAX_DELTA_FILE_BYTES, fileName)) {
                    is AppResult.Ok -> AppResult.Ok(String(bytesRes.value, Charsets.UTF_8))
                    is AppResult.Err -> bytesRes
                }
            } ?: AppResult.Ok("")
        } catch (e: SecurityException) {
            AppResult.Err(AppError.PermissionRevoked("SAF read permission revoked."))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Failed to read '$fileName' from SAF folder: ${e.message}", e))
        }
    }

    override suspend fun appendToLocalDeviceFile(
        fileName: String,
        newJsonlLines: String,
    ): AppResult<Unit> = withContext(Dispatchers.IO) {
        if (newJsonlLines.isBlank()) return@withContext AppResult.Ok(Unit)
        if (SyncTransport.extractDeviceIdOrNull(fileName) == null) {
            return@withContext AppResult.Err(AppError.Security("Rejected invalid sync delta filename: '$fileName'"))
        }
        val normalized = if (newJsonlLines.endsWith('\n')) newJsonlLines else "$newJsonlLines\n"
        try {
            val resolver = context.contentResolver
            val existingChild = queryChildren().firstOrNull { it.displayName == fileName }
            if (existingChild == null) {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(
                    treeUri,
                    DocumentsContract.getTreeDocumentId(treeUri),
                )
                val createdUri = DocumentsContract.createDocument(
                    resolver,
                    parentUri,
                    "application/x-ndjson",
                    fileName,
                ) ?: return@withContext AppResult.Err(AppError.Storage("SAF provider refused to create '$fileName'."))
                resolver.openOutputStream(createdUri, "w")?.use { out ->
                    out.write(normalized.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: return@withContext AppResult.Err(AppError.Storage("Could not open SAF output stream."))
                return@withContext AppResult.Ok(Unit)
            }

            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, existingChild.documentId)
            // Try native append ("wa") first; fall back to read + full write ("wt") for cloud SAF providers
            // that do not implement O_APPEND.
            val appendedViaWa = runCatching {
                resolver.openOutputStream(docUri, "wa")?.use { out ->
                    out.write(normalized.toByteArray(Charsets.UTF_8))
                    out.flush()
                    true
                } ?: false
            }.getOrDefault(false)

            if (!appendedViaWa) {
                val existingContent = when (val readRes = readDeviceFile(fileName)) {
                    is AppResult.Ok -> readRes.value
                    is AppResult.Err -> return@withContext readRes
                }
                val combined = buildString(existingContent.length + normalized.length + 1) {
                    append(existingContent)
                    if (existingContent.isNotEmpty() && !existingContent.endsWith('\n')) append('\n')
                    append(normalized)
                }
                resolver.openOutputStream(docUri, "wt")?.use { out ->
                    out.write(combined.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: resolver.openOutputStream(docUri)?.use { out ->
                    out.write(combined.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: return@withContext AppResult.Err(AppError.Storage("Could not write to SAF document '$fileName'."))
            }
            AppResult.Ok(Unit)
        } catch (e: SecurityException) {
            AppResult.Err(AppError.PermissionRevoked("SAF write permission revoked."))
        } catch (e: Exception) {
            AppResult.Err(AppError.Storage("Could not write sync deltas to SAF folder: ${e.message}", e))
        }
    }

    private data class SafChildEntry(
        val documentId: String,
        val displayName: String,
        val mimeType: String?,
        val sizeBytes: Long?,
    )

    private fun queryChildren(): List<SafChildEntry> {
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val out = ArrayList<SafChildEntry>()
        context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            ),
            null,
            null,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val mime = if (cursor.isNull(2)) null else cursor.getString(2)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val size = if (cursor.isNull(3)) null else cursor.getLong(3)
                out += SafChildEntry(id, name, mime, size)
            }
        }
        return out
    }
}

/**
 * HTTPS WebDAV transport (RFC 4918) for accountless self-hosted sync (Nextcloud, ownCloud,
 * Fastmail, standard Apache/Nginx WebDAV).
 *
 * Security invariants:
 * - Strictly requires `https://` without embedded URL credentials (allows loopback `http://127.0.0.1`
 *   ONLY when [allowLoopbackHttpForTests] is explicitly enabled in unit tests).
 * - Reads username/password exclusively from Android Keystore-backed [CredentialStore] at request time.
 */
class WebDavSyncTransport(
    private val peerId: String,
    rawCollectionUrl: String,
    private val credentialStore: CredentialStore,
    private val okHttpClient: OkHttpClient = defaultHttpClient(),
    private val allowLoopbackHttpForTests: Boolean = false,
) : SyncTransport {

    override val backendType: SyncBackendType = SyncBackendType.WEBDAV_HTTPS
    private val normalizedBaseUrl: String = rawCollectionUrl.trim().trimEnd('/')
    override val endpointDescription: String get() = normalizedBaseUrl

    private val json = Json { ignoreUnknownKeys = true }

    fun validateEndpoint(): AppResult<String> {
        if (normalizedBaseUrl.isEmpty()) {
            return AppResult.Err(AppError.InvalidResponse("WebDAV server URL must not be empty."))
        }
        val uri = runCatching { URI(normalizedBaseUrl) }.getOrNull()
            ?: return AppResult.Err(AppError.InvalidResponse("Malformed WebDAV URL."))
        if (uri.userInfo != null) {
            return AppResult.Err(AppError.Security("Do not embed credentials inside the WebDAV URL; use the Keystore password field."))
        }
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
            ?: return AppResult.Err(AppError.InvalidResponse("WebDAV URL is missing a hostname."))
        return when {
            scheme == "https" -> AppResult.Ok(normalizedBaseUrl)
            scheme == "http" && allowLoopbackHttpForTests && AiProviderPresets.isLoopbackHost(host) ->
                AppResult.Ok(normalizedBaseUrl)
            else -> AppResult.Err(AppError.Security("WebDAV synchronization requires HTTPS (`https://`)."))
        }
    }

    private suspend fun buildAuthHeader(): AppResult<String> {
        val keyId = credentialKeyForPeer(peerId)
        val raw = when (val res = credentialStore.readApiKey(keyId)) {
            is AppResult.Ok -> res.value
            is AppResult.Err -> return AppResult.Err(
                AppError.Authentication("WebDAV credentials are missing or unavailable in Android Keystore."),
            )
        }
        val creds = runCatching {
            json.decodeFromString(WebDavStoredCredentials.serializer(), raw)
        }.getOrNull() ?: return AppResult.Err(AppError.Security("Stored WebDAV credentials are malformed."))
        return AppResult.Ok(Credentials.basic(creds.username, creds.password, Charsets.UTF_8))
    }

    override suspend fun verifyConnection(): AppResult<Unit> = withContext(Dispatchers.IO) {
        val urlRes = validateEndpoint()
        if (urlRes is AppResult.Err) return@withContext urlRes
        val authRes = buildAuthHeader()
        if (authRes is AppResult.Err) return@withContext authRes
        val authHeader = (authRes as AppResult.Ok).value

        val request = Request.Builder()
            .url("${(urlRes as AppResult.Ok).value}/")
            .method("PROPFIND", PROPFIND_MINIMAL_XML.toRequestBody(XML_MEDIA_TYPE))
            .header("Depth", "0")
            .header("Authorization", authHeader)
            .build()

        executeAndClassify(request) { response ->
            val code = response.code
            when {
                code in 200..299 || code == 207 -> AppResult.Ok(Unit)
                code == 401 || code == 403 -> AppResult.Err(AppError.Authentication("WebDAV authentication failed (HTTP $code)."))
                code == 404 -> AppResult.Err(AppError.NotFound("WebDAV remote folder not found (HTTP 404)."))
                else -> AppResult.Err(AppError.Http(code, "WebDAV server returned HTTP $code"))
            }
        }
    }

    override suspend fun listDeviceFiles(): AppResult<List<RemoteDeltaFile>> = withContext(Dispatchers.IO) {
        val urlRes = validateEndpoint()
        if (urlRes is AppResult.Err) return@withContext urlRes
        val authRes = buildAuthHeader()
        if (authRes is AppResult.Err) return@withContext authRes
        val authHeader = (authRes as AppResult.Ok).value

        val request = Request.Builder()
            .url("${(urlRes as AppResult.Ok).value}/")
            .method("PROPFIND", PROPFIND_MINIMAL_XML.toRequestBody(XML_MEDIA_TYPE))
            .header("Depth", "1")
            .header("Authorization", authHeader)
            .build()

        executeAndClassify(request) { response ->
            val code = response.code
            when {
                code in 200..299 || code == 207 -> {
                    val xmlBody = response.body.string()
                    AppResult.Ok(parsePropfindDeltaFiles(xmlBody))
                }
                code == 401 || code == 403 -> AppResult.Err(AppError.Authentication("WebDAV authentication failed (HTTP $code)."))
                code == 404 -> AppResult.Err(AppError.NotFound("WebDAV remote folder not found (HTTP 404)."))
                else -> AppResult.Err(AppError.Http(code, "WebDAV PROPFIND failed with HTTP $code"))
            }
        }
    }

    override suspend fun readDeviceFile(fileName: String): AppResult<String> = withContext(Dispatchers.IO) {
        if (SyncTransport.extractDeviceIdOrNull(fileName) == null) {
            return@withContext AppResult.Err(AppError.Security("Rejected invalid sync delta filename: '$fileName'"))
        }
        when (val res = fetchExistingFileWithEtag(fileName)) {
            is AppResult.Ok -> AppResult.Ok(res.value.first)
            is AppResult.Err -> res
        }
    }

    override suspend fun appendToLocalDeviceFile(
        fileName: String,
        newJsonlLines: String,
    ): AppResult<Unit> = withContext(Dispatchers.IO) {
        if (newJsonlLines.isBlank()) return@withContext AppResult.Ok(Unit)
        if (SyncTransport.extractDeviceIdOrNull(fileName) == null) {
            return@withContext AppResult.Err(AppError.Security("Rejected invalid sync delta filename: '$fileName'"))
        }
        val urlRes = validateEndpoint()
        if (urlRes is AppResult.Err) return@withContext urlRes
        val authRes = buildAuthHeader()
        if (authRes is AppResult.Err) return@withContext authRes
        val authHeader = (authRes as AppResult.Ok).value

        val (existingContent, etag) = when (val existingRes = fetchExistingFileWithEtag(fileName)) {
            is AppResult.Ok -> existingRes.value
            is AppResult.Err -> return@withContext existingRes
        }

        val normalizedNew = if (newJsonlLines.endsWith('\n')) newJsonlLines else "$newJsonlLines\n"
        val combined = buildString(existingContent.length + normalizedNew.length + 1) {
            append(existingContent)
            if (existingContent.isNotEmpty() && !existingContent.endsWith('\n')) append('\n')
            append(normalizedNew)
        }

        val targetUrl = "${(urlRes as AppResult.Ok).value}/$fileName"
        val putBuilder = Request.Builder()
            .url(targetUrl)
            .put(combined.toRequestBody(NDJSON_MEDIA_TYPE))
            .header("Authorization", authHeader)
        if (!etag.isNullOrBlank()) {
            putBuilder.header("If-Match", etag)
        }

        executeAndClassify(putBuilder.build()) { response ->
            val code = response.code
            when {
                code in 200..299 -> AppResult.Ok(Unit)
                code == 401 || code == 403 -> AppResult.Err(AppError.Authentication("WebDAV write unauthorized (HTTP $code)."))
                code == 412 -> AppResult.Err(AppError.Network("WebDAV ETag conflict while updating '$fileName'; retry sync."))
                else -> AppResult.Err(AppError.Http(code, "WebDAV PUT failed with HTTP $code"))
            }
        }
    }

    private suspend fun fetchExistingFileWithEtag(
        fileName: String,
    ): AppResult<Pair<String, String?>> {
        val urlRes = validateEndpoint()
        if (urlRes is AppResult.Err) return urlRes
        val authRes = buildAuthHeader()
        if (authRes is AppResult.Err) return authRes
        val authHeader = (authRes as AppResult.Ok).value

        val request = Request.Builder()
            .url("${(urlRes as AppResult.Ok).value}/$fileName")
            .get()
            .header("Authorization", authHeader)
            .build()

        return executeAndClassify(request) { response ->
            when (val code = response.code) {
                404 -> AppResult.Ok("" to null)
                in 200..299 -> {
                    val etag = response.header("ETag")
                    val bytesRes = WorkspaceBackupCryptoAndSafety.readBoundedBytes(
                        response.body.byteStream(),
                        SyncTransport.MAX_DELTA_FILE_BYTES,
                        fileName,
                    )
                    when (bytesRes) {
                        is AppResult.Ok -> AppResult.Ok(String(bytesRes.value, Charsets.UTF_8) to etag)
                        is AppResult.Err -> bytesRes
                    }
                }
                401, 403 -> AppResult.Err(AppError.Authentication("WebDAV read unauthorized (HTTP $code)."))
                else -> AppResult.Err(AppError.Http(code, "WebDAV GET failed with HTTP $code"))
            }
        }
    }

    private inline fun <T> executeAndClassify(
        request: Request,
        block: (okhttp3.Response) -> AppResult<T>,
    ): AppResult<T> = try {
        okHttpClient.newCall(request).execute().use(block)
    } catch (e: java.net.SocketTimeoutException) {
        AppResult.Err(AppError.Timeout("WebDAV server timed out."))
    } catch (e: IOException) {
        AppResult.Err(AppError.Network("WebDAV network error: ${e.message}", e))
    } catch (e: Exception) {
        AppResult.Err(AppError.Unknown("WebDAV error: ${e.message}", e))
    }

    internal fun parsePropfindDeltaFiles(xmlBody: String): List<RemoteDeltaFile> {
        if (xmlBody.isBlank()) return emptyList()
        val found = LinkedHashMap<String, RemoteDeltaFile>()
        runCatching {
            val factory = XmlPullParserFactory.newInstance().apply {
                isNamespaceAware = true
            }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xmlBody))
            var currentHref: String? = null
            var currentLength: Long? = null
            var currentEtag: String? = null
            var activeTag: String? = null

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        activeTag = parser.name?.lowercase()
                        if (activeTag == "response") {
                            currentHref = null
                            currentLength = null
                            currentEtag = null
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val text = parser.text?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            when (activeTag) {
                                "href" -> currentHref = text
                                "getcontentlength" -> currentLength = text.toLongOrNull()
                                "getetag" -> currentEtag = text
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val closing = parser.name?.lowercase()
                        val rawHref = currentHref
                        if (closing == "response" && rawHref != null) {
                            val decodedPath = runCatching {
                                URLDecoder.decode(rawHref.trimEnd('/'), "UTF-8")
                            }.getOrDefault(rawHref.trimEnd('/'))
                            val leaf = decodedPath.substringAfterLast('/')
                            val remoteId = SyncTransport.extractDeviceIdOrNull(leaf)
                            if (remoteId != null) {
                                found[leaf] = RemoteDeltaFile(
                                    fileName = leaf,
                                    remoteDeviceId = remoteId,
                                    sizeBytes = currentLength,
                                    etag = currentEtag,
                                )
                            }
                        }
                        activeTag = null
                    }
                }
                eventType = parser.next()
            }
        }
        return found.values.sortedBy { it.fileName }
    }

    companion object {
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private val NDJSON_MEDIA_TYPE = "application/x-ndjson; charset=utf-8".toMediaType()
        private const val PROPFIND_MINIMAL_XML =
            """<?xml version="1.0" encoding="utf-8" ?><d:propfind xmlns:d="DAV:"><d:prop><d:getcontentlength/><d:getetag/></d:prop></d:propfind>"""

        fun credentialKeyForPeer(peerId: String): String = "byos_webdav_$peerId"

        fun encodeCredentialsJson(username: String, password: String): String =
            Json.encodeToString(
                WebDavStoredCredentials.serializer(),
                WebDavStoredCredentials(username = username.trim(), password = password),
            )

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}
