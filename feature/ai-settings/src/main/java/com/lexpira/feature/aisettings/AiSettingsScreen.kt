package com.lexpira.feature.aisettings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.ProviderState
import java.text.DateFormat
import java.util.Date

/**
 * AI settings: provider selection (Disabled / EVREN), BYOK credential management,
 * model discovery and selection, terms review + explicit consent, privacy controls,
 * usage and advanced request parameters.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsScreen(
    onBack: () -> Unit,
    viewModel: AiSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("AI provider") },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            state.message?.let { message ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = viewModel::clearMessage) { Text("OK") }
                    }
                }
            }

            Section("Provider")
            state.providerOptions.forEach { (id, label) ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.RadioButton(
                        selected = state.providerId == id,
                        onClick = { viewModel.setProvider(id) },
                    )
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                }
            }

            if (state.providerId != "disabled") {
                Section("Connection")
                OutlinedTextField(
                    value = state.apiKeyInput,
                    onValueChange = viewModel::setApiKeyInput,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("EVREN API key") },
                    supportingText = {
                        Text("Stored with Android Keystore encryption. Never logged, never backed up.")
                    },
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Button(onClick = viewModel::saveApiKey) { Text("Save key") }
                    OutlinedButton(onClick = viewModel::validateConnection) { Text("Validate connection") }
                    OutlinedButton(onClick = viewModel::testChatCompletion) { Text("Test chat") }
                    if (state.hasApiKey) {
                        TextButton(onClick = viewModel::removeApiKey) { Text("Remove key") }
                    }
                }
                if (!state.cloudEnabled || state.timeoutMs < 45_000L || state.maxOutputTokens < 1024) {
                    Card(modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "EVREN Hızlı Kurulum Kontrolü",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                buildString {
                                    if (!state.cloudEnabled) appendLine("• Bulut işleme şu an KAPALI — Reader/Sözlük AI istekleri gönderilemez.")
                                    if (state.sendSelectedOnly) appendLine("• 'Yalnızca seçili metin' açık — cümle bağlamı gönderilmiyor.")
                                    if (state.timeoutMs < 45_000L) appendLine("• Zaman aşımı ${state.timeoutMs / 1000}s (EVREN için >=60s önerilir).")
                                    if (state.maxOutputTokens < 1024) appendLine("• Çıktı bütçesi ${state.maxOutputTokens} token (>=1024 önerilir).")
                                }.trim(),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Button(onClick = viewModel::enableCloudAndRecommendedDefaults) {
                                Text("Bulut AI + Önerilen Ayarları Aç")
                            }
                        }
                    }
                }
                Text(
                    if (state.hasApiKey) "Status: API key stored" else "Status: no API key",
                    style = MaterialTheme.typography.labelMedium,
                )
                state.health?.let { health ->
                    Text(
                        "Connection: ${health.state}" + (health.detail?.let { " — $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    health.quota?.let { quota ->
                        Text(
                            "Remaining requests: ${quota.remainingRequests ?: "?"} · " +
                                "Remaining tokens: ${quota.remainingTokens ?: "?"}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                Section("Terms of service")
                state.terms?.let { terms ->
                    Text(
                        buildString {
                            append("Version: ").append(terms.version ?: "?")
                            append(" · ")
                            append(if (terms.accepted) "accepted" else "NOT accepted")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!terms.accepted) {
                        Text(
                            "Inference requests are rejected until you accept the terms. " +
                                "Reading works normally without AI.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row {
                        OutlinedButton(onClick = viewModel::loadTerms) { Text("Show terms") }
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Button(
                            onClick = viewModel::acceptTerms,
                            enabled = !terms.accepted,
                        ) { Text("Accept terms") }
                    }
                    if (terms.accepted) {
                        TextButton(onClick = viewModel::loadTerms) { Text("Re-review text") }
                    }
                } ?: OutlinedButton(onClick = viewModel::loadTerms) { Text("Load terms status") }

                state.termsText?.let { text ->
                    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(
                            text,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                Section("Models")
                Text(
                    "EVREN `mimo-v2.6-pro` modelini kaldırdı. Hızlı yanıtlar için `auto`, `qwen3-vl-30b`, `gemma-4-31b` veya `qwen3.8-flash-next` seçin; derin analiz için `glm-5.3` / `deepseek-v4.1-flash` kullanılabilir.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Row {
                    OutlinedButton(onClick = viewModel::refreshModels) { Text("Refresh models") }
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    TextButton(onClick = { viewModel.selectModel(null) }) { Text("Use auto") }
                }
                Text(
                    "Selected: " + (state.selectedModelId ?: "auto (provider routing)") +
                        (state.modelsRefreshedAt?.let {
                            " · updated " + DateFormat.getDateTimeInstance().format(Date(it))
                        } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                )
                state.models.forEach { model ->
                    val isChatCapable = model.id.equals("auto", ignoreCase = true) ||
                        model.supports(AICapability.CONTEXT_EXPLANATION) ||
                        model.supports(AICapability.TEXT_GENERATION)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(
                            selected = state.selectedModelId == model.id,
                            onClick = { viewModel.selectModel(model.id) },
                            enabled = isChatCapable,
                        )
                        Column {
                            Text(
                                model.displayNameOrUnknown() + if (!isChatCapable) " (Özel endpoint · Chat değil)" else "",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                model.capabilities.joinToString { "${it.capability}:${it.evidence}" }
                                    .ifEmpty { "no chat capability claims" },
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }

                Section("Privacy")
                ToggleRow(
                    "Cloud processing",
                    "Off = this action never sends anything over the network.",
                    state.cloudEnabled,
                    viewModel::setCloudEnabled,
                )
                ToggleRow(
                    "Send selected text only",
                    "Off = the containing sentence is added as context (still no full pages).",
                    state.sendSelectedOnly,
                    viewModel::setSendSelectedOnly,
                )
                ToggleRow(
                    "Show data preview before sending",
                    "Displays the exact text that will be transmitted.",
                    state.showDataPreview,
                    viewModel::setShowDataPreview,
                )
                ToggleRow(
                    "Remember consent",
                    "Skips the per-request preview. Revoking clears the local AI cache.",
                    state.rememberConsent,
                    viewModel::setRememberConsent,
                )
                Text(
                    "The whole PDF is never uploaded automatically. Reading works offline at all times.",
                    style = MaterialTheme.typography.bodySmall,
                )

                Section("Usage")
                Text("Requests made: ${state.requestCount}", style = MaterialTheme.typography.bodyMedium)
                Text("Tokens used (where reported): ${state.totalTokens}", style = MaterialTheme.typography.bodyMedium)
                Text("Cached answers: ${state.cacheEntries}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Provider costs and quotas may change; EVREN usage is subject to its terms.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = viewModel::clearAiCache) { Text("Clear AI cache") }

                Section("Advanced")
                Text("Request timeout: ${state.timeoutMs / 1000}s", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = state.timeoutMs.toFloat(),
                    onValueChange = { viewModel.setTimeoutMs(it.toLong()) },
                    valueRange = 5_000f..120_000f,
                )
                Text("Max output tokens: ${state.maxOutputTokens}", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = state.maxOutputTokens.toFloat(),
                    onValueChange = { viewModel.setMaxOutputTokens(it.toInt()) },
                    valueRange = 64f..4096f,
                )
                OutlinedTextField(
                    value = state.responseLanguage ?: "",
                    onValueChange = viewModel::setResponseLanguage,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("AI response language (BCP-47, blank = auto)") },
                )
                Text("Context length: ${state.contextLengthChars} chars", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = state.contextLengthChars.toFloat(),
                    onValueChange = { viewModel.setContextLengthChars(it.toInt()) },
                    valueRange = 0f..4000f,
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
    Text(title, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private val ProviderState.label: String get() = name