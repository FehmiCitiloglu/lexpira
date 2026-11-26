package com.lexpira.core.common.preferences

import kotlinx.serialization.Serializable

/**
 * Non-secret user preferences. Secrets never live here — API keys are stored through
 * the Keystore-backed [com.lexpira.core.security.CredentialStore].
 *
 * Persisted with DataStore; all fields have safe defaults so the app works offline
 * and without AI from the very first launch.
 */
enum class AppLanguage {
    SYSTEM,
    ENGLISH,
    TURKISH;

    fun resolved(deviceLanguageCode: String = java.util.Locale.getDefault().language): AppLanguage =
        when (this) {
            SYSTEM -> if (deviceLanguageCode.lowercase(java.util.Locale.ROOT).startsWith("tr")) TURKISH else ENGLISH
            ENGLISH -> ENGLISH
            TURKISH -> TURKISH
        }

    fun resolvedLocale(deviceLanguageCode: String = java.util.Locale.getDefault().language): java.util.Locale =
        when (resolved(deviceLanguageCode)) {
            TURKISH -> java.util.Locale("tr", "TR")
            ENGLISH, SYSTEM -> java.util.Locale.ENGLISH
        }
}

/** Application chrome light/dark theme mode (independent of per-document reading appearance). */
enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/** Reader page flow / spread layout mode. */
enum class ReaderLayoutMode {
    SINGLE_CONTINUOUS,
    TWO_PAGE_SPREAD,
    TWO_PAGE_COVER_FIRST,
}

/** Hardware S Pen side-button action when pressed during reading/annotation. */
enum class SPenButtonAction {
    ERASER,
    LASSO,
    TEXT_SELECT,
    TOGGLE_LAST_BRUSH,
    QUICK_TRANSLATE,
}

/** S Pen side-button scrolling behavior while hovering over a PDF page (EMR/USI, no BLE required). */
enum class HoverButtonScrollMode {
    /** Hover side-button scrolling disabled. */
    OFF,
    /** Zone-aware short-tap smooth step scroll (< 280 ms) + press-and-hold continuous scroll. */
    ZONE_TAP_HOLD,
    /** Hold side button in mid-air and move stylus vertically to pan the document directly. */
    HOVER_DRAG_PAN,
}

/** Behavior when pressing the S Pen hover side button in the middle 40%-60% viewport band. */
enum class HoverMiddleZoneBehavior {
    NEUTRAL,
    STEP_DOWN,
}

/** Which horizontal side of a PDF page carries the extended virtual note-taking margin. */
@Serializable
enum class ExtendedMarginSide {
    RIGHT,
    LEFT,
}

/** Width of the extended virtual margin as a fraction of PDF page width (`0%`, `25%`, `40%`). */
@Serializable
enum class ExtendedMarginPreset(val widthFraction: Float) {
    NONE(0f),
    MEDIUM(0.25f),
    WIDE(0.40f),
}

/** Background paper guide rendered inside the extended virtual margin strip. */
@Serializable
enum class MarginPaperPattern {
    PLAIN,
    RULED,
    DOTTED,
}

/** Per-document extended virtual margin configuration (persisted in DataStore; zero Room migration). */
@Serializable
data class ExtendedMarginPref(
    val preset: ExtendedMarginPreset = ExtendedMarginPreset.NONE,
    val side: ExtendedMarginSide = ExtendedMarginSide.RIGHT,
    val pattern: MarginPaperPattern = MarginPaperPattern.RULED,
) {
    val isEnabled: Boolean get() = preset != ExtendedMarginPreset.NONE
}

