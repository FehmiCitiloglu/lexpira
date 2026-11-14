package com.lexpira.core.dictionary.pack

import android.content.Context
import android.net.Uri
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.DictionaryPackManager
import com.lexpira.core.dictionary.domain.PackSource
import com.lexpira.core.dictionary.domain.PackId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

/** Imports a self-describing SQLite pack from SAF. No filename or persisted URI
 * permissions are needed. The pack manager validates its schema and metadata. */
class DictionaryPackImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val packs: DictionaryPackManager,
) {
    suspend fun import(uri: Uri, updateId: PackId? = null): AppResult<DictionaryPack> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "dictionary-imports").apply { mkdirs() }
        val file = File(dir, "${UUID.randomUUID()}.db")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext AppResult.err(AppError.NotFound("Cannot open the selected dictionary pack"))
            input.use { source ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_PACK_BYTES) { "Dictionary pack exceeds 256 MB" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (updateId == null) packs.install(PackSource.UserFile(file.name)) else packs.update(updateId, PackSource.UserFile(file.name))
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            AppResult.err(AppError.Storage(e.message ?: "Could not import dictionary pack", e))
        } finally { file.delete() }
    }
    companion object { const val MAX_PACK_BYTES = 256L * 1024 * 1024 }
}
