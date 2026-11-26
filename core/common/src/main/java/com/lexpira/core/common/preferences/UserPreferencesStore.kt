package com.lexpira.core.common.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.util.Locale

private val Context.lexpiraDataStore: DataStore<Preferences> by preferencesDataStore(name = "lexpira_prefs")

/**
 * DataStore-backed store for non-secret preferences. Writes are atomic and the whole
 * preference set is exposed as a single [Flow] of [UserPreferences].
 */
class UserPreferencesStore(private val context: Context) : UserPreferenceSource {

    private object Keys {
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val GLOBAL_APPEARANCE_ID = stringPreferencesKey("global_appearance_id")
        val AUTO_NIGHT_APPEARANCE_ID = stringPreferencesKey("auto_night_appearance_id")
        val READER_LAYOUT_MODE = stringPreferencesKey("reader_layout_mode")
        val LOCK_HORIZONTAL_PAN = booleanPreferencesKey("lock_horizontal_pan")
        val READING_RULER_ENABLED = booleanPreferencesKey("reading_ruler_enabled")
        val READING_RULER_HEIGHT_DP = floatPreferencesKey("reading_ruler_height_dp")
        val READING_RULER_DIM_ALPHA = floatPreferencesKey("reading_ruler_dim_alpha")
        val READING_RULER_FOLLOW_HOVER = booleanPreferencesKey("reading_ruler_follow_hover")
        val READING_RULER_AUTO_SCROLL = booleanPreferencesKey("reading_ruler_auto_scroll")
        val TTS_SPEECH_RATE = floatPreferencesKey("tts_speech_rate")
        val TTS_PREFERRED_VOICE_EN = stringPreferencesKey("tts_preferred_voice_en")
        val TTS_PREFERRED_VOICE_TR = stringPreferencesKey("tts_preferred_voice_tr")
        val SPEN_BUTTON_ACTION = stringPreferencesKey("spen_button_action")
        val SPEN_AIR_ACTIONS_ENABLED = booleanPreferencesKey("spen_air_actions_enabled")
        val HOVER_BUTTON_SCROLL_MODE = stringPreferencesKey("hover_button_scroll_mode")
        val HOVER_BUTTON_SCROLL_STEP_FRACTION = floatPreferencesKey("hover_button_scroll_step_fraction")
        val HOVER_BUTTON_SCROLL_SPEED = floatPreferencesKey("hover_button_scroll_speed")
        val HOVER_BUTTON_MIDDLE_ZONE = stringPreferencesKey("hover_button_middle_zone")
        val HOLD_TO_SNAP_ENABLED = booleanPreferencesKey("hold_to_snap_enabled")
        val STRAIGHT_HIGHLIGHTER_ENABLED = booleanPreferencesKey("straight_highlighter_enabled")
        val ERASER_PARTIAL_MODE = booleanPreferencesKey("eraser_partial_mode")
        val ERASER_HIGHLIGHTER_ONLY = booleanPreferencesKey("eraser_highlighter_only")
        val ERASER_DIAMETER_DP = floatPreferencesKey("eraser_diameter_dp")
        val DOCUMENT_EXTENDED_MARGINS_JSON = stringPreferencesKey("document_extended_margins_json")
        val DIRECT_FSRS_CARD_ON_WORD_SAVE = booleanPreferencesKey("direct_fsrs_card_on_word_save")
        val OCR_SCRIPT = stringPreferencesKey("ocr_script")
        val PDF_VIEW_OCR_ENABLED = booleanPreferencesKey("pdf_view_ocr_enabled")
        val SYNC_DEVICE_ID = stringPreferencesKey("sync_device_id")
        val BYOS_SYNC_ENABLED = booleanPreferencesKey("byos_sync_enabled")
        val BYOS_PERIODIC_INTERVAL_HOURS = intPreferencesKey("byos_periodic_interval_hours")
        val BYOS_WIFI_ONLY = booleanPreferencesKey("byos_wifi_only")
        val LIBRARY_SORT = stringPreferencesKey("library_sort")
        val HOVER_PREVIEW_ENABLED = booleanPreferencesKey("hover_preview_enabled")
        val COPY_IMPORTED_DOCUMENTS = booleanPreferencesKey("copy_imported_documents")

