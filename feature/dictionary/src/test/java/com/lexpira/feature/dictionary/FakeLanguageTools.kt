package com.lexpira.feature.dictionary

import android.graphics.Bitmap
import com.lexpira.core.dictionary.language.*

class FakeLanguageTools : LanguageTools {
    var detected: String? = null
    var translation = "translated"
    val translatedTexts = mutableListOf<String>()
    override suspend fun detect(text: String) = detected
    override suspend fun translate(text: String, source: String, target: String): String { translatedTexts += text; return translation }
    override suspend fun models() = setOf("en", "tr")
    override suspend fun download(language: String, wifiOnly: Boolean) = Unit
    override suspend fun remove(language: String) = Unit
    override suspend fun recognize(bitmap: Bitmap, widthPoints: Float, heightPoints: Float, key: String) = OcrPage("", emptyList())
    override suspend fun cachedOcr(key: String): OcrPage? = null
    override suspend fun clearCache() = Unit
}
