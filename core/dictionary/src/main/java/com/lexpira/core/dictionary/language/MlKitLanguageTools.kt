package com.lexpira.core.dictionary.language

import android.content.Context
import android.graphics.Bitmap
import android.util.AtomicFile
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** Completion is awaited before closing native clients or recycling caller bitmaps,
 * even if a caller is cancelled while an ML Kit Task is processing. */
private suspend fun <T> Task<T>.result(): T = suspendCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.resumeWithException(java.util.concurrent.CancellationException()) }
}

@Singleton
class MlKitLanguageTools @Inject constructor(@ApplicationContext private val context: Context,
    private val preferences: LanguagePreferences,
    private val runtime: GoogleToolsRuntime) : LanguageTools {
    private val manager: RemoteModelManager get() { activate(); return RemoteModelManager.getInstance() }
    private fun activate() {
        runtime.activate()
    }
    private val dir = File(context.cacheDir, "language-cache-v1")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    override suspend fun detect(text: String): String? {
        if (!preferences.mlKitEnabled) return null
        if (text.count(Char::isLetter) < 12) return null
        activate()
        val identifier = LanguageIdentification.getClient()
        return try { identifier.identifyLanguage(text.take(2000)).result().takeIf { it in setOf("en", "tr") } }
        finally { identifier.close() }
    }
    override suspend fun models(): Set<String> = if (!preferences.mlKitEnabled) setOf("en") else
        manager.getDownloadedModels(TranslateRemoteModel::class.java).result().map { it.language }.toSet() + "en"
    override suspend fun download(language: String, wifiOnly: Boolean) {
        require(language in setOf("en", "tr"))
        if (language == "en") return // English is the built-in pivot, not a remote model.
        val conditions = DownloadConditions.Builder().apply { if (wifiOnly) requireWifi() }.build()
        manager.download(TranslateRemoteModel.Builder(language).build(), conditions).result()
    }
    override suspend fun remove(language: String) {
        require(language == "tr") { "English is built in" }
        manager.deleteDownloadedModel(TranslateRemoteModel.Builder(language).build()).result()
    }
    override suspend fun translate(text: String, source: String, target: String): String {
        activate()
        require(source in setOf("en", "tr") && target in setOf("en", "tr"))
        require(text.isNotBlank() && text.length <= 2000)
        if (source == target) return text
        val key = "translation:$source:$target:$text"
        read(key)?.let { return it }
        require(requiredTranslationModels(source, target).all { it in models() }) { "Download the Turkish translation model in Vocabulary first." }
        val translator = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        return try {
            val translated = translator.translate(text).result()
            currentCoroutineContext().ensureActive()
            write(key, translated)
            translated
        } finally { translator.close() }
    }
    override suspend fun cachedOcr(key: String): OcrPage? = read("ocr:$key")?.let {
        runCatching { json.decodeFromString<OcrPage>(it) }.getOrNull()
    }
    override suspend fun recognize(bitmap: Bitmap, widthPoints: Float, heightPoints: Float, key: String): OcrPage {
        activate()
        cachedOcr(key)?.let { return it }
        require(widthPoints > 0 && heightPoints > 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).result()
            currentCoroutineContext().ensureActive()
            val text = StringBuilder()
            val words = mutableListOf<OcrWord>()
            result.textBlocks.forEach { block -> block.lines.forEach { line ->
                line.elements.forEach { element ->
                    val bounds = element.boundingBox ?: return@forEach
                    if (text.isNotEmpty() && text.last() != '\n') text.append(' ')
                    val start = text.length
                    text.append(element.text)
                    words += ocrWordFromPixels(element.text, start, bounds.left, bounds.top, bounds.right, bounds.bottom,
                        bitmap.width, bitmap.height, widthPoints, heightPoints)
                }
                text.append('\n')
            } }
            OcrPage(text.toString(), words).also { write("ocr:$key", json.encodeToString(it)) }
        } finally { recognizer.close() }
    }
    override suspend fun clearCache() = withContext(Dispatchers.IO) { synchronized(lock) {
        dir.listFiles()?.forEach { it.delete() }; Unit
    } }
    private fun file(key: String): File = File(dir, MessageDigest.getInstance("SHA-256")
        .digest(key.toByteArray()).joinToString("") { "%02x".format(it) } + ".json")
    private suspend fun read(key: String): String? = withContext(Dispatchers.IO) { synchronized(lock) {
        val file = file(key)
        if (!file.exists() || file.length() > 2_000_000) null else runCatching { AtomicFile(file).openRead().bufferedReader().use { it.readText() } }.getOrNull()
    } }
    private suspend fun write(key: String, text: String) = withContext(Dispatchers.IO) { synchronized(lock) {
        if (text.length > 1_000_000) return@synchronized
        dir.mkdirs()
        val atomic = AtomicFile(file(key))
        val output = atomic.startWrite()
        try { output.write(text.toByteArray()); atomic.finishWrite(output) }
        catch (e: Exception) { atomic.failWrite(output); throw e }
        dir.listFiles()?.filter { it.extension == "json" }?.sortedByDescending { it.lastModified() }
            ?.drop(48)?.forEach { it.delete() }
    } }
}