        val AI_PROVIDER_ID = stringPreferencesKey("ai_provider_id")
        val AI_MODEL_ID = stringPreferencesKey("ai_model_id")
        val AI_CLOUD_PROCESSING_ENABLED = booleanPreferencesKey("ai_cloud_processing_enabled")
        val AI_SEND_SELECTED_TEXT_ONLY = booleanPreferencesKey("ai_send_selected_text_only")
        val AI_SHOW_DATA_PREVIEW = booleanPreferencesKey("ai_show_data_preview")
        val AI_REMEMBER_CONSENT = booleanPreferencesKey("ai_remember_consent")
        val AI_REQUEST_TIMEOUT_MS = longPreferencesKey("ai_request_timeout_ms")
        val AI_MAX_OUTPUT_TOKENS = intPreferencesKey("ai_max_output_tokens")
        val AI_RESPONSE_LANGUAGE = stringPreferencesKey("ai_response_language")
        val AI_TRANSLATION_TARGET_LANGUAGE = stringPreferencesKey("ai_translation_target_language")
        val AI_WEB_SEARCH_TRANSLATION = booleanPreferencesKey("ai_web_search_translation")
        val AI_CONTEXT_LENGTH_CHARS = intPreferencesKey("ai_context_length_chars")
        val AI_CUSTOM_PROVIDERS_JSON = stringPreferencesKey("ai_custom_providers_json")
        val AI_PROVIDER_MODELS_JSON = stringPreferencesKey("ai_provider_models_json")
        val AI_FALLBACK_POLICY = stringPreferencesKey("ai_fallback_policy")
        val AI_APPROVED_FALLBACK_IDS_JSON = stringPreferencesKey("ai_approved_fallback_ids_json")
        val AI_TASK_ROUTES_JSON = stringPreferencesKey("ai_task_routes_json")
        val AI_CONFIRMED_CAPABILITIES_JSON = stringPreferencesKey("ai_confirmed_capabilities_json")
        val AI_ALLOW_REMOTE_BULK_EMBEDDING = booleanPreferencesKey("ai_allow_remote_bulk_embedding")
        val AI_DAILY_TOKEN_BUDGET = intPreferencesKey("ai_daily_token_budget")
    }