data class UserPreferences(
    val globalAppearanceId: String = "original",
    val librarySort: LibrarySort = LibrarySort.RECENTLY_OPENED,
    val hoverPreviewEnabled: Boolean = false,
    val copyImportedDocuments: Boolean = true,
    val ai: AiPreferences = AiPreferences(),
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    /**
     * When non-null and system/app theme is dark, documents without a per-document
     * appearance override automatically render with this dark reading appearance.
     */
    val autoNightAppearanceId: String? = null,
    val readerLayoutMode: ReaderLayoutMode = ReaderLayoutMode.SINGLE_CONTINUOUS,
    val lockHorizontalPan: Boolean = false,
    val readingRulerEnabled: Boolean = false,
    val readingRulerHeightDp: Float = 72f,
    val readingRulerDimAlpha: Float = 0.35f,
    val readingRulerFollowHover: Boolean = true,
    val readingRulerAutoScroll: Boolean = true,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPreferredVoiceEn: String? = null,
    val ttsPreferredVoiceTr: String? = null,
    val sPenButtonAction: SPenButtonAction = SPenButtonAction.ERASER,
    val sPenAirActionsEnabled: Boolean = true,
    val hoverButtonScrollMode: HoverButtonScrollMode = HoverButtonScrollMode.ZONE_TAP_HOLD,
    val hoverButtonScrollStepFraction: Float = 0.35f,
    val hoverButtonScrollSpeed: Float = 1.0f,
    val hoverButtonMiddleZoneBehavior: HoverMiddleZoneBehavior = HoverMiddleZoneBehavior.NEUTRAL,
    val holdToSnapEnabled: Boolean = true,
    val straightHighlighterEnabled: Boolean = false,
    val eraserPartialMode: Boolean = false,
    val eraserHighlighterOnly: Boolean = false,
    val eraserDiameterDp: Float = 24f,
    val documentExtendedMargins: Map<String, ExtendedMarginPref> = emptyMap(),
    /** When true (default), saving a vocabulary word immediately creates FSRS-6 study card(s). */
    val directFsrsCardOnWordSave: Boolean = true,
    /** Selected ML Kit OCR script (`LATIN`, `CHINESE`, `DEVANAGARI`, `JAPANESE`, `KOREAN`). */
    val ocrScript: String = "LATIN",
    /** Explicit opt-in enabling `PdfView.setOcrProvider(...)` for scanned PDF text selection/search. */
    val pdfViewOcrEnabled: Boolean = false,
    /** Random install-local UUID used for BYOS HLC delta attribution (never hardware ID). */
    val syncDeviceId: String = "",
    /** Enables periodic background BYOS synchronization via WorkManager. */
    val byosSyncEnabled: Boolean = false,
    /** Periodic BYOS sync interval in hours (`1`, `6`, `12`, `24`). */
    val byosPeriodicIntervalHours: Int = 6,
    /** Restricts remote WebDAV background sync to unmetered Wi-Fi connections. */
    val byosWifiOnly: Boolean = true,
) {
    fun extendedMarginFor(documentId: String): ExtendedMarginPref =
        documentExtendedMargins[documentId] ?: ExtendedMarginPref()
}

enum class LibrarySort {
    RECENTLY_OPENED,
    TITLE_ASC,
    TITLE_DESC,
    PROGRESS_DESC,
}

data class AiPreferences(
    /** Provider id, or [PROVIDER_DISABLED] when remote AI is switched off. */
    val providerId: String = PROVIDER_DISABLED,
    /** Manual model selection; null means "auto" routing mode. */
    val modelId: String? = null,
    val cloudProcessingEnabled: Boolean = false,
    val sendSelectedTextOnly: Boolean = true,
    val showDataPreview: Boolean = true,
    val rememberConsent: Boolean = false,
    val requestTimeoutMs: Long = 60_000L,
    val maxOutputTokens: Int = 1024,
    /** BCP-47 tag for AI Context/summary answers; null = follow source text language. */
    val responseLanguage: String? = null,
    /** BCP-47 tag for AI & quick translations; null = fallback to [responseLanguage] or EN↔TR pair. */
    val translationTargetLanguage: String? = null,
    /** Opt-in HTTPS web lexical/encyclopedia lookup when AI translation needs verification or is requested. */
    val webSearchForTranslation: Boolean = false,
    /** Preferred context budget (characters) sent along with a selection. */
    val contextLengthChars: Int = 600,
    /** User-configured built-in presets and custom OpenAI-compatible AI provider profiles. */
    val customProviders: List<AiProviderProfile> = emptyList(),
    /** Last selected model per provider id so switching providers never leaks incompatible model ids. */
    val providerModels: Map<String, String> = emptyMap(),
    /** Explicit privacy-aware provider fallback policy (default DISABLED). */
    val fallbackPolicy: AiFallbackPolicy = AiFallbackPolicy.DISABLED,
    /** Provider connection IDs explicitly approved for fallback when policy is APPROVED_PROVIDERS_ONLY. */
    val approvedFallbackProviderIds: Set<String> = emptySet(),
    /** Per-task preferred provider & model routes keyed by [AiTaskType.name]. */
    val taskRoutes: Map<String, AiTaskRoutePref> = emptyMap(),
    /**
     * Capabilities confirmed via successful live test requests, keyed by `"$providerId::$modelId"`
     * mapping to sets of capability names (`TEXT_GENERATION`, `VISION`, `EMBEDDING`, etc.).
     */
    val confirmedCapabilities: Map<String, Set<String>> = emptyMap(),
    /** Explicit user opt-in required before sending bulk document chunks to a remote embedding provider. */
    val allowRemoteBulkEmbedding: Boolean = false,
    /** Optional daily token budget cap (null = unlimited). */
    val dailyTokenBudget: Int? = null,
) {
    fun effectiveModelIdFor(targetProviderId: String): String? =
        if (targetProviderId == providerId) modelId ?: providerModels[targetProviderId] else providerModels[targetProviderId]

    fun routeFor(task: AiTaskType): AiTaskRoutePref? = taskRoutes[task.name]?.takeIf { it.enabled }

    fun confirmedCapabilitiesFor(providerId: String, modelId: String): Set<String> =
        confirmedCapabilities["$providerId::$modelId"].orEmpty()

    companion object {
        const val PROVIDER_DISABLED = "disabled"
    }
}
