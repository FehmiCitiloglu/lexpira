package com.lexpira.feature.aisettings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.AIRequestType
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ModelVerificationStatus
import com.lexpira.core.ai.api.NoAiProvider
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.ai.domain.AiResponseCache
import com.lexpira.core.ai.domain.AiUsageRecorder
import com.lexpira.core.ai.domain.DefaultAIProviderRegistry
import com.lexpira.core.ai.domain.RequestHasher
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.AiAuthScheme
import com.lexpira.core.common.preferences.AiFallbackPolicy
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AiProviderPresetTemplate
import com.lexpira.core.common.preferences.AiProviderPresets
import com.lexpira.core.common.preferences.AiProviderProfile
import com.lexpira.core.common.preferences.AiProviderProtocol
import com.lexpira.core.common.preferences.AiTaskRoutePref
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.common.preferences.EndpointDiagnostic
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.security.CredentialStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Rich metadata for a selectable AI provider entry displayed on the AI Settings screen.
 */
data class ProviderOptionUi(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val isOffline: Boolean = false,
    val isBuiltInEvren: Boolean = false,
    val isCustom: Boolean = false,
    val profile: AiProviderProfile? = null,
    val hasApiKey: Boolean = false,
    val requiresApiKey: Boolean = true,
    val selectedModelId: String? = null,
)

/**
 * State for the Add / Edit AI provider modal sheet or dialog.
 * API key input stays strictly ephemeral in UI state and is written only to Keystore [CredentialStore].
 */
data class ProviderEditorState(
    val editingProviderId: String? = null,
    val suggestedPresetId: String? = null,
    val displayName: String = "",
    val baseUrl: String = "https://",
    val protocol: AiProviderProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
    val authScheme: AiAuthScheme = AiAuthScheme.BEARER,
    val defaultModelId: String = "",
    val apiKeyInput: String = "",
    val apiKeyPlaceholder: String = "",
    val keyHelpUrl: String? = null,
    val hasExistingKey: Boolean = false,
    val requiresApiKey: Boolean = true,
    val supportsModelDiscovery: Boolean = true,
    val activateAfterSave: Boolean = true,
    val enableCloudAndHoverTranslation: Boolean = false,
    val allowCleartextLan: Boolean = false,
    val defaultEmbeddingModelId: String = "",
    val defaultVisionModelId: String = "",
    val keyMatchedPreset: AiProviderPresetTemplate? = null,
    val validationError: String? = null,
) {
    val isEditing: Boolean get() = editingProviderId != null
    val endpointDiagnostic: EndpointDiagnostic
        get() = AiProviderPresets.diagnoseEndpoint(baseUrl, allowCleartextLan)
}