    override val preferences: Flow<UserPreferences> = context.lexpiraDataStore.data.map { prefs ->
        UserPreferences(
            globalAppearanceId = prefs[Keys.GLOBAL_APPEARANCE_ID] ?: "original",
            librarySort = prefs[Keys.LIBRARY_SORT]?.let { runCatching { LibrarySort.valueOf(it) }.getOrNull() }
                ?: LibrarySort.RECENTLY_OPENED,
            hoverPreviewEnabled = prefs[Keys.HOVER_PREVIEW_ENABLED] ?: false,
            copyImportedDocuments = prefs[Keys.COPY_IMPORTED_DOCUMENTS] ?: true,
            ai = readAiPreferences(prefs),
            appLanguage = prefs[Keys.APP_LANGUAGE]?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                ?: AppLanguage.SYSTEM,
            appThemeMode = prefs[Keys.APP_THEME_MODE]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.SYSTEM,
            autoNightAppearanceId = prefs[Keys.AUTO_NIGHT_APPEARANCE_ID]?.takeIf { it.isNotBlank() },
            readerLayoutMode = prefs[Keys.READER_LAYOUT_MODE]?.let {
                runCatching { ReaderLayoutMode.valueOf(it) }.getOrNull()
            } ?: ReaderLayoutMode.SINGLE_CONTINUOUS,
            lockHorizontalPan = prefs[Keys.LOCK_HORIZONTAL_PAN] ?: false,
            readingRulerEnabled = prefs[Keys.READING_RULER_ENABLED] ?: false,
            readingRulerHeightDp = (prefs[Keys.READING_RULER_HEIGHT_DP] ?: 72f).coerceIn(40f, 180f),
            readingRulerDimAlpha = (prefs[Keys.READING_RULER_DIM_ALPHA] ?: 0.35f).coerceIn(0.10f, 0.70f),
            readingRulerFollowHover = prefs[Keys.READING_RULER_FOLLOW_HOVER] ?: true,
            readingRulerAutoScroll = prefs[Keys.READING_RULER_AUTO_SCROLL] ?: true,
            ttsSpeechRate = (prefs[Keys.TTS_SPEECH_RATE] ?: 1.0f).coerceIn(0.5f, 2.0f),
            ttsPreferredVoiceEn = prefs[Keys.TTS_PREFERRED_VOICE_EN]?.takeIf { it.isNotBlank() },
            ttsPreferredVoiceTr = prefs[Keys.TTS_PREFERRED_VOICE_TR]?.takeIf { it.isNotBlank() },
            sPenButtonAction = prefs[Keys.SPEN_BUTTON_ACTION]?.let {
                runCatching { SPenButtonAction.valueOf(it) }.getOrNull()
            } ?: SPenButtonAction.ERASER,
            sPenAirActionsEnabled = prefs[Keys.SPEN_AIR_ACTIONS_ENABLED] ?: true,
            hoverButtonScrollMode = prefs[Keys.HOVER_BUTTON_SCROLL_MODE]?.let {
                runCatching { HoverButtonScrollMode.valueOf(it) }.getOrNull()
            } ?: HoverButtonScrollMode.ZONE_TAP_HOLD,
            hoverButtonScrollStepFraction = (prefs[Keys.HOVER_BUTTON_SCROLL_STEP_FRACTION] ?: 0.35f).coerceIn(0.20f, 0.90f),
            hoverButtonScrollSpeed = (prefs[Keys.HOVER_BUTTON_SCROLL_SPEED] ?: 1.0f).coerceIn(0.3f, 2.0f),
            hoverButtonMiddleZoneBehavior = prefs[Keys.HOVER_BUTTON_MIDDLE_ZONE]?.let {
                runCatching { HoverMiddleZoneBehavior.valueOf(it) }.getOrNull()
            } ?: HoverMiddleZoneBehavior.NEUTRAL,
            holdToSnapEnabled = prefs[Keys.HOLD_TO_SNAP_ENABLED] ?: true,
            straightHighlighterEnabled = prefs[Keys.STRAIGHT_HIGHLIGHTER_ENABLED] ?: false,
            eraserPartialMode = prefs[Keys.ERASER_PARTIAL_MODE] ?: false,
            eraserHighlighterOnly = prefs[Keys.ERASER_HIGHLIGHTER_ONLY] ?: false,
            eraserDiameterDp = (prefs[Keys.ERASER_DIAMETER_DP] ?: 24f).coerceIn(8f, 48f),
            documentExtendedMargins = decodeExtendedMargins(prefs[Keys.DOCUMENT_EXTENDED_MARGINS_JSON]),
            directFsrsCardOnWordSave = prefs[Keys.DIRECT_FSRS_CARD_ON_WORD_SAVE] ?: true,
            ocrScript = prefs[Keys.OCR_SCRIPT]?.takeIf { it.isNotBlank() } ?: "LATIN",
            pdfViewOcrEnabled = prefs[Keys.PDF_VIEW_OCR_ENABLED] ?: false,
            syncDeviceId = prefs[Keys.SYNC_DEVICE_ID].orEmpty(),
            byosSyncEnabled = prefs[Keys.BYOS_SYNC_ENABLED] ?: false,
            byosPeriodicIntervalHours = (prefs[Keys.BYOS_PERIODIC_INTERVAL_HOURS] ?: 6).coerceIn(1, 168),
            byosWifiOnly = prefs[Keys.BYOS_WIFI_ONLY] ?: true,
        )
    }

    override suspend fun setAppLanguage(language: AppLanguage) = edit { it[Keys.APP_LANGUAGE] = language.name }

    override suspend fun setAppThemeMode(mode: AppThemeMode) = edit { it[Keys.APP_THEME_MODE] = mode.name }

    suspend fun setGlobalAppearanceId(id: String) = edit { it[Keys.GLOBAL_APPEARANCE_ID] = id }

    override suspend fun setAutoNightAppearanceId(appearanceId: String?) = edit {
        if (appearanceId.isNullOrBlank()) {
            it.remove(Keys.AUTO_NIGHT_APPEARANCE_ID)
        } else {
            it[Keys.AUTO_NIGHT_APPEARANCE_ID] = appearanceId
        }
    }

    override suspend fun setReaderLayoutMode(mode: ReaderLayoutMode) = edit {
        it[Keys.READER_LAYOUT_MODE] = mode.name
    }

    override suspend fun setLockHorizontalPan(locked: Boolean) = edit {
        it[Keys.LOCK_HORIZONTAL_PAN] = locked
    }

    override suspend fun setReadingRulerEnabled(enabled: Boolean) = edit {
        it[Keys.READING_RULER_ENABLED] = enabled
    }

    override suspend fun setReadingRulerHeightDp(heightDp: Float) = edit {
        it[Keys.READING_RULER_HEIGHT_DP] = heightDp.coerceIn(40f, 180f)
    }

    override suspend fun setReadingRulerDimAlpha(alpha: Float) = edit {
        it[Keys.READING_RULER_DIM_ALPHA] = alpha.coerceIn(0.10f, 0.70f)
    }

