package com.lexpira.feature.aisettings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.common.i18n.SupportedLanguages
import com.lexpira.core.common.preferences.AiAuthScheme
import com.lexpira.core.common.preferences.AiFallbackPolicy
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AiProviderPresetTemplate
import com.lexpira.core.common.preferences.AiProviderPresets
import com.lexpira.core.common.preferences.AiProviderProtocol
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.common.preferences.EndpointDiagnostic
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.designsystem.LanguageSelectorPill
import com.lexpira.core.designsystem.LanguageSelectorSheet
import com.lexpira.core.designsystem.LocalAppStrings
import java.text.DateFormat
import java.util.Date

/**
 * AI settings: multi-provider management (Offline, EVREN, popular presets & custom OpenAI-compatible
 * endpoints), Keystore BYOK credentials, model discovery/manual selection, EVREN terms review,
 * privacy controls, usage statistics and request tuning.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiSettingsScreen(
    onBack: () -> Unit,
    viewModel: AiSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val strings = LocalAppStrings.current
    var pendingDeleteProvider by remember { mutableStateOf<ProviderOptionUi?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = strings.common.back)
                    }
                },
                title = {
                    Column {
                        Text(strings.aiSettings.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = if (state.providerId == AiPreferences.PROVIDER_DISABLED) {
                                strings.aiSettings.offlineName
                            } else {
                                "${state.activeProviderName} · ${state.selectedModelId ?: state.activeProfile?.defaultModelId ?: strings.aiSettings.autoModelLabel}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = viewModel::openCustomProviderEditor,
                        modifier = Modifier.padding(end = 12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(strings.aiSettings.addProvider)
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                state.message?.let { message ->
                    StatusMessageBanner(
                        message = message,
                        isBusy = state.isBusy,
                        isSuccess = state.lastTestSuccess,
                        onDismiss = viewModel::clearMessage,
                    )
                }

                if (
                    state.providerId != AiPreferences.PROVIDER_DISABLED &&
                    (!state.cloudEnabled || state.sendSelectedOnly || state.timeoutMs < 45_000L || state.maxOutputTokens < 1024)
                ) {
                    QuickSetupBanner(
                        state = state,
                        onEnableDefaults = viewModel::enableCloudAndRecommendedDefaults,
                    )
                }

                ProvidersCard(
                    state = state,
                    onSelectProvider = viewModel::setProvider,
                    onAddCustom = viewModel::openCustomProviderEditor,
                    onClickPreset = { template -> viewModel.openPresetEditor(template) },
                    onEditProvider = { option ->
                        option.profile?.let { viewModel.openEditProviderEditor(it) }
                    },
                    onRequestDeleteProvider = { option -> pendingDeleteProvider = option },
                )

                if (state.providerId != AiPreferences.PROVIDER_DISABLED) {
                    ConnectionCard(
                        state = state,
                        onApiKeyInputChange = viewModel::setApiKeyInput,
                        onSaveApiKey = viewModel::saveApiKey,
                        onRemoveApiKey = viewModel::removeApiKey,
                        onValidate = viewModel::validateConnection,
                        onTestChat = viewModel::testChatCompletion,
                        onApplySuggestedPreset = viewModel::openSuggestedPresetEditor,
                        onEditActiveProfile = {
                            state.activeProfile?.let { viewModel.openEditProviderEditor(it) }
                        },
                    )

                    if (state.isBuiltInEvren) {
                        EvrenTermsCard(
                            state = state,
                            onLoadTerms = viewModel::loadTerms,
                            onAcceptTerms = viewModel::acceptTerms,
                        )
                    }

                    ModelsCard(
                        state = state,
                        onRefreshModels = viewModel::refreshModels,
                        onSelectModel = viewModel::selectModel,
                        onManualModelInputChange = viewModel::setManualModelInput,
                        onApplyManualModelId = viewModel::applyManualModelId,
                    )

                    TaskRoutingAndFallbackCard(
                        state = state,
                        onSelectFallbackPolicy = viewModel::setFallbackPolicy,
                        onToggleApprovedFallback = viewModel::toggleApprovedFallbackProvider,
                        onSetTaskRoute = viewModel::setTaskRoute,
                        onClearTaskRoute = viewModel::clearTaskRoute,
                        onAllowRemoteBulkEmbeddingChanged = viewModel::setAllowRemoteBulkEmbedding,
                    )

                    PrivacyCard(
                        state = state,
                        onCloudChanged = viewModel::setCloudEnabled,
                        onSelectedOnlyChanged = viewModel::setSendSelectedOnly,
                        onPreviewChanged = viewModel::setShowDataPreview,
                        onRememberConsentChanged = viewModel::setRememberConsent,
                        onWebSearchTranslationChanged = viewModel::setWebSearchForTranslation,
                    )

                    UsageCard(
                        state = state,
                        onClearCache = viewModel::clearAiCache,
                    )

                    AdvancedSettingsCard(
                        state = state,
                        onTimeoutChanged = viewModel::setTimeoutMs,
                        onMaxTokensChanged = viewModel::setMaxOutputTokens,
                        onResponseLanguageChanged = viewModel::setResponseLanguage,
                        onTranslationTargetLanguageChanged = viewModel::setTranslationTargetLanguage,
                        onContextLengthChanged = viewModel::setContextLengthChars,
                    )
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    state.editorState?.let { editor ->
        ProviderEditorDialog(
            editor = editor,
            presetCatalog = state.presetCatalog,
            onDismiss = viewModel::dismissProviderEditor,
            onSelectTemplate = { template -> viewModel.openPresetEditor(template, editor.apiKeyInput) },
            onUpdateDraft = viewModel::updateEditorDraft,
            onApplyDetectedPreset = viewModel::applyDetectedPresetInEditor,
            onSubmit = viewModel::submitProviderEditor,
            onRequestDelete = {
                editor.editingProviderId?.let { id ->
                    state.providerCards.firstOrNull { it.id == id }?.let { pendingDeleteProvider = it }
                }
            },
        )
    }

    pendingDeleteProvider?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteProvider = null },
            title = { Text(strings.aiSettings.removeDialogTitle(target.displayName)) },
            text = {
                Text(strings.aiSettings.removeDialogBody)
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteProvider = null
                        viewModel.deleteCustomProvider(target.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(strings.aiSettings.removeBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteProvider = null }) {
                    Text(strings.aiSettings.keepBtn)
                }
            },
        )
    }
}

@Composable
private fun StatusMessageBanner(
    message: String,
    isBusy: Boolean,
    isSuccess: Boolean?,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val containerColor = when (isSuccess) {
        true -> MaterialTheme.colorScheme.primaryContainer
        false -> MaterialTheme.colorScheme.errorContainer
        null -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when (isSuccess) {
        true -> MaterialTheme.colorScheme.onPrimaryContainer
        false -> MaterialTheme.colorScheme.onErrorContainer
        null -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = contentColor,
                )
            } else {
                Icon(
                    imageVector = when (isSuccess) {
                        true -> Icons.Rounded.CheckCircle
                        false -> Icons.Rounded.ErrorOutline
                        null -> Icons.Rounded.AutoAwesome
                    },
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onDismiss) {
                Text(strings.common.ok)
            }
        }
    }
}

@Composable
private fun QuickSetupBanner(
    state: AiSettingsViewModel.UiState,
    onEnableDefaults: () -> Unit,
) {
    val strings = LocalAppStrings.current
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = strings.aiSettings.quickCheckTitle(state.activeProviderName),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = buildString {
                    if (!state.cloudEnabled) {
                        appendLine(strings.aiSettings.quickCheckCloudOff)
                    }
                    if (state.sendSelectedOnly) {
                        appendLine(strings.aiSettings.quickCheckSelectedOnly)
                    }
                    if (state.timeoutMs < 45_000L) {
                        appendLine(strings.aiSettings.quickCheckTimeout(state.timeoutMs / 1000))
                    }
                    if (state.maxOutputTokens < 1024) {
                        appendLine(strings.aiSettings.quickCheckMaxTokens(state.maxOutputTokens))
                    }
                }.trim(),
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = onEnableDefaults) {
                Text(strings.aiSettings.enableRecommendedBtn)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProvidersCard(
    state: AiSettingsViewModel.UiState,
    onSelectProvider: (String) -> Unit,
    onAddCustom: () -> Unit,
    onClickPreset: (AiProviderPresetTemplate) -> Unit,
    onEditProvider: (ProviderOptionUi) -> Unit,
    onRequestDeleteProvider: (ProviderOptionUi) -> Unit,
) {
    val strings = LocalAppStrings.current
    val configuredCustomIds = remember(state.providerCards) {
        state.providerCards.filter { it.isCustom }.map { it.id }.toSet()
    }

    SettingsSectionCard(
        title = strings.aiSettings.providersSectionTitle,
        subtitle = strings.aiSettings.providersSectionSubtitle,
        headerTrailing = {
            FilledTonalButton(
                onClick = onAddCustom,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(strings.aiSettings.customApiChip)
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.providerCards.forEach { option ->
                val isSelected = state.providerId == option.id
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = if (isSelected) {
                        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectProvider(option.id) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { onSelectProvider(option.id) },
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = if (option.isOffline) Icons.Rounded.CloudOff else Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = if (option.isOffline) {
                                        strings.aiSettings.offlineName
                                    } else {
                                        strings.aiProviderDisplayName(option.id, option.displayName)
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!option.isOffline) {
                                    ProviderKeyBadge(
                                        hasApiKey = option.hasApiKey,
                                        requiresApiKey = option.requiresApiKey,
                                    )
                                }
                            }
                            Text(
                                text = option.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (option.isCustom) {
                            IconButton(onClick = { onEditProvider(option) }) {
                                Icon(
                                    Icons.Rounded.Edit,
                                    contentDescription = strings.aiSettings.editProviderDesc(option.displayName),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onRequestDeleteProvider(option) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = strings.aiSettings.removeProviderDesc(option.displayName),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 12.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )

        Text(
            text = strings.aiSettings.popularPresetsHeading,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.presetCatalog.forEach { preset ->
                val alreadyAdded = preset.id in configuredCustomIds
                AssistChip(
                    onClick = { onClickPreset(preset) },
                    label = { Text(strings.aiProviderDisplayName(preset.id, preset.displayName)) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (alreadyAdded) Icons.Rounded.Check else Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }
            AssistChip(
                onClick = onAddCustom,
                label = { Text(strings.aiSettings.customOpenAiChip) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
        }
    }
}

@Composable
private fun ProviderKeyBadge(
    hasApiKey: Boolean,
    requiresApiKey: Boolean,
) {
    val strings = LocalAppStrings.current
    val (label, container, content) = when {
        hasApiKey -> Triple(
            strings.aiSettings.statusReady,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        !requiresApiKey -> Triple(
            strings.aiSettings.statusKeyless,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        else -> Triple(
            strings.aiSettings.statusNeedsKey,
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
            MaterialTheme.colorScheme.onErrorContainer,
        )
    }
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(999.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionCard(
    state: AiSettingsViewModel.UiState,
    onApiKeyInputChange: (String) -> Unit,
    onSaveApiKey: () -> Unit,
    onRemoveApiKey: () -> Unit,
    onValidate: () -> Unit,
    onTestChat: () -> Unit,
    onApplySuggestedPreset: () -> Unit,
    onEditActiveProfile: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var showKey by rememberSaveable { mutableStateOf(false) }

    SettingsSectionCard(
        title = strings.aiSettings.connectionSectionTitle,
        subtitle = buildString {
            append(state.activeProviderName)
            state.activeProfile?.let { profile ->
                append(" · ")
                append(profile.baseUrl)
            }
        },
        headerTrailing = if (state.activeProfile != null) {
            {
                TextButton(onClick = onEditActiveProfile) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.common.edit)
                }
            }
        } else null,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = when {
                    state.hasApiKey -> strings.aiSettings.keyStatusSaved
                    !state.activeRequiresApiKey -> strings.aiSettings.keyStatusLocal
                    else -> strings.aiSettings.keyStatusMissing
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = state.apiKeyInput,
            onValueChange = onApiKeyInputChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            leadingIcon = {
                Icon(Icons.Rounded.Key, contentDescription = null)
            },
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (showKey) strings.aiSettings.hideKeyDesc else strings.aiSettings.showKeyDesc,
                    )
                }
            },
            label = { Text(strings.aiSettings.apiKeyLabel(state.activeProviderName)) },
            supportingText = {
                Text(strings.aiSettings.keystoreNote)
            },
        )

        state.suggestedPresetForKey?.let { suggested ->
            val suggestedName = strings.aiProviderDisplayName(suggested.id, suggested.displayName)
            Spacer(Modifier.height(6.dp))
            SuggestionChip(
                onClick = onApplySuggestedPreset,
                icon = {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = {
                    Text(strings.aiSettings.detectedKeySuggestion(suggestedName))
                },
            )
        }

        Spacer(Modifier.height(10.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onSaveApiKey,
                enabled = !state.isBusy,
            ) {
                Text(if (state.hasApiKey) strings.aiSettings.updateKeyBtn else strings.aiSettings.saveKeyBtn)
            }
            FilledTonalButton(
                onClick = onValidate,
                enabled = !state.isBusy,
            ) {
                Text(strings.aiSettings.verifyConnBtn)
            }
            OutlinedButton(
                onClick = onTestChat,
                enabled = !state.isBusy,
            ) {
                Text(strings.aiSettings.liveTestBtn)
            }
            if (state.hasApiKey) {
                TextButton(
                    onClick = onRemoveApiKey,
                    enabled = !state.isBusy,
                ) {
                    Text(strings.aiSettings.removeKeyBtn, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        state.health?.let { health ->
            Spacer(Modifier.height(10.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = strings.aiSettings.connectionStatusLine(
                            strings.aiSettings.providerStateLabel(health.state.name),
                            health.detail,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                    health.quota?.let { quota ->
                        Text(
                            text = strings.aiSettings.quotaLine(
                                quota.remainingRequests?.toString(),
                                quota.remainingTokens?.toString(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EvrenTermsCard(
    state: AiSettingsViewModel.UiState,
    onLoadTerms: () -> Unit,
    onAcceptTerms: () -> Unit,
) {
    val strings = LocalAppStrings.current
    SettingsSectionCard(
        title = strings.aiSettings.evrenTermsTitle,
        subtitle = strings.aiSettings.evrenTermsSubtitle,
    ) {
        state.terms?.let { terms ->
            Text(
                text = buildString {
                    append(strings.aiSettings.termsVersionPrefix).append(terms.version ?: "?")
                    append(" · ")
                    append(if (terms.accepted) strings.aiSettings.termsAcceptedLabel else strings.aiSettings.termsNotAcceptedLabel)
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            if (!terms.accepted) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = strings.aiSettings.evrenTermsNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onLoadTerms) {
                    Text(if (terms.accepted) strings.aiSettings.reviewTermsBtn else strings.aiSettings.showTermsBtn)
                }
                Button(
                    onClick = onAcceptTerms,
                    enabled = !terms.accepted,
                ) {
                    Text(strings.aiSettings.acceptTermsBtn)
                }
            }
        } ?: OutlinedButton(onClick = onLoadTerms) {
            Text(strings.aiSettings.loadTermsBtn)
        }

        state.termsText?.let { text ->
            Spacer(Modifier.height(10.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelsCard(
    state: AiSettingsViewModel.UiState,
    onRefreshModels: () -> Unit,
    onSelectModel: (String?) -> Unit,
    onManualModelInputChange: (String) -> Unit,
    onApplyManualModelId: () -> Unit,
) {
    val strings = LocalAppStrings.current
    SettingsSectionCard(
        title = strings.aiSettings.modelsSectionTitle,
        subtitle = buildString {
            append(strings.aiSettings.activeModelPrefix)
            append(state.selectedModelId ?: state.activeProfile?.defaultModelId ?: strings.aiSettings.automaticRouting)
            state.modelsRefreshedAt?.let {
                append(strings.aiSettings.updatedAtSeparator)
                append(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, strings.locale).format(Date(it)))
            }
        },
        headerTrailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state.selectedModelId != null) {
                    TextButton(onClick = { onSelectModel(null) }) {
                        Text(strings.aiSettings.modelsAutoChip)
                    }
                }
                FilledTonalButton(
                    onClick = onRefreshModels,
                    enabled = !state.isBusy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.common.refresh)
                }
            }
        },
    ) {
        Text(
            text = if (state.isBuiltInEvren) {
                strings.aiSettings.modelsHintEvren
            } else {
                strings.aiSettings.modelsHintCustom
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.manualModelInput,
                onValueChange = onManualModelInputChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text(strings.aiSettings.customModelLabel) },
                placeholder = {
                    Text(state.activeProfile?.defaultModelId ?: strings.aiSettings.customModelPlaceholder)
                },
            )
            Button(
                onClick = onApplyManualModelId,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Text(strings.common.apply)
            }
        }

        if (state.models.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.models.forEach { model ->
                    val isChatCapable = model.id.equals("auto", ignoreCase = true) ||
                        model.supports(AICapability.CONTEXT_EXPLANATION) ||
                        model.supports(AICapability.TEXT_GENERATION)
                    val isSelected = state.selectedModelId == model.id
                    val formattedName = when {
                        model.id.equals("auto", ignoreCase = true) -> strings.aiSettings.modelTagAutoRouting
                        model.displayName.endsWith(" (Fast + Vision)") || model.displayName.endsWith(" (Hızlı + Görsel)") ->
                            "${model.id} (${strings.aiSettings.modelTagFastVision})"
                        else -> model.displayNameOrUnknown()
                    }
                    Surface(
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = isChatCapable) { onSelectModel(model.id) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { onSelectModel(model.id) },
                                enabled = isChatCapable,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = formattedName +
                                        if (!isChatCapable) strings.aiSettings.nonChatEndpointTag else "",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                Text(
                                    text = model.capabilities.joinToString { "${it.capability}:${it.evidence}" }
                                        .ifEmpty { strings.aiSettings.chatModelFallback },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyCard(
    state: AiSettingsViewModel.UiState,
    onCloudChanged: (Boolean) -> Unit,
    onSelectedOnlyChanged: (Boolean) -> Unit,
    onPreviewChanged: (Boolean) -> Unit,
    onRememberConsentChanged: (Boolean) -> Unit,
    onWebSearchTranslationChanged: (Boolean) -> Unit,
) {
    val strings = LocalAppStrings.current
    SettingsSectionCard(
        title = strings.aiSettings.privacySectionTitle,
        subtitle = strings.aiSettings.privacySectionSubtitle,
        leadingIcon = {
            Icon(
                Icons.Rounded.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
    ) {
        ToggleRow(
            title = strings.aiSettings.cloudProcessingTitle,
            description = strings.aiSettings.cloudProcessingSubtitle,
            checked = state.cloudEnabled,
            onCheckedChange = onCloudChanged,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToggleRow(
            title = strings.aiSettings.selectedOnlyTitle,
            description = strings.aiSettings.selectedOnlySubtitle,
            checked = state.sendSelectedOnly,
            onCheckedChange = onSelectedOnlyChanged,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToggleRow(
            title = strings.aiSettings.showPreviewTitle,
            description = strings.aiSettings.showPreviewSubtitle,
            checked = state.showDataPreview,
            onCheckedChange = onPreviewChanged,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToggleRow(
            title = strings.aiSettings.rememberConsentTitle,
            description = strings.aiSettings.rememberConsentSubtitle,
            checked = state.rememberConsent,
            onCheckedChange = onRememberConsentChanged,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        ToggleRow(
            title = strings.aiSettings.webSearchTranslationTitle,
            description = "${strings.aiSettings.webSearchTranslationSubtitle} (${strings.aiSettings.webSearchPrivacyBadge})",
            checked = state.webSearchForTranslation,
            onCheckedChange = onWebSearchTranslationChanged,
        )
    }
}

@Composable
private fun UsageCard(
    state: AiSettingsViewModel.UiState,
    onClearCache: () -> Unit,
) {
    val strings = LocalAppStrings.current
    SettingsSectionCard(
        title = strings.aiSettings.usageSectionTitle,
        subtitle = strings.aiSettings.usageSectionSubtitle,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatTile(label = strings.aiSettings.statRequests, value = state.requestCount.toString(), modifier = Modifier.weight(1f))
            StatTile(label = strings.aiSettings.statTokens, value = state.totalTokens.toString(), modifier = Modifier.weight(1f))
            StatTile(label = strings.aiSettings.statCache, value = state.cacheEntries.toString(), modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onClearCache) {
            Text(strings.aiSettings.clearCacheBtn)
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvancedSettingsCard(
    state: AiSettingsViewModel.UiState,
    onTimeoutChanged: (Long) -> Unit,
    onMaxTokensChanged: (Int) -> Unit,
    onResponseLanguageChanged: (String?) -> Unit,
    onTranslationTargetLanguageChanged: (String?) -> Unit,
    onContextLengthChanged: (Int) -> Unit,
) {
    val strings = LocalAppStrings.current
    val appLanguage = strings.language
    var showTranslationLangSheet by remember { mutableStateOf(false) }
    var showExplanationLangSheet by remember { mutableStateOf(false) }

    val quickLangChips = remember(strings.aiSettings.responseLanguageAuto) {
        listOf(
            null to strings.aiSettings.responseLanguageAuto,
            "tr" to "TR · Türkçe",
            "en" to "EN · English",
            "de" to "DE · Deutsch",
            "fr" to "FR · Français",
            "es" to "ES · Español",
        )
    }
    val explanationPresets = remember(strings.aiSettings.answerLanguageFollowText) {
        listOf(
            null to strings.aiSettings.answerLanguageFollowText,
            "tr" to "TR · Türkçe",
            "en" to "EN · English",
            "de" to "DE · Deutsch",
            "fr" to "FR · Français",
        )
    }

    SettingsSectionCard(
        title = strings.aiSettings.advancedTitle,
        subtitle = strings.aiSettings.advancedSubtitle,
        leadingIcon = {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
    ) {
        // ---- Translation target language ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(strings.aiSettings.translationTargetLanguageTitle, style = MaterialTheme.typography.labelLarge)
                Text(
                    strings.aiSettings.translationTargetLanguageSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LanguageSelectorPill(
                label = state.translationTargetLanguage?.let {
                    SupportedLanguages.compactLabel(it, appLanguage)
                } ?: strings.aiSettings.chooseOtherLanguageBtn,
                highlighted = state.translationTargetLanguage != null,
                onClick = { showTranslationLangSheet = true },
            )
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            quickLangChips.forEach { (code, label) ->
                val selected = (SupportedLanguages.normalizeTag(state.translationTargetLanguage) ?: "") == (code ?: "")
                FilterChip(
                    selected = selected,
                    onClick = { onTranslationTargetLanguageChanged(code) },
                    label = { Text(label) },
                )
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 14.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )

        // ---- AI Context & Summary explanation language ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(strings.aiSettings.explanationLanguageTitle, style = MaterialTheme.typography.labelLarge)
                Text(
                    strings.aiSettings.explanationLanguageSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LanguageSelectorPill(
                label = state.responseLanguage?.let {
                    SupportedLanguages.compactLabel(it, appLanguage)
                } ?: strings.aiSettings.chooseOtherLanguageBtn,
                highlighted = state.responseLanguage != null,
                onClick = { showExplanationLangSheet = true },
            )
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            explanationPresets.forEach { (code, label) ->
                val selected = (SupportedLanguages.normalizeTag(state.responseLanguage) ?: "") == (code ?: "")
                FilterChip(
                    selected = selected,
                    onClick = { onResponseLanguageChanged(code) },
                    label = { Text(label) },
                )
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 14.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )
        SliderSettingRow(
            label = strings.aiSettings.requestTimeoutLabel,
            valueBadge = strings.aiSettings.secondsBadge(state.timeoutMs / 1000),
            value = state.timeoutMs.toFloat(),
            valueRange = 5_000f..120_000f,
            onValueChange = { onTimeoutChanged(it.toLong()) },
        )
        SliderSettingRow(
            label = strings.aiSettings.maxOutputTokensLabel,
            valueBadge = "${state.maxOutputTokens}",
            value = state.maxOutputTokens.toFloat(),
            valueRange = 64f..4096f,
            onValueChange = { onMaxTokensChanged(it.toInt()) },
        )
        SliderSettingRow(
            label = strings.aiSettings.contextLengthLabel,
            valueBadge = strings.aiSettings.charsBadge(state.contextLengthChars),
            value = state.contextLengthChars.toFloat(),
            valueRange = 0f..4000f,
            onValueChange = { onContextLengthChanged(it.toInt()) },
        )
    }

    if (showTranslationLangSheet) {
        LanguageSelectorSheet(
            title = strings.aiSettings.translationTargetLanguageTitle,
            subtitle = strings.aiSettings.translationTargetLanguageSubtitle,
            selectedCode = state.translationTargetLanguage,
            allowAuto = true,
            autoOptionTitle = strings.aiSettings.responseLanguageAuto,
            appLanguage = appLanguage,
            onSelect = onTranslationTargetLanguageChanged,
            onDismiss = { showTranslationLangSheet = false },
        )
    }
    if (showExplanationLangSheet) {
        LanguageSelectorSheet(
            title = strings.aiSettings.explanationLanguageTitle,
            subtitle = strings.aiSettings.explanationLanguageSubtitle,
            selectedCode = state.responseLanguage,
            allowAuto = true,
            autoOptionTitle = strings.aiSettings.answerLanguageFollowText,
            appLanguage = appLanguage,
            onSelect = onResponseLanguageChanged,
            onDismiss = { showExplanationLangSheet = false },
        )
    }
}

@Composable
private fun SliderSettingRow(
    label: String,
    valueBadge: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = valueBadge,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderEditorDialog(
    editor: ProviderEditorState,
    presetCatalog: List<AiProviderPresetTemplate>,
    onDismiss: () -> Unit,
    onSelectTemplate: (AiProviderPresetTemplate) -> Unit,
    onUpdateDraft: ((ProviderEditorState) -> ProviderEditorState) -> Unit,
    onApplyDetectedPreset: () -> Unit,
    onSubmit: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    var showApiKey by rememberSaveable { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(16.dp)
                .widthIn(max = 560.dp)
                .heightIn(max = 720.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                val strings = LocalAppStrings.current
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (editor.isEditing) strings.aiSettings.editorEditTitle else strings.aiSettings.editorAddTitle,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = strings.common.close)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!editor.isEditing) {
                        Text(
                            text = strings.aiSettings.editorTemplateLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            presetCatalog.forEach { preset ->
                                FilterChip(
                                    selected = editor.suggestedPresetId == preset.id,
                                    onClick = { onSelectTemplate(preset) },
                                    label = { Text(strings.aiProviderDisplayName(preset.id, preset.displayName)) },
                                )
                            }
                            FilterChip(
                                selected = editor.suggestedPresetId == AiProviderPresets.CUSTOM_OPENAI_TEMPLATE.id,
                                onClick = { onSelectTemplate(AiProviderPresets.CUSTOM_OPENAI_TEMPLATE) },
                                label = { Text(strings.aiSettings.customApiChip) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = editor.displayName,
                        onValueChange = { value -> onUpdateDraft { it.copy(displayName = value) } },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(strings.aiSettings.editorProviderNameLabel) },
                        placeholder = { Text(strings.aiSettings.editorProviderNameHint) },
                    )

                    OutlinedTextField(
                        value = editor.apiKeyInput,
                        onValueChange = { value -> onUpdateDraft { it.copy(apiKeyInput = value) } },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { showApiKey = !showApiKey }) {
                                Icon(
                                    imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showApiKey) strings.aiSettings.hideKeyDesc else strings.aiSettings.showKeyDesc,
                                )
                            }
                        },
                        label = {
                            Text(
                                if (editor.isEditing && editor.hasExistingKey) {
                                    strings.aiSettings.editorNewApiKeyLabel
                                } else {
                                    strings.aiSettings.apiKeyFieldPlaceholder
                                },
                            )
                        },
                        placeholder = {
                            Text(editor.apiKeyPlaceholder.ifBlank { strings.aiSettings.apiKeyFieldPlaceholder })
                        },
                        supportingText = {
                            Text(
                                buildString {
                                    append(strings.aiSettings.editorKeystoreSupport)
                                    editor.keyHelpUrl?.let { append(" ($it)") }
                                },
                            )
                        },
                    )

                    editor.keyMatchedPreset?.let { detected ->
                        val detectedName = strings.aiProviderDisplayName(detected.id, detected.displayName)
                        SuggestionChip(
                            onClick = onApplyDetectedPreset,
                            icon = {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(strings.aiSettings.editorDetectedKeyHint(detectedName))
                            },
                        )
                    }

                    OutlinedTextField(
                        value = editor.baseUrl,
                        onValueChange = { value -> onUpdateDraft { it.copy(baseUrl = value) } },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(strings.aiSettings.editorBaseUrlLabel) },
                        placeholder = { Text("https://api.openai.com/v1") },
                        supportingText = {
                            Text(strings.aiSettings.editorBaseUrlHint)
                        },
                    )

                    Text(strings.aiSettings.editorProtocolLabel, style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = editor.protocol == AiProviderProtocol.OPENAI_COMPATIBLE,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(
                                        protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                                        authScheme = if (it.authScheme == AiAuthScheme.X_API_KEY || it.authScheme == AiAuthScheme.X_GOOG_API_KEY) {
                                            AiAuthScheme.BEARER
                                        } else {
                                            it.authScheme
                                        },
                                    )
                                }
                            },
                            label = { Text(strings.aiSettings.editorProtocolOpenAi) },
                        )
                        FilterChip(
                            selected = editor.protocol == AiProviderProtocol.OPENAI_RESPONSES,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(protocol = AiProviderProtocol.OPENAI_RESPONSES, authScheme = AiAuthScheme.BEARER, requiresApiKey = true)
                                }
                            },
                            label = { Text("OpenAI Responses") },
                        )
                        FilterChip(
                            selected = editor.protocol == AiProviderProtocol.ANTHROPIC_MESSAGES,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(
                                        protocol = AiProviderProtocol.ANTHROPIC_MESSAGES,
                                        authScheme = AiAuthScheme.X_API_KEY,
                                        requiresApiKey = true,
                                    )
                                }
                            },
                            label = { Text(strings.aiSettings.editorProtocolAnthropic) },
                        )
                        FilterChip(
                            selected = editor.protocol == AiProviderProtocol.GOOGLE_GEMINI_NATIVE,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(
                                        protocol = AiProviderProtocol.GOOGLE_GEMINI_NATIVE,
                                        authScheme = AiAuthScheme.X_GOOG_API_KEY,
                                        requiresApiKey = true,
                                    )
                                }
                            },
                            label = { Text("Gemini Native") },
                        )
                        FilterChip(
                            selected = editor.protocol == AiProviderProtocol.OLLAMA_NATIVE,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(
                                        protocol = AiProviderProtocol.OLLAMA_NATIVE,
                                        authScheme = AiAuthScheme.NONE,
                                        requiresApiKey = false,
                                    )
                                }
                            },
                            label = { Text("Ollama Native") },
                        )
                        FilterChip(
                            selected = editor.protocol == AiProviderProtocol.LM_STUDIO,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(
                                        protocol = AiProviderProtocol.LM_STUDIO,
                                        authScheme = AiAuthScheme.NONE,
                                        requiresApiKey = false,
                                    )
                                }
                            },
                            label = { Text("LM Studio") },
                        )
                    }

                    val endpointDiag = editor.endpointDiagnostic
                    if (endpointDiag == EndpointDiagnostic.LOOPBACK_WARNING_ON_ANDROID ||
                        endpointDiag == EndpointDiagnostic.PRIVATE_LAN_HTTP_REQUIRES_OPT_IN ||
                        endpointDiag == EndpointDiagnostic.PRIVATE_LAN_HTTP_ALLOWED
                    ) {
                        val isTr = strings.language == AppLanguage.TURKISH
                        val diagText = when (endpointDiag) {
                            EndpointDiagnostic.LOOPBACK_WARNING_ON_ANDROID -> if (isTr) {
                                "Android tablette localhost / 127.0.0.1 yalnızca tabletin kendisini gösterir. Mac/PC üzerindeki Ollama veya LM Studio sunucusuna bağlanmak için yerel ağ IP adresini (ör. http://192.168.x.x:11434) veya HTTPS tüneli kullanın."
                            } else {
                                "On Android tablets, localhost / 127.0.0.1 points to the tablet itself. To reach Ollama or LM Studio on a PC/Mac, use its LAN IP (e.g. http://192.168.x.x:11434) or an HTTPS tunnel."
                            }
                            EndpointDiagnostic.PRIVATE_LAN_HTTP_REQUIRES_OPT_IN -> if (isTr) {
                                "Yerel ağda şifresiz HTTP algılandı. Şifresiz LAN trafiği aynı Wi-Fi ağında görülebilir; yalnızca güvenilir ev/ofis ağınızda aşağıdan açıkça onaylayın."
                            } else {
                                "Cleartext private LAN HTTP detected. Unencrypted traffic is visible on your local Wi-Fi; explicitly opt in below only on trusted networks."
                            }
                            else -> if (isTr) {
                                "Özel LAN HTTP bağlantısı kullanıcı onayıyla etkinleştirildi (yalnızca özel RFC-1918/LAN adresleri)."
                            } else {
                                "Private LAN cleartext HTTP enabled by explicit opt-in (private RFC-1918/.local hosts only)."
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = diagText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                        ToggleRow(
                            title = if (isTr) "Özel LAN HTTP'ye izin ver (Ollama / LM Studio)" else "Allow private LAN HTTP (Ollama / LM Studio)",
                            description = if (isTr) {
                                "Yalnızca 10.x / 172.16–31.x / 192.168.x / .local adresleri; genel internette HTTP her zaman engellenir."
                            } else {
                                "Restricted to 10.x / 172.16–31.x / 192.168.x / .local hosts; public HTTP is always blocked."
                            },
                            checked = editor.allowCleartextLan,
                            onCheckedChange = { checked -> onUpdateDraft { it.copy(allowCleartextLan = checked) } },
                        )
                    }

                    Text(strings.aiSettings.editorAuthHeaderLabel, style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = editor.authScheme == AiAuthScheme.BEARER,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(authScheme = AiAuthScheme.BEARER, requiresApiKey = true)
                                }
                            },
                            label = { Text(strings.aiSettings.editorAuthBearer) },
                        )
                        FilterChip(
                            selected = editor.authScheme == AiAuthScheme.X_API_KEY,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(authScheme = AiAuthScheme.X_API_KEY, requiresApiKey = true)
                                }
                            },
                            label = { Text(strings.aiSettings.editorAuthXApiKey) },
                        )
                        FilterChip(
                            selected = editor.authScheme == AiAuthScheme.X_GOOG_API_KEY,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(authScheme = AiAuthScheme.X_GOOG_API_KEY, requiresApiKey = true)
                                }
                            },
                            label = { Text("x-goog-api-key") },
                        )
                        FilterChip(
                            selected = editor.authScheme == AiAuthScheme.NONE,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(authScheme = AiAuthScheme.NONE, requiresApiKey = false)
                                }
                            },
                            label = { Text(strings.aiSettings.editorAuthNone) },
                        )
                    }

                    OutlinedTextField(
                        value = editor.defaultModelId,
                        onValueChange = { value -> onUpdateDraft { it.copy(defaultModelId = value) } },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(strings.aiSettings.editorDefaultModelLabel) },
                        placeholder = { Text(strings.aiSettings.editorDefaultModelHint) },
                    )
                    OutlinedTextField(
                        value = editor.defaultEmbeddingModelId,
                        onValueChange = { value -> onUpdateDraft { it.copy(defaultEmbeddingModelId = value) } },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = {
                            Text(
                                if (strings.language == AppLanguage.TURKISH) {
                                    "Varsayılan Embedding Modeli (isteğe bağlı)"
                                } else {
                                    "Default Embedding Model (optional)"
                                },
                            )
                        },
                        placeholder = { Text("text-embedding-3-small / nomic-embed-text") },
                    )
                    OutlinedTextField(
                        value = editor.defaultVisionModelId,
                        onValueChange = { value -> onUpdateDraft { it.copy(defaultVisionModelId = value) } },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = {
                            Text(
                                if (strings.language == AppLanguage.TURKISH) {
                                    "Varsayılan Görsel (Vision) Modeli (isteğe bağlı)"
                                } else {
                                    "Default Vision Model (optional)"
                                },
                            )
                        },
                        placeholder = { Text("gpt-4o / gemini-2.5-flash / qwen3-vl-30b") },
                    )

                    ToggleRow(
                        title = strings.aiSettings.editorSupportsDiscoveryTitle,
                        description = strings.aiSettings.editorSupportsDiscoveryDesc,
                        checked = editor.supportsModelDiscovery,
                        onCheckedChange = { checked ->
                            onUpdateDraft { it.copy(supportsModelDiscovery = checked) }
                        },
                    )
                    ToggleRow(
                        title = strings.aiSettings.editorSetActiveTitle,
                        description = strings.aiSettings.editorSetActiveDesc,
                        checked = editor.activateAfterSave,
                        onCheckedChange = { checked ->
                            onUpdateDraft { it.copy(activateAfterSave = checked) }
                        },
                    )
                    if (editor.activateAfterSave) {
                        ToggleRow(
                            title = strings.aiSettings.editorEnableCloudAndHoverTitle,
                            description = strings.aiSettings.editorEnableCloudAndHoverDesc,
                            checked = editor.enableCloudAndHoverTranslation,
                            onCheckedChange = { checked ->
                                onUpdateDraft { it.copy(enableCloudAndHoverTranslation = checked) }
                            },
                        )
                    }

                    editor.validationError?.let { error ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (editor.isEditing) {
                        TextButton(onClick = onRequestDelete) {
                            Text(strings.aiSettings.editorDeleteProviderBtn, color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) {
                            Text(strings.common.cancel)
                        }
                        Button(onClick = onSubmit) {
                            Text(strings.common.save)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    subtitle: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                leadingIcon?.invoke()
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                headerTrailing?.invoke()
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskRoutingAndFallbackCard(
    state: AiSettingsViewModel.UiState,
    onSelectFallbackPolicy: (AiFallbackPolicy) -> Unit,
    onToggleApprovedFallback: (String) -> Unit,
    onSetTaskRoute: (AiTaskType, String, String?) -> Unit,
    onClearTaskRoute: (AiTaskType) -> Unit,
    onAllowRemoteBulkEmbeddingChanged: (Boolean) -> Unit,
) {
    val strings = LocalAppStrings.current
    val isTr = strings.language == AppLanguage.TURKISH
    var editingTask by remember { mutableStateOf<AiTaskType?>(null) }
    val activeProviders = remember(state.providerOptions) {
        state.providerOptions.filter { it.first != AiPreferences.PROVIDER_DISABLED }
    }

    SettingsSectionCard(
        title = if (isTr) "Görev Bazlı Yönlendirme & Gizlilik Yedekleme" else "Task-Based Routing & Privacy Fallback",
        subtitle = if (isTr) {
            "Belge Soru-Cevap, Embedding, Yeniden Sıralama ve Görsel Analiz için ayrı sağlayıcı/model atayın."
        } else {
            "Assign independent providers/models per task and enforce strict privacy fallback rules."
        },
        leadingIcon = {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
    ) {
        Text(
            text = if (isTr) "Yedekleme (Fallback) Politikası" else "Fallback Policy",
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AiFallbackPolicy.entries.forEach { policy ->
                val label = when (policy) {
                    AiFallbackPolicy.DISABLED -> if (isTr) "Kapalı" else "Disabled"
                    AiFallbackPolicy.SAME_PROVIDER_ONLY -> if (isTr) "Yalnızca Aynı Sağlayıcı" else "Same Provider Only"
                    AiFallbackPolicy.APPROVED_PROVIDERS_ONLY -> if (isTr) "Onaylı Sağlayıcılar" else "Approved Providers"
                    AiFallbackPolicy.LOCAL_ONLY -> if (isTr) "Yalnızca Yerel" else "Local Only"
                }
                FilterChip(
                    selected = state.fallbackPolicy == policy,
                    onClick = { onSelectFallbackPolicy(policy) },
                    label = { Text(label) },
                )
            }
        }

        if (state.fallbackPolicy == AiFallbackPolicy.APPROVED_PROVIDERS_ONLY && activeProviders.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (isTr) "Yedekleme için onaylı sağlayıcılar:" else "Approved fallback providers:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                activeProviders.forEach { (id, name) ->
                    FilterChip(
                        selected = id in state.approvedFallbackProviderIds,
                        onClick = { onToggleApprovedFallback(id) },
                        label = { Text(name) },
                    )
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 12.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )

        ToggleRow(
            title = if (isTr) "Uzak sağlayıcıda toplu embedding'e izin ver" else "Allow remote bulk embedding",
            description = if (isTr) {
                "Kapalıyken uzak embedding sağlayıcısına belge parçaları topluca gönderilmez; yalnızca yerel FTS arama çalışır."
            } else {
                "When off, bulk document chunks are never uploaded to remote embedding providers; local FTS search stays active."
            },
            checked = state.allowRemoteBulkEmbedding,
            onCheckedChange = onAllowRemoteBulkEmbeddingChanged,
        )

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 12.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        )

        Text(
            text = if (isTr) "Görev Rotaları" else "Task Routes",
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AiTaskType.entries.forEach { task ->
                val route = state.taskRoutes[task.name]
                val providerLabel = route?.providerId?.let { id ->
                    state.providerOptions.firstOrNull { it.first == id }?.second ?: id
                } ?: if (isTr) "Aktif sağlayıcıyı izle" else "Follow active provider"
                val summary = if (route?.modelId != null) "$providerLabel · ${route.modelId}" else providerLabel
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingTask = task },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = task.displayLabel(isTr),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (route != null) {
                            TextButton(onClick = { onClearTaskRoute(task) }) {
                                Text(if (isTr) "Sıfırla" else "Reset")
                            }
                        }
                    }
                }
            }
        }
    }

    editingTask?.let { task ->
        val existing = state.taskRoutes[task.name]
        var selectedProviderId by remember(task) {
            mutableStateOf(existing?.providerId ?: state.providerId)
        }
        var modelInput by remember(task) {
            mutableStateOf(existing?.modelId.orEmpty())
        }
        AlertDialog(
            onDismissRequest = { editingTask = null },
            title = { Text(task.displayLabel(isTr)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (isTr) "Sağlayıcı Seçin" else "Select Provider",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        activeProviders.forEach { (id, name) ->
                            FilterChip(
                                selected = selectedProviderId == id,
                                onClick = { selectedProviderId = id },
                                label = { Text(name) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(if (isTr) "Model ID (isteğe bağlı)" else "Model ID (optional)") },
                        placeholder = { Text(if (isTr) "Boş = sağlayıcı varsayılanı" else "Blank = provider default") },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetTaskRoute(task, selectedProviderId, modelInput.trim().ifEmpty { null })
                        editingTask = null
                    },
                ) {
                    Text(strings.common.save)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTask = null }) {
                    Text(strings.common.cancel)
                }
            },
        )
    }
}

private fun AiTaskType.displayLabel(isTr: Boolean): String = when (this) {
    AiTaskType.DOCUMENT_QA -> if (isTr) "Belge Soru-Cevap (Ask PDF)" else "Document Q&A (Ask PDF)"
    AiTaskType.DOCUMENT_SUMMARIZATION -> if (isTr) "Belge Özetleme" else "Document Summarization"
    AiTaskType.ACADEMIC_EXPLANATION -> if (isTr) "Akademik Açıklama & Sokratik Mod" else "Academic Explanation & Socratic"
    AiTaskType.CONTEXTUAL_TRANSLATION -> if (isTr) "Bağlamsal Çeviri" else "Contextual Translation"
    AiTaskType.EMBEDDING -> if (isTr) "Anlamsal Embedding" else "Semantic Embeddings"
    AiTaskType.RERANKING -> if (isTr) "Yeniden Sıralama (Reranking)" else "Reranking"
    AiTaskType.VISION_ANALYSIS -> if (isTr) "Görsel Analiz (Formül / Tablo / Şekil)" else "Vision Analysis (Equation / Table / Figure)"
    AiTaskType.OCR_ASSISTANCE -> if (isTr) "OCR Yardımı" else "OCR Assistance"
    AiTaskType.RESEARCH_COMPARISON -> if (isTr) "Çoklu Belge Karşılaştırma" else "Multi-Document Comparison"
    AiTaskType.NOTE_SYNTHESIS -> if (isTr) "Not Sentezi" else "Note Synthesis"
    AiTaskType.KNOWLEDGE_EXTRACTION -> if (isTr) "Kavram & Bilgi Çıkarımı" else "Knowledge & Concept Extraction"
}
