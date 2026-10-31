package com.lexpira.core.dictionary.extraction

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.LemmaCandidates
import com.lexpira.core.dictionary.domain.LemmaStrategy
import com.lexpira.core.dictionary.domain.WordNormalizer
import com.lexpira.core.document.PageGeometryMapper
import com.lexpira.core.document.PagePoint
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.SearchHit
import com.lexpira.core.document.TextSelectionProvider
import com.lexpira.core.document.ViewportTransform
import com.lexpira.core.document.WordHit

/**
 * Shared JVM test doubles for the extraction tests. Fake providers return exactly
 * what the test configures — no default behaviour that could mask a regression.
 */

internal class FakeTextSelectionProvider(
    private val texts: Map<Int, String> = emptyMap(),
    var wordHit: AppResult<WordHit?> = AppResult.ok(null),
    var sentence: AppResult<String?> = AppResult.ok(null),
    var textError: AppError? = null,
) : TextSelectionProvider {

    var pageTextCalls = 0
    var wordAtCalls = 0

    override suspend fun pageText(pageIndex: Int): AppResult<String> {
        pageTextCalls++
        textError?.let { return AppResult.err(it) }
        return AppResult.ok(texts[pageIndex] ?: "")
    }

    override suspend fun wordAt(pageIndex: Int, pageX: Float, pageY: Float): AppResult<WordHit?> {
        wordAtCalls++
        return wordHit
    }

    override suspend fun sentenceContaining(pageIndex: Int, charIndex: Int): AppResult<String?> = sentence

    override suspend fun search(query: String, maxResults: Int): AppResult<List<SearchHit>> =
        AppResult.ok(emptyList())
}

internal class FakeGeometryMapper(
    private val toPage: (Float, Float) -> PagePoint? = { x, y -> PagePoint(x, y) },
    private val toViewport: (Float, Float) -> PagePoint = { x, y -> PagePoint(x, y) },
) : PageGeometryMapper {

    override fun viewportToPage(transform: ViewportTransform, viewportX: Float, viewportY: Float): PagePoint? =
        toPage(viewportX, viewportY)

    override fun pageToViewport(transform: ViewportTransform, pageX: Float, pageY: Float): PagePoint =
        toViewport(pageX, pageY)
}

internal class FakeWordNormalizer(
    private val primary: String? = null,
    private val alternatives: List<String> = emptyList(),
    private val strategy: LemmaStrategy = LemmaStrategy.NONE,
) : WordNormalizer {

    var lemmatizeCalls = 0

    override fun normalize(surfaceForm: String, language: String): String = surfaceForm

    override fun lemmatize(surfaceForm: String, language: String): LemmaCandidates {
        lemmatizeCalls++
        return LemmaCandidates(primary = primary, alternatives = alternatives, strategy = strategy)
    }
}

internal fun testTransform(): ViewportTransform = ViewportTransform(
    zoom = 1f,
    scrollX = 0f,
    scrollY = 0f,
    pageOriginX = 0f,
    pageOriginY = 0f,
    pageWidthPoints = 600f,
    pageHeightPoints = 800f,
    baseScale = 1f,
)

internal fun wordHit(
    word: String,
    pageIndex: Int = 0,
    charStart: Int = 0,
    charEnd: Int = word.length,
    sentence: String? = null,
): WordHit = WordHit(
    pageIndex = pageIndex,
    word = word,
    bounds = PageRect(left = 10f, top = 20f, right = 30f, bottom = 40f),
    charStart = charStart,
    charEnd = charEnd,
    sentence = sentence,
)