    override suspend fun setReadingRulerFollowHover(follow: Boolean) = edit {
        it[Keys.READING_RULER_FOLLOW_HOVER] = follow
    }

    override suspend fun setReadingRulerAutoScroll(enabled: Boolean) = edit {
        it[Keys.READING_RULER_AUTO_SCROLL] = enabled
    }

    override suspend fun setTtsSpeechRate(rate: Float) = edit {
        it[Keys.TTS_SPEECH_RATE] = rate.coerceIn(0.5f, 2.0f)
    }

    override suspend fun setTtsPreferredVoice(languageTag: String, voiceId: String?) = edit {
        val lang = Locale.forLanguageTag(languageTag).language.lowercase(Locale.ROOT)
        val key = when {
            lang.startsWith("tr") -> Keys.TTS_PREFERRED_VOICE_TR
            else -> Keys.TTS_PREFERRED_VOICE_EN
        }
        if (voiceId.isNullOrBlank()) {
            it.remove(key)
        } else {
            it[key] = voiceId
        }
    }

    override suspend fun setSPenButtonAction(action: SPenButtonAction) = edit {
        it[Keys.SPEN_BUTTON_ACTION] = action.name
    }

    override suspend fun setSPenAirActionsEnabled(enabled: Boolean) = edit {
        it[Keys.SPEN_AIR_ACTIONS_ENABLED] = enabled
    }

    override suspend fun setHoverButtonScrollMode(mode: HoverButtonScrollMode) = edit {
        it[Keys.HOVER_BUTTON_SCROLL_MODE] = mode.name
    }

    override suspend fun setHoverButtonScrollStepFraction(fraction: Float) = edit {
        it[Keys.HOVER_BUTTON_SCROLL_STEP_FRACTION] = fraction.coerceIn(0.20f, 0.90f)
    }

    override suspend fun setHoverButtonScrollSpeed(speed: Float) = edit {
        it[Keys.HOVER_BUTTON_SCROLL_SPEED] = speed.coerceIn(0.3f, 2.0f)
    }

    override suspend fun setHoverButtonMiddleZoneBehavior(behavior: HoverMiddleZoneBehavior) = edit {
        it[Keys.HOVER_BUTTON_MIDDLE_ZONE] = behavior.name
    }

    override suspend fun setHoldToSnapEnabled(enabled: Boolean) = edit {
        it[Keys.HOLD_TO_SNAP_ENABLED] = enabled
    }

    override suspend fun setStraightHighlighterEnabled(enabled: Boolean) = edit {
        it[Keys.STRAIGHT_HIGHLIGHTER_ENABLED] = enabled
    }

    override suspend fun setEraserPartialMode(partial: Boolean) = edit {
        it[Keys.ERASER_PARTIAL_MODE] = partial
    }

    override suspend fun setEraserHighlighterOnly(highlighterOnly: Boolean) = edit {
        it[Keys.ERASER_HIGHLIGHTER_ONLY] = highlighterOnly
    }

    override suspend fun setEraserDiameterDp(diameterDp: Float) = edit {
        it[Keys.ERASER_DIAMETER_DP] = diameterDp.coerceIn(8f, 48f)
    }

    override suspend fun setDocumentExtendedMargin(documentId: String, pref: ExtendedMarginPref) = edit { prefs ->
        val current = decodeExtendedMargins(prefs[Keys.DOCUMENT_EXTENDED_MARGINS_JSON]).toMutableMap()
        if (!pref.isEnabled) {
            current.remove(documentId)
        } else {
            current[documentId] = pref
        }
        if (current.isEmpty()) {
            prefs.remove(Keys.DOCUMENT_EXTENDED_MARGINS_JSON)
        } else {
            prefs[Keys.DOCUMENT_EXTENDED_MARGINS_JSON] = json.encodeToString(current)
        }
    }

    suspend fun setLibrarySort(sort: LibrarySort) = edit { it[Keys.LIBRARY_SORT] = sort.name }

    override suspend fun setHoverPreviewEnabled(enabled: Boolean) = edit { it[Keys.HOVER_PREVIEW_ENABLED] = enabled }

    suspend fun setCopyImportedDocuments(copy: Boolean) = edit { it[Keys.COPY_IMPORTED_DOCUMENTS] = copy }

    override suspend fun setDirectFsrsCardOnWordSave(enabled: Boolean) =
        edit { it[Keys.DIRECT_FSRS_CARD_ON_WORD_SAVE] = enabled }

