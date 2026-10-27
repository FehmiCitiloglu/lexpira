package com.lexpira.feature.aisettings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.NoAiProvider
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.ai.domain.AiResponseCache
import com.lexpira.core.ai.domain.AiUsageRecorder
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.security.CredentialStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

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
        val hasApiKey: Boolean = false,
        val apiKeyInput: String = "",
        val health: AIProviderHealth? = null,
        val terms: TermsStatus? = null,
        val termsText: String? = null,
        val models: List<AIModel> = emptyList(),
        val modelsRefreshedAt: Long? = null,
        val selectedModelId: String? = null,
        val requestCount: Int = 0,
        val totalTokens: Int = 0,
        val cacheEntries: Int = 0,
        val cloudEnabled: Boolean = false,
        val sendSelectedOnly: Boolean = true,
        val showDataPreview: Boolean = true,
        val rememberConsent: Boolean = false,
        val timeoutMs: Long = 30_000L,
        val maxOutputTokens: Int = 512,
        val responseLanguage: String? = null,
        val contextLengthChars: Int = 600,
        val message: String? = null,
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val prefs = preferencesStore.preferences.first()
            val providerOptions = buildList {
                add(AiPreferences.PROVIDER_DISABLED to "Disabled (offline only)")
                registry.providers()
                    .filter { it !is NoAiProvider }
                    .forEach { add(it.providerId to it.displayName) }
            }
            _uiState.value = _uiState.value.copy(
                providerId = prefs.ai.providerId,
                providerOptions = providerOptions,
                hasApiKey = registry.provider(prefs.ai.providerId)?.let {
                    credentialStore.hasApiKey(it.providerId)
                } ?: false,
                models = registry.provider(prefs.ai.providerId)?.modelDiscovery?.cached()?.models.orEmpty(),
                modelsRefreshedAt = registry.provider(prefs.ai.providerId)?.modelDiscovery?.cached()?.refreshedAtMillis,
                selectedModelId = prefs.ai.modelId,
                cloudEnabled = prefs.ai.cloudProcessingEnabled,
                sendSelectedOnly = prefs.ai.sendSelectedTextOnly,
                showDataPreview = prefs.ai.showDataPreview,
                rememberConsent = prefs.ai.rememberConsent,
                timeoutMs = prefs.ai.requestTimeoutMs,
                maxOutputTokens = prefs.ai.maxOutputTokens,
                responseLanguage = prefs.ai.responseLanguage,
                contextLengthChars = prefs.ai.contextLengthChars,
                requestCount = usageRecorder.requestCount(),
                totalTokens = usageRecorder.totalTokens(),
                cacheEntries = cache.entryCount(),
            )
        }
    }

    // ---- provider & credentials ------------------------------------------------

    fun setProvider(providerId: String) {
        viewModelScope.launch {
            preferencesStore.updateAi { it.copy(providerId = providerId) }
            val hasKey = registry.provider(providerId)?.let { credentialStore.hasApiKey(it.providerId) } ?: false
            _uiState.value = _uiState.value.copy(
                providerId = providerId,
                hasApiKey = hasKey,
                health = null,
                terms = null,
                termsText = null,
                message = null,
            )
        }
    }

    fun setApiKeyInput(value: String) {
        _uiState.value = _uiState.value.copy(apiKeyInput = value)
    }

    /** Persists the key through the Keystore-backed store. The key is never logged. */
    fun saveApiKey() {
        val state = _uiState.value
        val key = state.apiKeyInput.trim()
        if (key.isEmpty()) {
            _uiState.value = state.copy(message = "Enter an API key first")
            return
        }
        viewModelScope.launch {
            when (val saved = credentialStore.saveApiKey(state.providerId, key)) {
                is AppResult.Ok -> _uiState.value = _uiState.value.copy(
                    apiKeyInput = "",
                    hasApiKey = true,
                    message = "API key stored securely",
                )
                is AppResult.Err -> _uiState.value = _uiState.value.copy(
                    message = saved.error.toUserMessage(),
                )
            }
        }
    }

    fun removeApiKey() {
        val state = _uiState.value
        viewModelScope.launch {
            credentialStore.deleteApiKey(state.providerId)
            _uiState.value = _uiState.value.copy(
                hasApiKey = false,
                apiKeyInput = "",
                health = null,
                message = "API key removed",
            )
        }
    }

    fun validateConnection() {
        viewModelScope.launch {
            val provider = registry.provider(_uiState.value.providerId)
            if (provider == null || provider is NoAiProvider) {
                _uiState.value = _uiState.value.copy(message = "Select a provider first")
                return@launch
            }
            _uiState.value = _uiState.value.copy(message = "Checking connection…")
            val health = provider.health()
            _uiState.value = _uiState.value.copy(
                health = health,
                message = when (health.state) {
                    ProviderState.READY -> "Connection OK"
                    ProviderState.NOT_CONFIGURED -> "No API key configured"
                    ProviderState.UNAUTHENTICATED -> "The API key was rejected"
                    ProviderState.NEEDS_TERMS_ACCEPTANCE -> "Terms must be accepted before use"
                    ProviderState.UNAVAILABLE -> "Provider unavailable"
                    ProviderState.DISABLED -> "Provider disabled"
                },
            )
        }
    }

    // ---- models -----------------------------------------------------------------

    fun refreshModels() {
        viewModelScope.launch {
            val provider = registry.provider(_uiState.value.providerId)
            if (provider == null || provider is NoAiProvider) return@launch
            _uiState.value = _uiState.value.copy(message = "Refreshing models…")
            when (val result = provider.modelDiscovery.refresh()) {
                is AppResult.Ok -> _uiState.value = _uiState.value.copy(
                    models = result.value.models,
                    modelsRefreshedAt = result.value.refreshedAtMillis,
                    message = "${result.value.models.size} models available",
                )
                is AppResult.Err -> _uiState.value = _uiState.value.copy(
                    message = result.error.toUserMessage(),
                )
            }
        }
    }

    /** null = auto routing mode (never a particular foundation model). */
    fun selectModel(modelId: String?) {
        viewModelScope.launch {
            preferencesStore.updateAi { it.copy(modelId = modelId) }
            _uiState.value = _uiState.value.copy(selectedModelId = modelId)
        }
    }

    // ---- terms ------------------------------------------------------------------

    fun loadTerms() {
        viewModelScope.launch {
            val provider = registry.provider(_uiState.value.providerId) ?: return@launch
            val status = provider.termsStatus()
            val text = provider.termsText()
            _uiState.value = _uiState.value.copy(
                terms = (status as? AppResult.Ok)?.value,
                termsText = (text as? AppResult.Ok)?.value,
                message = if (status is AppResult.Err) status.error.toUserMessage() else null,
            )
        }
    }

    /** Explicit user acceptance only — never automatic. */
    fun acceptTerms() {
        viewModelScope.launch {
            val provider = registry.provider(_uiState.value.providerId) ?: return@launch
            when (val result = provider.acceptTerms()) {
                is AppResult.Ok -> _uiState.value = _uiState.value.copy(
                    terms = result.value,
                    message = "Terms accepted (version ${result.value.version})",
                )
                is AppResult.Err -> _uiState.value = _uiState.value.copy(
                    message = result.error.toUserMessage(),
                )
            }
        }
    }

    // ---- privacy & advanced ------------------------------------------------------

    fun setCloudEnabled(enabled: Boolean) = updateAi { it.copy(cloudProcessingEnabled = enabled) }
    fun setSendSelectedOnly(value: Boolean) = updateAi { it.copy(sendSelectedTextOnly = value) }
    fun setShowDataPreview(value: Boolean) = updateAi { it.copy(showDataPreview = value) }

    /** Remembered consent; revoking it also clears the local AI cache. */
    fun setRememberConsent(value: Boolean) {
        updateAi { it.copy(rememberConsent = value) }
        if (!value) {
            viewModelScope.launch {
                cache.clearAll()
                _uiState.value = _uiState.value.copy(cacheEntries = 0, message = "Consent revoked and AI cache cleared")
            }
        }
    }

    fun setTimeoutMs(value: Long) = updateAi { it.copy(requestTimeoutMs = value.coerceIn(5_000L, 120_000L)) }
    fun setMaxOutputTokens(value: Int) = updateAi { it.copy(maxOutputTokens = value.coerceIn(64, 4096)) }
    fun setResponseLanguage(value: String?) =
        updateAi { it.copy(responseLanguage = value?.trim()?.takeIf { it.isNotEmpty() }) }
    fun setContextLengthChars(value: Int) = updateAi { it.copy(contextLengthChars = value.coerceIn(0, 4_000)) }

    fun clearAiCache() {
        viewModelScope.launch {
            cache.clearAll()
            _uiState.value = _uiState.value.copy(cacheEntries = 0, message = "AI cache cleared")
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    private fun updateAi(transform: (AiPreferences) -> AiPreferences) {
        viewModelScope.launch {
            preferencesStore.updateAi(transform)
            val prefs = preferencesStore.preferences.first().ai
            _uiState.value = _uiState.value.copy(
                cloudEnabled = prefs.cloudProcessingEnabled,
                sendSelectedOnly = prefs.sendSelectedTextOnly,
                showDataPreview = prefs.showDataPreview,
                rememberConsent = prefs.rememberConsent,
                timeoutMs = prefs.requestTimeoutMs,
                maxOutputTokens = prefs.maxOutputTokens,
                responseLanguage = prefs.responseLanguage,
                contextLengthChars = prefs.contextLengthChars,
                selectedModelId = prefs.modelId,
            )
        }
    }

    private fun AppError.toUserMessage(): String = when (this) {
        is AppError.Authentication -> "Authentication failed: $message"
        is AppError.TermsNotAccepted -> "Provider terms are not accepted"
        is AppError.RateLimited -> "Rate limited by the provider"
        is AppError.QuotaExceeded -> "Provider quota exceeded"
        is AppError.Timeout -> "The request timed out"
        is AppError.Network -> "Cannot reach the provider"
        is AppError.Security -> message
        is AppError.NotFound -> message
        is AppError.Http -> "Provider error ($code)"
        else -> "Operation failed"
    }
}