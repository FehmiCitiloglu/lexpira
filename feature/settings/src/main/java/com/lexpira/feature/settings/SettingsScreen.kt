package com.lexpira.feature.settings

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.common.audio.OfflineSpeechEngine
import com.lexpira.core.common.audio.SpeechStatus
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.preferences.AppThemeMode
import com.lexpira.core.common.preferences.HoverButtonScrollMode
import com.lexpira.core.common.preferences.SPenButtonAction
import com.lexpira.core.designsystem.LocalAppStrings
import kotlin.math.roundToInt

/**
 * Settings: language, app theme, reading appearance defaults, automatic night PDF theme,
 * unified offline speech settings, document storage, privacy controls, and stylus diagnostics.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenStylusDiagnostics: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenBackupAndSync: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsState()
    val speechStatus by viewModel.speechStatus.collectAsState()
    val strings = LocalAppStrings.current

    var speechRateSlider by remember(prefs.ttsSpeechRate) {
        mutableFloatStateOf(prefs.ttsSpeechRate)
    }
    val enVoices = remember(speechStatus) {
        if (speechStatus == SpeechStatus.READY) viewModel.availableOfflineVoices("en") else emptyList()
    }
    val trVoices = remember(speechStatus) {
        if (speechStatus == SpeechStatus.READY) viewModel.availableOfflineVoices("tr") else emptyList()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                    }
                },
                title = { Text(strings.settings.title) },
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
            SectionTitle(strings.settings.languageSection)
            Text(strings.settings.languageTitle, style = MaterialTheme.typography.bodyLarge)
            Text(strings.settings.languageSubtitle, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppLanguage.entries.forEach { option ->
                    FilterChip(
                        selected = prefs.appLanguage == option,
                        onClick = { viewModel.setAppLanguage(option) },
                        label = { Text(strings.languageOptionLabel(option)) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.appThemeSection)
            Text(strings.settings.appThemeSubtitle, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppThemeMode.entries.forEach { mode ->
                    val label = when (mode) {
                        AppThemeMode.SYSTEM -> strings.settings.appThemeSystem
                        AppThemeMode.LIGHT -> strings.settings.appThemeLight
                        AppThemeMode.DARK -> strings.settings.appThemeDark
                    }
                    FilterChip(
                        selected = prefs.appThemeMode == mode,
                        onClick = { viewModel.setAppThemeMode(mode) },
                        label = { Text(label) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.readingAppearanceSection)
            Text(
                strings.settings.readingAppearanceHint,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            Column(modifier = Modifier.selectableGroup()) {
                SettingsViewModel.APPEARANCES.forEach { appearance ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = prefs.globalAppearanceId == appearance.id,
                                role = Role.RadioButton,
                                onClick = { viewModel.setGlobalAppearance(appearance.id) },
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = prefs.globalAppearanceId == appearance.id,
                            onClick = null,
                        )
                        Text(
                            strings.appearanceName(appearance.id, appearance.displayName),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(strings.settings.autoNightPdfTitle, style = MaterialTheme.typography.bodyLarge)
            Text(strings.settings.autoNightPdfSubtitle, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = prefs.autoNightAppearanceId == null,
                    onClick = { viewModel.setAutoNightAppearance(null) },
                    label = { Text(strings.settings.autoNightPdfOff) },
                )
                SettingsViewModel.DARK_APPEARANCES.forEach { preset ->
                    FilterChip(
                        selected = prefs.autoNightAppearanceId == preset.id,
                        onClick = { viewModel.setAutoNightAppearance(preset.id) },
                        label = { Text(strings.appearanceName(preset.id, preset.displayName)) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.speechSection)
            Text(strings.settings.speechSubtitle, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Text(
                strings.settings.speechRateLabel(String.format(strings.locale, "%.2f", speechRateSlider)),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = speechRateSlider,
                onValueChange = { raw ->
                    speechRateSlider = ((raw * 20f).roundToInt() / 20f)
                        .coerceIn(OfflineSpeechEngine.MIN_SPEECH_RATE, OfflineSpeechEngine.MAX_SPEECH_RATE)
                },
                onValueChangeFinished = { viewModel.setTtsSpeechRate(speechRateSlider) },
                valueRange = OfflineSpeechEngine.MIN_SPEECH_RATE..OfflineSpeechEngine.MAX_SPEECH_RATE,
            )
            Text(strings.settings.speechVoiceEnLabel, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            if (enVoices.isEmpty()) {
                Text(
                    strings.settings.speechNoOfflineVoices,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = prefs.ttsPreferredVoiceEn == null,
                        onClick = { viewModel.setTtsPreferredVoice("en", null) },
                        label = { Text(strings.settings.speechVoiceSystemDefault) },
                    )
                    enVoices.take(8).forEach { voice ->
                        FilterChip(
                            selected = prefs.ttsPreferredVoiceEn == voice.id,
                            onClick = { viewModel.setTtsPreferredVoice("en", voice.id) },
                            label = { Text(voice.displayName) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(strings.settings.speechVoiceTrLabel, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            if (trVoices.isEmpty()) {
                Text(
                    strings.settings.speechNoOfflineVoices,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = prefs.ttsPreferredVoiceTr == null,
                        onClick = { viewModel.setTtsPreferredVoice("tr", null) },
                        label = { Text(strings.settings.speechVoiceSystemDefault) },
                    )
                    trVoices.take(8).forEach { voice ->
                        FilterChip(
                            selected = prefs.ttsPreferredVoiceTr == voice.id,
                            onClick = { viewModel.setTtsPreferredVoice("tr", voice.id) },
                            label = { Text(voice.displayName) },
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.documentsSection)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.copyImportedTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        strings.settings.copyImportedSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    modifier = Modifier.semantics { contentDescription = strings.settings.copyImportedTitle },
                    checked = prefs.copyImportedDocuments,
                    onCheckedChange = viewModel::setCopyImportedDocuments,
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.backupSyncSection)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenBackupAndSync)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.backupSyncRowTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        strings.settings.backupSyncRowSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(strings.common.open, style = MaterialTheme.typography.labelLarge)
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.privacySection)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.hoverPreviewTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        strings.settings.hoverPreviewSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = prefs.hoverPreviewEnabled,
                    modifier = Modifier.semantics { contentDescription = strings.settings.hoverPreviewDesc },
                    onCheckedChange = viewModel::setHoverPreviewEnabled,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAiSettings)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.aiProviderTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        strings.settings.aiProviderSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(strings.common.open, style = MaterialTheme.typography.labelLarge)
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.inputDevicesSection)
            Text(strings.settings.sPenButtonActionTitle, style = MaterialTheme.typography.bodyLarge)
            Text(strings.settings.sPenButtonActionSubtitle, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SPenButtonAction.entries.forEach { actionOption ->
                    val label = when (actionOption) {
                        SPenButtonAction.ERASER -> strings.settings.sPenActionEraser
                        SPenButtonAction.LASSO -> strings.settings.sPenActionLasso
                        SPenButtonAction.TEXT_SELECT -> strings.settings.sPenActionTextSelect
                        SPenButtonAction.TOGGLE_LAST_BRUSH -> strings.settings.sPenActionToggleLastBrush
                        SPenButtonAction.QUICK_TRANSLATE -> strings.settings.sPenActionQuickTranslate
                    }
                    FilterChip(
                        selected = prefs.sPenButtonAction == actionOption,
                        onClick = { viewModel.setSPenButtonAction(actionOption) },
                        label = { Text(label) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.holdToSnapTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(strings.settings.holdToSnapSubtitle, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    modifier = Modifier.semantics { contentDescription = strings.settings.holdToSnapTitle },
                    checked = prefs.holdToSnapEnabled,
                    onCheckedChange = viewModel::setHoldToSnapEnabled,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.sPenAirActionsTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(strings.settings.sPenAirActionsSubtitle, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    modifier = Modifier.semantics { contentDescription = strings.settings.sPenAirActionsTitle },
                    checked = prefs.sPenAirActionsEnabled,
                    onCheckedChange = viewModel::setSPenAirActionsEnabled,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(strings.settings.hoverButtonScrollTitle, style = MaterialTheme.typography.bodyLarge)
            Text(strings.settings.hoverButtonScrollSubtitle, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                HoverButtonScrollMode.entries.forEach { modeOption ->
                    val label = when (modeOption) {
                        HoverButtonScrollMode.OFF -> strings.settings.hoverButtonScrollOff
                        HoverButtonScrollMode.ZONE_TAP_HOLD -> strings.settings.hoverButtonScrollZoneTapHold
                        HoverButtonScrollMode.HOVER_DRAG_PAN -> strings.settings.hoverButtonScrollDragPan
                    }
                    FilterChip(
                        selected = prefs.hoverButtonScrollMode == modeOption,
                        onClick = { viewModel.setHoverButtonScrollMode(modeOption) },
                        label = { Text(label) },
                    )
                }
            }
            if (prefs.hoverButtonScrollMode != HoverButtonScrollMode.OFF) {
                Spacer(Modifier.height(8.dp))
                if (prefs.hoverButtonScrollMode == HoverButtonScrollMode.ZONE_TAP_HOLD) {
                    Text(strings.settings.hoverButtonScrollStepTitle, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(0.20f to "20%", 0.35f to "35%", 0.50f to "50%", 0.75f to "75%").forEach { (frac, label) ->
                            FilterChip(
                                selected = kotlin.math.abs(prefs.hoverButtonScrollStepFraction - frac) < 0.05f,
                                onClick = { viewModel.setHoverButtonScrollStepFraction(frac) },
                                label = { Text(label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                var hoverSpeedSlider by remember(prefs.hoverButtonScrollSpeed) {
                    mutableFloatStateOf(prefs.hoverButtonScrollSpeed)
                }
                Text(
                    strings.settings.hoverButtonScrollSpeedLabel(
                        String.format(strings.locale, "%.1f", hoverSpeedSlider),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = hoverSpeedSlider,
                    onValueChange = { raw -> hoverSpeedSlider = ((raw * 10f).roundToInt() / 10f).coerceIn(0.3f, 2.0f) },
                    onValueChangeFinished = { viewModel.setHoverButtonScrollSpeed(hoverSpeedSlider) },
                    valueRange = 0.3f..2.0f,
                )
                Text(
                    strings.settings.hoverButtonScrollAirCommandTip,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenStylusDiagnostics)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.stylusDiagnosticsTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        strings.settings.stylusDiagnosticsSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(strings.common.open, style = MaterialTheme.typography.labelLarge)
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            val isTrSettings = strings.language == AppLanguage.TURKISH
            SectionTitle(if (isTrSettings) "Çevrimdışı OCR & Taranmış PDF" else "On-Device OCR & Scanned PDFs")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isTrSettings) "Taranmış PDF'lerde Yerel Metin Seçimi (PdfView OCR)" else "Scanned PDF Text Selection (PdfView OCR)",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        if (isTrSettings) {
                            "Yalnızca cihaz içi Google dil araçları onayı verildiğinde çalışır; metin sunucuya gönderilmez."
                        } else {
                            "Runs strictly on-device when ML Kit consent is granted; never uploads pages."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = prefs.pdfViewOcrEnabled,
                    onCheckedChange = viewModel::setPdfViewOcrEnabled,
                )
            }
            Text(
                if (isTrSettings) "OCR Alfabe / Betik (Script)" else "OCR Script",
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("LATIN" to "Latin (EN/TR/EU)", "CHINESE" to "Chinese", "DEVANAGARI" to "Devanagari", "JAPANESE" to "Japanese", "KOREAN" to "Korean").forEach { (code, label) ->
                    FilterChip(
                        selected = prefs.ocrScript.equals(code, ignoreCase = true),
                        onClick = { viewModel.setOcrScript(code) },
                        label = { Text(label) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.aboutSection)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAbout)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    strings.settings.privacyAiDisclosureBtn,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Text(strings.common.open, style = MaterialTheme.typography.labelLarge)
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}
