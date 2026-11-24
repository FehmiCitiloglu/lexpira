package com.lexpira.core.dictionary.language

import android.graphics.Bitmap
import kotlinx.serialization.Serializable

fun requiredTranslationModels(source: String, target: String): Set<String> = setOf(source, target) - "en"

fun ocrWordFromPixels(text: String, start: Int, left: Int, top: Int, right: Int, bottom: Int,
    bitmapWidth: Int, bitmapHeight: Int, widthPoints: Float, heightPoints: Float): OcrWord {
    require(bitmapWidth > 0 && bitmapHeight > 0 && widthPoints > 0 && heightPoints > 0)
    return OcrWord(text, start, start + text.length,
        left.coerceIn(0, bitmapWidth) * widthPoints / bitmapWidth,
        top.coerceIn(0, bitmapHeight) * heightPoints / bitmapHeight,
        right.coerceIn(0, bitmapWidth) * widthPoints / bitmapWidth,
        bottom.coerceIn(0, bitmapHeight) * heightPoints / bitmapHeight)
}

@Serializable data class OcrWord(val text: String, val start: Int, val end: Int, val left: Float, val top: Float, val right: Float, val bottom: Float)
@Serializable data class OcrPage(val text: String, val words: List<OcrWord>) {
    fun wordAt(x: Float, y: Float) = words.filter { x in it.left..it.right && y in it.top..it.bottom }
        .minByOrNull { (it.right - it.left) * (it.bottom - it.top) }
}

/**
 * Supported ML Kit OCR scripts. [LATIN] is bundled in the base APK; non-Latin scripts
 * are probed cleanly at runtime so unavailable optional script artifacts never crash
 * or bloat APK size / 16 KiB native alignment.
 */
@Serializable
enum class OcrScript(val displayName: String) {
    LATIN("Latin (EN/TR/EU)"),
    CHINESE("Chinese"),
    DEVANAGARI("Devanagari"),
    JAPANESE("Japanese"),
    KOREAN("Korean");

    companion object {
        fun fromNameOrDefault(raw: String?): OcrScript =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: LATIN
    }
}

/** Text never leaves the device. Model downloads are a separate explicit action. */
interface LanguageTools {
    suspend fun detect(text: String): String?
    suspend fun translate(text: String, source: String, target: String): String
    suspend fun models(): Set<String>
    suspend fun download(language: String, wifiOnly: Boolean)
    suspend fun remove(language: String)
    suspend fun recognize(bitmap: Bitmap, widthPoints: Float, heightPoints: Float, key: String): OcrPage
    suspend fun recognize(
        bitmap: Bitmap,
        widthPoints: Float,
        heightPoints: Float,
        key: String,
        script: OcrScript,
    ): OcrPage = recognize(bitmap, widthPoints, heightPoints, "$key:${script.name}")
    fun availableOcrScripts(): Set<OcrScript> = setOf(OcrScript.LATIN)
    suspend fun cachedOcr(key: String): OcrPage?
    suspend fun clearCache()
    fun supportsTranslation(language: String): Boolean = true
}
