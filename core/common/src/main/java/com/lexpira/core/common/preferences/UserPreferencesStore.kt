package com.lexpira.core.common.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.lexpiraDataStore: DataStore<Preferences> by preferencesDataStore(name = "lexpira_prefs")

/**
 * DataStore-backed store for non-secret preferences. Writes are atomic and the whole
 * preference set is exposed as a single [Flow] of [UserPreferences].
 */
class UserPreferencesStore(private val context: Context) : UserPreferenceSource {

    private object Keys {
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val GLOBAL_APPEARANCE_ID = stringPreferencesKey("global_appearance_id")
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
        )
    }

    override suspend fun setAppLanguage(language: AppLanguage) = edit { it[Keys.APP_LANGUAGE] = language.name }

    suspend fun setGlobalAppearanceId(id: String) = edit { it[Keys.GLOBAL_APPEARANCE_ID] = id }

    suspend fun setLibrarySort(sort: LibrarySort) = edit { it[Keys.LIBRARY_SORT] = sort.name }

    override suspend fun setHoverPreviewEnabled(enabled: Boolean) = edit { it[Keys.HOVER_PREVIEW_ENABLED] = enabled }

    suspend fun setCopyImportedDocuments(copy: Boolean) = edit { it[Keys.COPY_IMPORTED_DOCUMENTS] = copy }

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
    )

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