@HiltViewModel
class AiSettingsViewModel @Inject constructor(
    private val registry: AIProviderRegistry,
    private val credentialStore: CredentialStore,
    private val preferencesStore: UserPreferenceSource,
    private val cache: AiResponseCache,
    private val usageRecorder: AiUsageRecorder,
) : ViewModel() {

    data class UiState(
        val providerId: String = AiPreferences.PROVIDER_DISABLED,
        val providerOptions: List<Pair<String, String>> = emptyList(),
        val providerCards: List<ProviderOptionUi> = emptyList(),
        val activeProviderName: String = OFFLINE_DISPLAY_NAME,
        val activeProfile: AiProviderProfile? = null,
        val isBuiltInEvren: Boolean = false,
        val activeRequiresApiKey: Boolean = true,
        val hasApiKey: Boolean = false,
        val apiKeyInput: String = "",
        val suggestedPresetForKey: AiProviderPresetTemplate? = null,
        val health: AIProviderHealth? = null,
        val terms: TermsStatus? = null,
        val termsText: String? = null,
        val models: List<AIModel> = emptyList(),
        val modelsRefreshedAt: Long? = null,
        val selectedModelId: String? = null,
        val manualModelInput: String = "",
        val requestCount: Int = 0,
        val totalTokens: Int = 0,
        val cacheEntries: Int = 0,
        val cloudEnabled: Boolean = false,
        val sendSelectedOnly: Boolean = true,
        val showDataPreview: Boolean = true,
        val rememberConsent: Boolean = false,
        val webSearchForTranslation: Boolean = false,
        val timeoutMs: Long = 60_000L,
        val maxOutputTokens: Int = 1024,
        val responseLanguage: String? = null,
        val translationTargetLanguage: String? = null,
        val contextLengthChars: Int = 600,
        val message: String? = null,
        val isBusy: Boolean = false,
        val lastTestSuccess: Boolean? = null,
        val presetCatalog: List<AiProviderPresetTemplate> = AiProviderPresets.PRESET_TEMPLATES,
        val editorState: ProviderEditorState? = null,
        val fallbackPolicy: AiFallbackPolicy = AiFallbackPolicy.DISABLED,
        val approvedFallbackProviderIds: Set<String> = emptySet(),
        val taskRoutes: Map<String, AiTaskRoutePref> = emptyMap(),
        val allowRemoteBulkEmbedding: Boolean = false,
        val confirmedCapabilities: Map<String, Set<String>> = emptyMap(),
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            reloadUiState(clearStatus = false)
            preferencesStore.preferences
                .map { it.appLanguage }
                .distinctUntilChanged()
                .drop(1)
                .collect { reloadUiState(clearStatus = false) }
        }
    }

    // ---- provider & credentials ------------------------------------------------

    fun setProvider(providerId: String) {
        viewModelScope.launch {
            preferencesStore.updateAi { prefs ->
                val targetModel = prefs.providerModels[providerId]
                    ?: if (prefs.providerId == providerId) prefs.modelId else null
                prefs.copy(
                    providerId = providerId,
                    modelId = targetModel,
                )
            }
            reloadUiState(clearStatus = true)
        }
    }

    fun setApiKeyInput(value: String) {
        val suggestion = AiProviderPresets.suggestTemplateForApiKey(value)
            ?.takeIf { it.id != _uiState.value.providerId }
        _uiState.value = _uiState.value.copy(
            apiKeyInput = value,
            suggestedPresetForKey = suggestion,
        )
    }

    /** Applies a key-prefix preset suggestion, keeping the already-typed key intact for convenience. */
    fun openSuggestedPresetEditor() {
        val suggested = _uiState.value.suggestedPresetForKey ?: return
        val typedKey = _uiState.value.apiKeyInput.trim()
        openPresetEditor(template = suggested, prefillApiKey = typedKey)
    }

    /** Persists the key through the Keystore-backed store. The key is never logged. */
    fun saveApiKey() {
        val state = _uiState.value
        val key = state.apiKeyInput.trim()
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            if (key.isEmpty()) {
                _uiState.value = state.copy(message = strings.aiSettings.msgEnterApiKeyFirst)
                return@launch
            }
            when (val saved = credentialStore.saveApiKey(state.providerId, key)) {
                is AppResult.Ok -> {
                    reloadUiState(clearStatus = false)
                    _uiState.value = _uiState.value.copy(
                        apiKeyInput = "",
                        suggestedPresetForKey = null,
                        message = strings.aiSettings.msgApiKeySavedEncrypted,
                    )
                }
                is AppResult.Err -> _uiState.value = _uiState.value.copy(
                    message = saved.error.toUserMessage(state.activeProviderName, strings),
                )
            }
        }
    }

    fun removeApiKey() {
        val state = _uiState.value
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            credentialStore.deleteApiKey(state.providerId)
            reloadUiState(clearStatus = false)
            _uiState.value = _uiState.value.copy(
                apiKeyInput = "",
                health = null,
                lastTestSuccess = null,
                message = strings.aiSettings.msgApiKeyRemoved,
            )
        }
    }

    fun validateConnection() {
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            val prefs = preferencesStore.preferences.first().ai
            syncRegistry(prefs.customProviders)
            val state = _uiState.value
            val provider = registry.provider(state.providerId)
            if (provider == null || provider is NoAiProvider) {
                _uiState.value = state.copy(message = strings.aiSettings.msgSelectProviderFirst)
                return@launch
            }
            _uiState.value = state.copy(
                isBusy = true,
                lastTestSuccess = null,
                message = strings.aiSettings.msgCheckingConnection(provider.displayName),
            )
            val cachedBefore = provider.modelDiscovery.cached()?.refreshedAtMillis
            val health = provider.health()
            val terms = if (
                provider.providerId == EVREN_PROVIDER_ID &&
                (health.state == ProviderState.READY || health.state == ProviderState.NEEDS_TERMS_ACCEPTANCE)
            ) {
                (provider.termsStatus() as? AppResult.Ok)?.value
            } else {
                null
            }
            val cachedAfterHealth = provider.modelDiscovery.cached()
            val refreshedModels = if (health.state == ProviderState.READY) {
                // Avoid duplicate GET /models when provider.health() already refreshed discovery cache.
                if (cachedAfterHealth != null && cachedAfterHealth.refreshedAtMillis != cachedBefore) {
                    cachedAfterHealth
                } else {
                    (provider.modelDiscovery.refresh() as? AppResult.Ok)?.value ?: cachedAfterHealth
                }
            } else {
                null
            }
            _uiState.value = _uiState.value.copy(
                isBusy = false,
                health = health,
                terms = terms ?: _uiState.value.terms,
                models = mergeConfirmedCapabilities(
                    models = refreshedModels?.models ?: _uiState.value.models,
                    providerId = provider.providerId,
                    confirmed = prefs.confirmedCapabilities,
                ),
                modelsRefreshedAt = refreshedModels?.refreshedAtMillis ?: _uiState.value.modelsRefreshedAt,
                lastTestSuccess = health.state == ProviderState.READY,
                message = when (health.state) {
                    ProviderState.READY -> buildString {
                        append(strings.aiSettings.msgConnectionVerified(provider.displayName))
                        if (terms != null && !terms.accepted) {
                            append(strings.aiSettings.msgVerifiedTermsSuffix)
                        } else if (!_uiState.value.cloudEnabled) {
                            append(strings.aiSettings.msgVerifiedEnableCloudSuffix)
                        }
                    }
                    ProviderState.NOT_CONFIGURED -> strings.aiSettings.msgNoApiKeyConfigured(provider.displayName)
                    ProviderState.UNAUTHENTICATED -> health.detail ?: strings.aiSettings.msgApiKeyRejected
                    ProviderState.NEEDS_TERMS_ACCEPTANCE -> strings.aiSettings.msgTermsAcceptanceNeeded
                    ProviderState.UNAVAILABLE -> health.detail ?: strings.aiSettings.msgProviderUnavailable(provider.displayName)
                    ProviderState.DISABLED -> strings.aiSettings.msgProviderDisabled
                },
            )
        }
    }

    fun testChatCompletion() {
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            val prefs = preferencesStore.preferences.first().ai
            syncRegistry(prefs.customProviders)
            val state = _uiState.value
            val provider = registry.provider(state.providerId)
            if (provider == null || provider is NoAiProvider) {
                _uiState.value = state.copy(message = strings.aiSettings.msgSelectProviderFirst)
                return@launch
            }
            val testModel = state.selectedModelId
            val displayModel = testModel ?: state.activeProfile?.defaultModelId ?: "auto"
            _uiState.value = state.copy(
                isBusy = true,
                lastTestSuccess = null,
                message = strings.aiSettings.msgTestingConnection(provider.displayName, displayModel),
            )
            val reqHash = RequestHasher.hash(
                "settings-probe",
                provider.providerId,
                testModel,
                System.currentTimeMillis().toString(),
            )
            val res = provider.complete(
                AIInferenceRequest(
                    requestType = AIRequestType.GENERIC_CHAT,
                    providerId = provider.providerId,
                    modelId = testModel,
                    systemPrompt = "Reply briefly with OK.",
                    userContent = "Say OK.",
                    maxOutputTokens = maxOf(state.maxOutputTokens, 512),
                    requestHash = reqHash,
                    contextHash = reqHash,
                ),
            )
            when (res) {
                is AppResult.Ok -> {
                    val confirmedModelId = res.value.modelId.ifBlank { displayModel }
                    recordConfirmedCapabilities(
                        providerId = provider.providerId,
                        modelId = confirmedModelId,
                        capabilities = setOf(AICapability.TEXT_GENERATION, AICapability.CONTEXT_EXPLANATION),
                    )
                    val updatedConfirmed = preferencesStore.preferences.first().ai.confirmedCapabilities
                    _uiState.value = _uiState.value.copy(
                        isBusy = false,
                        lastTestSuccess = true,
                        confirmedCapabilities = updatedConfirmed,
                        models = mergeConfirmedCapabilities(_uiState.value.models, provider.providerId, updatedConfirmed),
                        message = strings.aiSettings.msgTestSuccess(
                            res.value.modelId,
                            res.value.latencyMillis,
                            res.value.text.take(80),
                        ),
                    )
                }
                is AppResult.Err -> _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    lastTestSuccess = false,
                    message = res.error.toUserMessage(provider.displayName, strings),
                )
            }
        }
    }

    // ---- custom & preset providers ---------------------------------------------

    /**
     * Opens the Add / Edit dialog prefilled from a preset catalog template.
     * If a profile with [AiProviderPresetTemplate.id] already exists, opens it for editing instead
     * (unless explicitly starting from [AiProviderPresets.CUSTOM_OPENAI_TEMPLATE]).
     */
    fun openPresetEditor(
        template: AiProviderPresetTemplate,
        prefillApiKey: String = "",
    ) {
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            val prefs = preferencesStore.preferences.first().ai
            val existing = if (template.id != AiProviderPresets.CUSTOM_OPENAI_TEMPLATE.id) {
                prefs.customProviders.firstOrNull { it.id == template.id }
            } else {
                null
            }
            if (existing != null) {
                openEditProviderEditor(existing, prefillApiKey)
            } else {
                _uiState.value = _uiState.value.copy(
                    editorState = ProviderEditorState(
                        editingProviderId = null,
                        suggestedPresetId = template.id,
                        displayName = if (template.id == AiProviderPresets.CUSTOM_OPENAI_TEMPLATE.id) {
                            ""
                        } else {
                            template.displayName
                        },
                        baseUrl = template.baseUrl,
                        protocol = template.protocol,
                        authScheme = template.authScheme,
                        defaultModelId = template.defaultModelId.orEmpty(),
                        apiKeyInput = prefillApiKey,
                        apiKeyPlaceholder = strings.aiPresetKeyPlaceholder(template.id, template.apiKeyPlaceholder),
                        keyHelpUrl = template.keyHelpUrl,
                        hasExistingKey = false,
                        requiresApiKey = template.requiresApiKey,
                        supportsModelDiscovery = template.supportsModelDiscovery,
                        activateAfterSave = true,
                        keyMatchedPreset = null,
                        validationError = null,
                    ),
                )
            }
        }
    }

    fun openCustomProviderEditor() {
        openPresetEditor(AiProviderPresets.CUSTOM_OPENAI_TEMPLATE)
    }

    fun openEditProviderEditor(
        profile: AiProviderProfile,
        prefillApiKey: String = "",
    ) {
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            val template = AiProviderPresets.findTemplate(profile.id)
            val hasKey = credentialStore.hasApiKey(profile.id)
            _uiState.value = _uiState.value.copy(
                editorState = ProviderEditorState(
                    editingProviderId = profile.id,
                    suggestedPresetId = template?.id,
                    displayName = profile.displayName,
                    baseUrl = profile.baseUrl,
                    protocol = profile.protocol,
                    authScheme = profile.authScheme,
                    defaultModelId = profile.defaultModelId.orEmpty(),
                    apiKeyInput = prefillApiKey,
                    apiKeyPlaceholder = template?.let {
                        strings.aiPresetKeyPlaceholder(it.id, it.apiKeyPlaceholder)
                    } ?: strings.aiSettings.presetCustomPlaceholder,
                    keyHelpUrl = template?.keyHelpUrl,
                    hasExistingKey = hasKey,
                    requiresApiKey = profile.requiresApiKey,
                    supportsModelDiscovery = profile.supportsModelDiscovery,
                    activateAfterSave = true,
                    allowCleartextLan = profile.allowCleartextLan,
                    defaultEmbeddingModelId = profile.defaultEmbeddingModelId.orEmpty(),
                    defaultVisionModelId = profile.defaultVisionModelId.orEmpty(),
                    keyMatchedPreset = null,
                    validationError = null,
                ),
            )
        }
    }

    fun dismissProviderEditor() {
        _uiState.value = _uiState.value.copy(editorState = null)
    }

    fun updateEditorDraft(transform: (ProviderEditorState) -> ProviderEditorState) {
        val current = _uiState.value.editorState ?: return
        val updated = transform(current).copy(validationError = null)
        val detectedPreset = AiProviderPresets.suggestTemplateForApiKey(updated.apiKeyInput)
            ?.takeIf { !updated.isEditing && it.baseUrl != updated.baseUrl.trim().trimEnd('/') }
        _uiState.value = _uiState.value.copy(
            editorState = updated.copy(keyMatchedPreset = detectedPreset),
        )
    }

    fun applyDetectedPresetInEditor() {
        val current = _uiState.value.editorState ?: return
        val detected = current.keyMatchedPreset ?: return
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            _uiState.value = _uiState.value.copy(
                editorState = current.copy(
                    suggestedPresetId = detected.id,
                    displayName = detected.displayName,
                    baseUrl = detected.baseUrl,
                    protocol = detected.protocol,
                    authScheme = detected.authScheme,
                    defaultModelId = detected.defaultModelId.orEmpty(),
                    apiKeyPlaceholder = strings.aiPresetKeyPlaceholder(detected.id, detected.apiKeyPlaceholder),
                    keyHelpUrl = detected.keyHelpUrl,
                    requiresApiKey = detected.requiresApiKey,
                    supportsModelDiscovery = detected.supportsModelDiscovery,
                    keyMatchedPreset = null,
                    validationError = null,
                ),
            )
        }
    }

    /**
     * Validates and persists the provider currently held in [UiState.editorState].
     * Any entered API key is written exclusively to Keystore [CredentialStore] and never stored
     * inside [AiProviderProfile] or [UserPreferences].
     */
    fun submitProviderEditor() {
        val editor = _uiState.value.editorState ?: return
        val cleanName = editor.displayName.trim()
        val validatedUrl = AiProviderPresets.validateEndpointUrl(
            rawUrl = editor.baseUrl,
            allowPrivateLanHttp = editor.allowCleartextLan,
        )
        val cleanDefaultModel = editor.defaultModelId.trim().ifEmpty { null }
        val cleanEmbeddingModel = editor.defaultEmbeddingModelId.trim().ifEmpty { null }
        val cleanVisionModel = editor.defaultVisionModelId.trim().ifEmpty { null }
        val cleanKey = editor.apiKeyInput.trim()

        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            if (cleanName.isEmpty()) {
                _uiState.value = _uiState.value.copy(
                    editorState = editor.copy(validationError = strings.aiSettings.msgProviderNameRequired),
                )
                return@launch
            }
            if (validatedUrl == null) {
                _uiState.value = _uiState.value.copy(
                    editorState = editor.copy(
                        validationError = strings.aiSettings.msgInvalidBaseUrl,
                    ),
                )
                return@launch
            }

            val prefs = preferencesStore.preferences.first().ai
            val existingIds = prefs.customProviders.map { it.id }.toSet() + setOf(
                AiPreferences.PROVIDER_DISABLED,
                EVREN_PROVIDER_ID,
            )
            val targetId = editor.editingProviderId ?: run {
                val presetId = editor.suggestedPresetId
                    ?.takeIf { it != AiProviderPresets.CUSTOM_OPENAI_TEMPLATE.id }
                if (presetId != null && presetId !in existingIds) {
                    presetId
                } else {
                    AiProviderPresets.generateCustomId(cleanName, existingIds)
                }
            }

            if (cleanKey.isNotEmpty()) {
                when (val saved = credentialStore.saveApiKey(targetId, cleanKey)) {
                    is AppResult.Err -> {
                        _uiState.value = _uiState.value.copy(
                            editorState = editor.copy(validationError = saved.error.toUserMessage(cleanName, strings)),
                        )
                        return@launch
                    }
                    is AppResult.Ok -> Unit
                }
            }

            val profile = AiProviderProfile(
                id = targetId,
                displayName = cleanName,
                baseUrl = validatedUrl,
                protocol = editor.protocol,
                authScheme = editor.authScheme,
                defaultModelId = cleanDefaultModel,
                supportsModelDiscovery = editor.supportsModelDiscovery,
                requiresApiKey = editor.requiresApiKey && editor.authScheme != AiAuthScheme.NONE,
                isBuiltInPreset = AiProviderPresets.findTemplate(targetId) != null,
                definitionId = editor.suggestedPresetId ?: editor.protocol.name.lowercase(),
                isLocalNetwork = editor.allowCleartextLan ||
                    editor.protocol == AiProviderProtocol.OLLAMA_NATIVE ||
                    editor.protocol == AiProviderProtocol.LM_STUDIO,
                allowCleartextLan = editor.allowCleartextLan,
                defaultEmbeddingModelId = cleanEmbeddingModel,
                defaultVisionModelId = cleanVisionModel,
            )

            val profileHasCredentials = !profile.requiresApiKey ||
                cleanKey.isNotEmpty() ||
                credentialStore.hasApiKey(targetId)

            preferencesStore.updateAi { current ->
                val withoutTarget = current.customProviders.filterNot { it.id == targetId }
                val updatedProfiles = withoutTarget + profile
                val updatedModels = current.providerModels.toMutableMap()
                if (targetId !in updatedModels && cleanDefaultModel != null) {
                    updatedModels[targetId] = cleanDefaultModel
                }
                val nextProviderId = if (editor.activateAfterSave) targetId else current.providerId
                val nextModelId = if (editor.activateAfterSave) updatedModels[targetId] else current.modelId
                val autoEnableCloud = editor.activateAfterSave &&
                    editor.enableCloudAndHoverTranslation &&
                    profileHasCredentials
                current.copy(
                    providerId = nextProviderId,
                    modelId = nextModelId,
                    customProviders = updatedProfiles,
                    providerModels = updatedModels,
                    cloudProcessingEnabled = if (autoEnableCloud) true else current.cloudProcessingEnabled,
                )
            }

            reloadUiState(clearStatus = false)
            _uiState.value = _uiState.value.copy(
                editorState = null,
                apiKeyInput = "",
                suggestedPresetForKey = null,
                health = null,
                lastTestSuccess = null,
                message = strings.aiSettings.msgProviderSaved(
                    cleanName,
                    editor.activateAfterSave,
                    cleanKey.isNotEmpty(),
                ),
            )
        }
    }

    /**
     * Deletes a user-added or preset provider configuration along with its Keystore API key.
     */
    fun deleteCustomProvider(providerId: String) {
        if (providerId == AiPreferences.PROVIDER_DISABLED || providerId == EVREN_PROVIDER_ID) return
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            credentialStore.deleteApiKey(providerId)
            preferencesStore.updateAi { current ->
                val remaining = current.customProviders.filterNot { it.id == providerId }
                val updatedModels = current.providerModels - providerId
                val nextProviderId = if (current.providerId == providerId) {
                    EVREN_PROVIDER_ID
                } else {
                    current.providerId
                }
                val nextModelId = if (current.providerId == providerId) {
                    updatedModels[nextProviderId]
                } else {
                    current.modelId
                }
                current.copy(
                    providerId = nextProviderId,
                    modelId = nextModelId,
                    customProviders = remaining,
                    providerModels = updatedModels,
                )
            }
            reloadUiState(clearStatus = false)
            _uiState.value = _uiState.value.copy(
                editorState = null,
                health = null,
                lastTestSuccess = null,
                message = strings.aiSettings.msgProviderAndKeyRemoved,
            )
        }
    }

    // ---- models -----------------------------------------------------------------

    fun refreshModels() {
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            val prefs = preferencesStore.preferences.first().ai
            syncRegistry(prefs.customProviders)
            val provider = registry.provider(_uiState.value.providerId)
            if (provider == null || provider is NoAiProvider) return@launch
            _uiState.value = _uiState.value.copy(
                isBusy = true,
                message = strings.aiSettings.msgRefreshingModels(provider.displayName),
            )
            when (val result = provider.modelDiscovery.refresh()) {
                is AppResult.Ok -> _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    models = result.value.models,
                    modelsRefreshedAt = result.value.refreshedAtMillis,
                    message = strings.aiSettings.msgModelsListed(result.value.models.size),
                )
                is AppResult.Err -> _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    message = result.error.toUserMessage(provider.displayName, strings),
                )
            }
        }
    }

    fun setManualModelInput(value: String) {
        _uiState.value = _uiState.value.copy(manualModelInput = value)
    }

    fun applyManualModelId() {
        val clean = _uiState.value.manualModelInput.trim().ifEmpty { null }
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            _uiState.value = _uiState.value.copy(
                message = clean?.let { strings.aiSettings.msgModelSelected(it) } ?: strings.aiSettings.msgModelAuto,
            )
        }
        selectModel(clean)
    }

    /** null = auto routing mode (uses provider default or capability routing). */
    fun selectModel(modelId: String?) {
        val clean = modelId?.trim()?.ifEmpty { null }
        viewModelScope.launch {
            preferencesStore.updateAi { current ->
                val updatedMap = current.providerModels.toMutableMap()
                if (clean == null) {
                    updatedMap.remove(current.providerId)
                } else {
                    updatedMap[current.providerId] = clean
                }
                current.copy(
                    modelId = clean,
                    providerModels = updatedMap,
                )
            }
            reloadUiState(clearStatus = false)
        }
    }

    // ---- terms ------------------------------------------------------------------

    fun loadTerms() {
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            val provider = registry.provider(_uiState.value.providerId) ?: return@launch
            val status = provider.termsStatus()
            val text = provider.termsText()
            _uiState.value = _uiState.value.copy(
                terms = (status as? AppResult.Ok)?.value,
                termsText = (text as? AppResult.Ok)?.value,
                message = if (status is AppResult.Err) {
                    status.error.toUserMessage(provider.displayName, strings)
                } else {
                    null
                },
            )
        }
    }

    /** Explicit user acceptance only — never automatic. */
    fun acceptTerms() {
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            val provider = registry.provider(_uiState.value.providerId) ?: return@launch
            when (val result = provider.acceptTerms()) {
                is AppResult.Ok -> _uiState.value = _uiState.value.copy(
                    terms = result.value,
                    message = strings.aiSettings.msgTermsAccepted(result.value.version.orEmpty()),
                )
                is AppResult.Err -> _uiState.value = _uiState.value.copy(
                    message = result.error.toUserMessage(provider.displayName, strings),
                )
            }
        }
    }

    // ---- privacy & advanced ------------------------------------------------------

    fun enableCloudAndRecommendedDefaults() = updateAi { prefs ->
        prefs.copy(
            cloudProcessingEnabled = true,
            sendSelectedTextOnly = false,
            rememberConsent = true,
            requestTimeoutMs = maxOf(prefs.requestTimeoutMs, 60_000L),
            maxOutputTokens = maxOf(prefs.maxOutputTokens, 1024),
        )
    }

    fun setCloudEnabled(enabled: Boolean) = updateAi { it.copy(cloudProcessingEnabled = enabled) }
    fun setSendSelectedOnly(value: Boolean) = updateAi { it.copy(sendSelectedTextOnly = value) }
    fun setShowDataPreview(value: Boolean) = updateAi { it.copy(showDataPreview = value) }

    /** Remembered consent; revoking it also clears the local AI cache. */
    fun setRememberConsent(value: Boolean) {
        updateAi { it.copy(rememberConsent = value) }
        if (!value) {
            viewModelScope.launch {
                val strings = preferencesStore.currentStrings()
                cache.clearAll()
                _uiState.value = _uiState.value.copy(
                    cacheEntries = 0,
                    message = strings.aiSettings.msgConsentCleared,
                )
            }
        }
    }

    fun setTimeoutMs(value: Long) = updateAi { it.copy(requestTimeoutMs = value.coerceIn(5_000L, 120_000L)) }
    fun setMaxOutputTokens(value: Int) = updateAi { it.copy(maxOutputTokens = value.coerceIn(64, 4096)) }
    fun setResponseLanguage(value: String?) = updateAi { prefs ->
        val norm = com.lexpira.core.common.i18n.SupportedLanguages.normalizeTag(value)
            ?: value?.trim()?.takeIf { it.isNotEmpty() && !it.equals("auto", ignoreCase = true) }
        prefs.copy(responseLanguage = norm)
    }
    fun setTranslationTargetLanguage(value: String?) = updateAi { prefs ->
        val norm = com.lexpira.core.common.i18n.SupportedLanguages.normalizeTag(value)
            ?: value?.trim()?.takeIf { it.isNotEmpty() && !it.equals("auto", ignoreCase = true) }
        prefs.copy(translationTargetLanguage = norm)
    }
    fun setWebSearchForTranslation(value: Boolean) =
        updateAi { it.copy(webSearchForTranslation = value) }
    fun setContextLengthChars(value: Int) = updateAi { it.copy(contextLengthChars = value.coerceIn(0, 4_000)) }

    fun setFallbackPolicy(policy: AiFallbackPolicy) =
        updateAi { it.copy(fallbackPolicy = policy) }

    fun toggleApprovedFallbackProvider(providerId: String) = updateAi { current ->
        val next = current.approvedFallbackProviderIds.toMutableSet()
        if (!next.add(providerId)) next.remove(providerId)
        current.copy(approvedFallbackProviderIds = next)
    }

    fun setTaskRoute(taskType: AiTaskType, providerId: String, modelId: String?) = updateAi { current ->
        val updated = current.taskRoutes.toMutableMap()
        if (providerId == AiPreferences.PROVIDER_DISABLED) {
            updated.remove(taskType.name)
        } else {
            updated[taskType.name] = AiTaskRoutePref(
                providerId = providerId,
                modelId = modelId?.trim()?.takeIf { it.isNotEmpty() },
                enabled = true,
            )
        }
        current.copy(taskRoutes = updated)
    }

    fun clearTaskRoute(taskType: AiTaskType) = updateAi { current ->
        current.copy(taskRoutes = current.taskRoutes - taskType.name)
    }

    fun setAllowRemoteBulkEmbedding(allowed: Boolean) =
        updateAi { it.copy(allowRemoteBulkEmbedding = allowed) }

    private suspend fun recordConfirmedCapabilities(
        providerId: String,
        modelId: String,
        capabilities: Set<AICapability>,
    ) {
        val key = "$providerId::$modelId"
        preferencesStore.updateAi { current ->
            val map = current.confirmedCapabilities.toMutableMap()
            val merged = (map[key].orEmpty() + capabilities.map { it.name }).toSet()
            map[key] = merged
            current.copy(confirmedCapabilities = map)
        }
    }

    private fun mergeConfirmedCapabilities(
        models: List<AIModel>,
        providerId: String,
        confirmed: Map<String, Set<String>>,
    ): List<AIModel> {
        if (models.isEmpty() || confirmed.isEmpty()) return models
        return models.map { model ->
            val testedNames = confirmed["$providerId::${model.id}"].orEmpty()
            if (testedNames.isEmpty()) {
                model
            } else {
                val testedCaps = testedNames.mapNotNull { runCatching { AICapability.valueOf(it) }.getOrNull() }
                val existingByCap = model.capabilities.associateBy { it.capability }.toMutableMap()
                testedCaps.forEach { cap ->
                    existingByCap[cap] = CapabilityClaim(cap, CapabilityEvidence.CONFIRMED_BY_TEST)
                }
                model.copy(
                    capabilities = existingByCap.values.toList(),
                    verificationStatus = ModelVerificationStatus.VERIFIED,
                )
            }
        }
    }

    fun clearAiCache() {
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            cache.clearAll()
            _uiState.value = _uiState.value.copy(
                cacheEntries = 0,
                message = strings.aiSettings.msgCacheCleared,
            )
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    private fun updateAi(transform: (AiPreferences) -> AiPreferences) {
        viewModelScope.launch {
            preferencesStore.updateAi(transform)
            reloadUiState(clearStatus = false)
        }
    }

    private suspend fun reloadUiState(clearStatus: Boolean) {
        val allPrefs = preferencesStore.preferences.first()
        val prefs = allPrefs.ai
        val strings = AppStrings.forLanguage(allPrefs.appLanguage)
        syncRegistry(prefs.customProviders)

        val customById = prefs.customProviders.associateBy { it.id }
        val activeProfile = customById[prefs.providerId]
        val resolvedProvider = registry.provider(prefs.providerId)
        val effectiveModelId = prefs.effectiveModelIdFor(prefs.providerId)

        val providerOptions = buildList {
            add(AiPreferences.PROVIDER_DISABLED to strings.aiSettings.offlineName)
            registry.providers()
                .filter { it !is NoAiProvider }
                .forEach { add(it.providerId to it.displayName) }
        }

        val providerCards = buildList {
            add(
                ProviderOptionUi(
                    id = AiPreferences.PROVIDER_DISABLED,
                    displayName = strings.aiSettings.offlineName,
                    subtitle = strings.aiSettings.offlineSubtitle,
                    isOffline = true,
                    hasApiKey = true,
                    requiresApiKey = false,
                ),
            )
            registry.providers()
                .filter { it !is NoAiProvider }
                .forEach { provider ->
                    val custom = customById[provider.providerId]
                    val isEvren = provider.providerId == EVREN_PROVIDER_ID && custom == null
                    val requiresKey = custom?.requiresApiKey ?: true
                    add(
                        ProviderOptionUi(
                            id = provider.providerId,
                            displayName = provider.displayName,
                            subtitle = when {
                                isEvren -> strings.aiSettings.builtInEvrenSubtitle
                                custom != null -> "${custom.protocol.shortLabel(strings)} · ${custom.baseUrl}"
                                else -> strings.aiSettings.configuredProviderSubtitle
                            },
                            isOffline = false,
                            isBuiltInEvren = isEvren,
                            isCustom = custom != null,
                            profile = custom,
                            hasApiKey = credentialStore.hasApiKey(provider.providerId),
                            requiresApiKey = requiresKey,
                            selectedModelId = prefs.providerModels[provider.providerId]
                                ?: custom?.defaultModelId,
                        ),
                    )
                }
        }

        val activeName = when {
            prefs.providerId == AiPreferences.PROVIDER_DISABLED -> strings.aiSettings.offlineName
            activeProfile != null -> strings.aiProviderDisplayName(activeProfile.id, activeProfile.displayName)
            resolvedProvider != null -> resolvedProvider.displayName
            else -> prefs.providerId
        }

        val cachedModels = resolvedProvider?.modelDiscovery?.cached()
        val prev = _uiState.value
        _uiState.value = prev.copy(
            providerId = prefs.providerId,
            providerOptions = providerOptions,
            providerCards = providerCards,
            activeProviderName = activeName,
            activeProfile = activeProfile,
            isBuiltInEvren = prefs.providerId == EVREN_PROVIDER_ID && activeProfile == null,
            activeRequiresApiKey = activeProfile?.requiresApiKey ?: true,
            hasApiKey = if (prefs.providerId == AiPreferences.PROVIDER_DISABLED) {
                false
            } else {
                credentialStore.hasApiKey(prefs.providerId)
            },
            health = if (clearStatus) null else prev.health,
            terms = if (clearStatus) null else prev.terms,
            termsText = if (clearStatus) null else prev.termsText,
            lastTestSuccess = if (clearStatus) null else prev.lastTestSuccess,
            message = if (clearStatus) null else prev.message,
            models = mergeConfirmedCapabilities(
                models = cachedModels?.models.orEmpty(),
                providerId = prefs.providerId,
                confirmed = prefs.confirmedCapabilities,
            ),
            modelsRefreshedAt = cachedModels?.refreshedAtMillis,
            selectedModelId = effectiveModelId,
            manualModelInput = effectiveModelId.orEmpty(),
            cloudEnabled = prefs.cloudProcessingEnabled,
            sendSelectedOnly = prefs.sendSelectedTextOnly,
            showDataPreview = prefs.showDataPreview,
            rememberConsent = prefs.rememberConsent,
            webSearchForTranslation = prefs.webSearchForTranslation,
            timeoutMs = prefs.requestTimeoutMs,
            maxOutputTokens = prefs.maxOutputTokens,
            responseLanguage = prefs.responseLanguage,
            translationTargetLanguage = prefs.translationTargetLanguage,
            contextLengthChars = prefs.contextLengthChars,
            requestCount = usageRecorder.requestCount(),
            totalTokens = usageRecorder.totalTokens(),
            cacheEntries = cache.entryCount(),
            fallbackPolicy = prefs.fallbackPolicy,
            approvedFallbackProviderIds = prefs.approvedFallbackProviderIds,
            taskRoutes = prefs.taskRoutes,
            allowRemoteBulkEmbedding = prefs.allowRemoteBulkEmbedding,
            confirmedCapabilities = prefs.confirmedCapabilities,
        )
    }

    private fun syncRegistry(profiles: List<AiProviderProfile>) {
        (registry as? DefaultAIProviderRegistry)?.syncProfiles(profiles)
    }

    private fun AppError.toUserMessage(providerName: String, strings: AppStrings): String = when (this) {
        is AppError.Security -> message
        is AppError.NotFound -> message
        is AppError.InvalidResponse -> message
        is AppError.FeatureUnavailable -> message
        is AppError.Unknown -> message
        else -> strings.formatAiError(this, providerName)
    }

    companion object {
        const val EVREN_PROVIDER_ID = "evren"
        const val OFFLINE_DISPLAY_NAME = "Offline (AI Disabled)"
    }
}

private fun AiProviderProtocol.shortLabel(strings: AppStrings): String = when (this) {
    AiProviderProtocol.EVREN -> "EVREN"
    AiProviderProtocol.OPENAI_COMPATIBLE -> strings.aiSettings.protocolOpenAi
    AiProviderProtocol.OPENAI_RESPONSES -> "OpenAI Responses"
    AiProviderProtocol.ANTHROPIC_MESSAGES -> strings.aiSettings.protocolAnthropic
    AiProviderProtocol.GOOGLE_GEMINI_NATIVE -> "Gemini Native"
    AiProviderProtocol.OLLAMA_NATIVE -> "Ollama Native"
    AiProviderProtocol.LM_STUDIO -> "LM Studio"
}