    override suspend fun setOcrScript(script: String) =
        edit { it[Keys.OCR_SCRIPT] = script.trim().uppercase(Locale.ROOT).ifEmpty { "LATIN" } }

    override suspend fun setPdfViewOcrEnabled(enabled: Boolean) =
        edit { it[Keys.PDF_VIEW_OCR_ENABLED] = enabled }

    override suspend fun setSyncDeviceId(deviceId: String) =
        edit { it[Keys.SYNC_DEVICE_ID] = deviceId.trim() }

    override suspend fun setByosSyncEnabled(enabled: Boolean) =
        edit { it[Keys.BYOS_SYNC_ENABLED] = enabled }

    override suspend fun setByosPeriodicIntervalHours(hours: Int) =
        edit { it[Keys.BYOS_PERIODIC_INTERVAL_HOURS] = hours.coerceIn(1, 168) }

    override suspend fun setByosWifiOnly(wifiOnly: Boolean) =
        edit { it[Keys.BYOS_WIFI_ONLY] = wifiOnly }

    override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) {
        context.lexpiraDataStore.edit { prefs ->
            val current = readAiPreferences(prefs)
            val updated = transform(current)
            prefs[Keys.AI_PROVIDER_ID] = updated.providerId
            if (updated.modelId == null) prefs.remove(Keys.AI_MODEL_ID) else prefs[Keys.AI_MODEL_ID] = updated.modelId
            prefs[Keys.AI_CLOUD_PROCESSING_ENABLED] = updated.cloudProcessingEnabled
            prefs[Keys.AI_SEND_SELECTED_TEXT_ONLY] = updated.sendSelectedTextOnly
            prefs[Keys.AI_SHOW_DATA_PREVIEW] = updated.showDataPreview
            prefs[Keys.AI_REMEMBER_CONSENT] = updated.rememberConsent
            prefs[Keys.AI_REQUEST_TIMEOUT_MS] = updated.requestTimeoutMs
            prefs[Keys.AI_MAX_OUTPUT_TOKENS] = updated.maxOutputTokens
            if (updated.responseLanguage == null) {
                prefs.remove(Keys.AI_RESPONSE_LANGUAGE)
            } else {
                prefs[Keys.AI_RESPONSE_LANGUAGE] = updated.responseLanguage
            }
            if (updated.translationTargetLanguage == null) {
                prefs.remove(Keys.AI_TRANSLATION_TARGET_LANGUAGE)
            } else {
                prefs[Keys.AI_TRANSLATION_TARGET_LANGUAGE] = updated.translationTargetLanguage
            }
            prefs[Keys.AI_WEB_SEARCH_TRANSLATION] = updated.webSearchForTranslation
            prefs[Keys.AI_CONTEXT_LENGTH_CHARS] = updated.contextLengthChars
            if (updated.customProviders.isEmpty()) {
                prefs.remove(Keys.AI_CUSTOM_PROVIDERS_JSON)
            } else {
                prefs[Keys.AI_CUSTOM_PROVIDERS_JSON] = json.encodeToString(updated.customProviders)
            }
            if (updated.providerModels.isEmpty()) {
                prefs.remove(Keys.AI_PROVIDER_MODELS_JSON)
            } else {
                prefs[Keys.AI_PROVIDER_MODELS_JSON] = json.encodeToString(updated.providerModels)
            }
            prefs[Keys.AI_FALLBACK_POLICY] = updated.fallbackPolicy.name
            if (updated.approvedFallbackProviderIds.isEmpty()) {
                prefs.remove(Keys.AI_APPROVED_FALLBACK_IDS_JSON)
            } else {
                prefs[Keys.AI_APPROVED_FALLBACK_IDS_JSON] = json.encodeToString(updated.approvedFallbackProviderIds.toList())
            }
            if (updated.taskRoutes.isEmpty()) {
                prefs.remove(Keys.AI_TASK_ROUTES_JSON)
            } else {
                prefs[Keys.AI_TASK_ROUTES_JSON] = json.encodeToString(updated.taskRoutes)
            }
            if (updated.confirmedCapabilities.isEmpty()) {
                prefs.remove(Keys.AI_CONFIRMED_CAPABILITIES_JSON)
            } else {
                prefs[Keys.AI_CONFIRMED_CAPABILITIES_JSON] = json.encodeToString(
                    updated.confirmedCapabilities.mapValues { (_, set) -> set.toList() },
                )
            }
            prefs[Keys.AI_ALLOW_REMOTE_BULK_EMBEDDING] = updated.allowRemoteBulkEmbedding
            if (updated.dailyTokenBudget == null) {
                prefs.remove(Keys.AI_DAILY_TOKEN_BUDGET)
            } else {
                prefs[Keys.AI_DAILY_TOKEN_BUDGET] = updated.dailyTokenBudget
            }
        }
    }

    private fun readAiPreferences(prefs: Preferences): AiPreferences = AiPreferences(
        providerId = prefs[Keys.AI_PROVIDER_ID] ?: AiPreferences.PROVIDER_DISABLED,
        modelId = normalizeModelId(prefs[Keys.AI_MODEL_ID]),
        cloudProcessingEnabled = prefs[Keys.AI_CLOUD_PROCESSING_ENABLED] ?: false,
        sendSelectedTextOnly = prefs[Keys.AI_SEND_SELECTED_TEXT_ONLY] ?: true,
        showDataPreview = prefs[Keys.AI_SHOW_DATA_PREVIEW] ?: true,
        rememberConsent = prefs[Keys.AI_REMEMBER_CONSENT] ?: false,
        requestTimeoutMs = prefs[Keys.AI_REQUEST_TIMEOUT_MS] ?: 60_000L,
        maxOutputTokens = prefs[Keys.AI_MAX_OUTPUT_TOKENS] ?: 1024,
        responseLanguage = prefs[Keys.AI_RESPONSE_LANGUAGE],
        translationTargetLanguage = prefs[Keys.AI_TRANSLATION_TARGET_LANGUAGE],
        webSearchForTranslation = prefs[Keys.AI_WEB_SEARCH_TRANSLATION] ?: false,
        contextLengthChars = prefs[Keys.AI_CONTEXT_LENGTH_CHARS] ?: 600,
        customProviders = decodeCustomProviders(prefs[Keys.AI_CUSTOM_PROVIDERS_JSON]),
        providerModels = decodeProviderModels(prefs[Keys.AI_PROVIDER_MODELS_JSON]),
        fallbackPolicy = prefs[Keys.AI_FALLBACK_POLICY]?.let {
            runCatching { AiFallbackPolicy.valueOf(it) }.getOrNull()
        } ?: AiFallbackPolicy.DISABLED,
        approvedFallbackProviderIds = decodeStringSet(prefs[Keys.AI_APPROVED_FALLBACK_IDS_JSON]),
        taskRoutes = decodeTaskRoutes(prefs[Keys.AI_TASK_ROUTES_JSON]),
        confirmedCapabilities = decodeConfirmedCapabilities(prefs[Keys.AI_CONFIRMED_CAPABILITIES_JSON]),
        allowRemoteBulkEmbedding = prefs[Keys.AI_ALLOW_REMOTE_BULK_EMBEDDING] ?: false,
        dailyTokenBudget = prefs[Keys.AI_DAILY_TOKEN_BUDGET]?.takeIf { it > 0 },
    )

    private fun decodeStringSet(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return runCatching { json.decodeFromString<List<String>>(raw).toSet() }
            .getOrDefault(emptySet())
    }

    private fun decodeTaskRoutes(raw: String?): Map<String, AiTaskRoutePref> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString<Map<String, AiTaskRoutePref>>(raw) }
            .getOrDefault(emptyMap())
    }

    private fun decodeConfirmedCapabilities(raw: String?): Map<String, Set<String>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, List<String>>>(raw).mapValues { (_, list) -> list.toSet() }
        }.getOrDefault(emptyMap())
    }

    private fun decodeCustomProviders(raw: String?): List<AiProviderProfile> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<AiProviderProfile>>(raw) }
            .getOrDefault(emptyList())
    }

    private fun decodeProviderModels(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }
            .getOrDefault(emptyMap())
    }

    private fun decodeExtendedMargins(raw: String?): Map<String, ExtendedMarginPref> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString<Map<String, ExtendedMarginPref>>(raw) }
            .getOrDefault(emptyMap())
    }

    private fun normalizeModelId(id: String?): String? {
        val trimmed = id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (trimmed.lowercase() in RETIRED_MODEL_IDS) null else trimmed
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.lexpiraDataStore.edit { block(it) }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val RETIRED_MODEL_IDS = setOf(
            "mimo-v2.6-pro",
            "xiaomi/mimo-v2.6-pro",
            "deepseek-v4-flash",
            "deepseek-ai/deepseek-v4-flash",
        )
    }
}
