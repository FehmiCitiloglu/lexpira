package com.lexpira.feature.learning.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.learning.audio.AndroidPronunciationService
import com.lexpira.core.common.audio.SpeechStatus
import com.lexpira.core.learning.domain.ExportFormat
import com.lexpira.core.learning.interoperability.anki.AnkiTextExporter
import com.lexpira.core.learning.interoperability.backup.RestoreConflictPolicy
import com.lexpira.core.learning.scheduler.ReviewOrder
import com.lexpira.feature.learning.LearningFormatters
import com.lexpira.feature.learning.VocabularyStudioViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LearningSettingsAndExportScreen(
    onBack: () -> Unit,
    onOpenOptimizer: () -> Unit = {},
    viewModel: VocabularyStudioViewModel = hiltViewModel(),
) {
    val strings = LocalAppStrings.current
    val st = strings.learning.settings
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var showAdvancedFsrs by remember { mutableStateOf(false) }
    var showAnkiGuide by remember { mutableStateOf(false) }
    var notificationPermissionDeniedNote by remember { mutableStateOf(false) }
    var pendingReplaceAllJson by remember { mutableStateOf<String?>(null) }

    val speech = remember(context) { AndroidPronunciationService(context) }
    val speechStatus by speech.status.collectAsState()
    DisposableEffect(speech) { onDispose { speech.shutdown() } }

    val enVoices = remember(speechStatus) {
        if (speechStatus == SpeechStatus.READY) speech.availableVoices("en", offlineOnly = true) else emptyList()
    }
    val trVoices = remember(speechStatus) {
        if (speechStatus == SpeechStatus.READY) speech.availableVoices("tr", offlineOnly = true) else emptyList()
    }

    val defaultPreset = state.presets.firstOrNull { it.isDefault } ?: state.presets.firstOrNull()
    var retentionSlider by remember(defaultPreset?.configuration?.desiredRetention) {
        mutableFloatStateOf((defaultPreset?.configuration?.desiredRetention ?: 0.90).toFloat())
    }
    var ttsRateSlider by remember(state.settings.ttsSpeechRate) {
        mutableFloatStateOf(state.settings.ttsSpeechRate)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            notificationPermissionDeniedNote = false
            viewModel.updateLearningSettings { it.copy(remindersEnabled = true) }
        } else {
            notificationPermissionDeniedNote = true
            viewModel.updateLearningSettings { it.copy(remindersEnabled = false) }
        }
    }

    val saveExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val pending = state.latestExport ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(pending.binaryContent ?: pending.content.toByteArray(Charsets.UTF_8))
                }
            }
        }
        viewModel.clearLatestExport()
    }

    val importApkgLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return@rememberLauncherForActivityResult
        viewModel.importApkg(bytes)
    }

    val importCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull() ?: return@rememberLauncherForActivityResult
        val delimiter = if (text.lineSequence().firstOrNull { !it.startsWith("#") }?.contains('\t') == true) '\t' else ','
        viewModel.importDelimited(text, delimiter)
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull() ?: return@rememberLauncherForActivityResult
        viewModel.validateBackupJson(text)
    }

    LaunchedEffect(state.latestExport) {
        state.latestExport?.let { export ->
            saveExportLauncher.launch(export.suggestedFileName)
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(st.settingsExportTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Core Scheduling & Study Preferences
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(st.fsrsSectionTitle, style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = st.fsrsPinnedInfo(
                                defaultPreset?.configuration?.schedulerVersion?.id ?: "FSRS-6.1.0",
                                defaultPreset?.configuration?.parametersVersion ?: "fsrs-6.1.0-default",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = st.desiredRetentionLabel((retentionSlider * 100).roundToInt()),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Slider(
                            value = retentionSlider,
                            onValueChange = { retentionSlider = it },
                            onValueChangeFinished = {
                                val rounded = (retentionSlider * 100).roundToInt() / 100.0
                                defaultPreset?.let { preset ->
                                    viewModel.savePreset(
                                        preset.copy(configuration = preset.configuration.copy(desiredRetention = rounded)),
                                    )
                                }
                            },
                            valueRange = 0.80f..0.97f,
                            steps = 16,
                        )

                        SettingSwitchRow(
                            title = st.buryNewSiblingsTitle,
                            subtitle = st.buryNewSiblingsSubtitle,
                            checked = defaultPreset?.configuration?.buryNewSiblings ?: true,
                            onCheckedChange = { enabled ->
                                defaultPreset?.let { preset ->
                                    viewModel.savePreset(
                                        preset.copy(configuration = preset.configuration.copy(buryNewSiblings = enabled)),
                                    )
                                }
                            },
                        )
                        SettingSwitchRow(
                            title = st.buryReviewSiblingsTitle,
                            subtitle = st.buryReviewSiblingsSubtitle,
                            checked = defaultPreset?.configuration?.buryReviewSiblings ?: true,
                            onCheckedChange = { enabled ->
                                defaultPreset?.let { preset ->
                                    viewModel.savePreset(
                                        preset.copy(configuration = preset.configuration.copy(buryReviewSiblings = enabled)),
                                    )
                                }
                            },
                        )
                        SettingSwitchRow(
                            title = st.spenStylusOnlyTitle,
                            subtitle = st.spenStylusOnlySubtitle,
                            checked = state.settings.spenStylusOnlyDefault,
                            onCheckedChange = { enabled ->
                                viewModel.updateLearningSettings { it.copy(spenStylusOnlyDefault = enabled) }
                            },
                        )
                        SettingSwitchRow(
                            title = st.offlineStudyModeTitle,
                            subtitle = st.offlineStudyModeSubtitle,
                            checked = state.settings.offlineOnlyStudyMode,
                            onCheckedChange = { enabled ->
                                viewModel.updateLearningSettings { it.copy(offlineOnlyStudyMode = enabled) }
                            },
                        )

                        // Collapsible Advanced FSRS Settings
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = onOpenOptimizer) {
                                Icon(Icons.Default.Tune, contentDescription = null)
                                Text(strings.learning.ecosystem.openOptimizerBtn, modifier = Modifier.padding(start = 6.dp))
                            }
                            TextButton(onClick = { showAdvancedFsrs = !showAdvancedFsrs }) {
                                Icon(if (showAdvancedFsrs) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                                Text(if (showAdvancedFsrs) st.hideAdvancedFsrsBtn else st.showAdvancedFsrsBtn)
                            }
                        }

                        if (showAdvancedFsrs && defaultPreset != null) {
                            HorizontalDivider()
                            val cfg = defaultPreset.configuration
                            Text(st.dailyNewLimitLabel(cfg.newCardsPerDay), style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(10, 20, 30, 50).forEach { limit ->
                                    FilterChip(
                                        selected = cfg.newCardsPerDay == limit,
                                        onClick = {
                                            viewModel.savePreset(defaultPreset.copy(configuration = cfg.copy(newCardsPerDay = limit)))
                                        },
                                        label = { Text(st.perDayChip(limit)) },
                                    )
                                }
                            }
                            Text(st.maxReviewsLimitLabel(cfg.maxReviewsPerDay), style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(50, 100, 200, 400).forEach { limit ->
                                    FilterChip(
                                        selected = cfg.maxReviewsPerDay == limit,
                                        onClick = {
                                            viewModel.savePreset(defaultPreset.copy(configuration = cfg.copy(maxReviewsPerDay = limit)))
                                        },
                                        label = { Text(st.perDayChip(limit)) },
                                    )
                                }
                            }
                            Text(st.reviewOrderingHeading, style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ReviewOrder.entries.forEach { order ->
                                    FilterChip(
                                        selected = cfg.reviewOrder == order,
                                        onClick = {
                                            viewModel.savePreset(defaultPreset.copy(configuration = cfg.copy(reviewOrder = order)))
                                        },
                                        label = { Text(LearningFormatters.reviewOrderLabel(order, strings)) },
                                    )
                                }
                            }
                            Text(
                                text = st.fsrsStepsSummary(
                                    cfg.learningStepsSeconds.joinToString { strings.learning.common.intervalMinutes(it / 60L) },
                                    cfg.relearningStepsSeconds.joinToString { strings.learning.common.intervalMinutes(it / 60L) },
                                    cfg.maximumIntervalDays,
                                    cfg.dayStartHour,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            HorizontalDivider()
                            Text(st.enabledTemplatesHeading, style = MaterialTheme.typography.titleSmall)
                            state.templates.forEach { tpl ->
                                SettingSwitchRow(
                                    title = LearningFormatters.cardTypeLabel(tpl.cardType, strings),
                                    subtitle = tpl.name,
                                    checked = tpl.enabled,
                                    onCheckedChange = { enabled -> viewModel.setTemplateEnabled(tpl.id, enabled) },
                                )
                            }
                        }
                    }
                }
            }

            // Offline Pronunciation (TTS)
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(st.ttsSectionTitle, style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = st.ttsSpeechRateLabel(String.format(strings.locale, "%.2f", ttsRateSlider)),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Slider(
                            value = ttsRateSlider,
                            onValueChange = { ttsRateSlider = it },
                            onValueChangeFinished = {
                                val snapped = ((ttsRateSlider * 20f).roundToInt() / 20f)
                                    .coerceIn(AndroidPronunciationService.MIN_SPEECH_RATE, AndroidPronunciationService.MAX_SPEECH_RATE)
                                ttsRateSlider = snapped
                                viewModel.updateLearningSettings { it.copy(ttsSpeechRate = snapped) }
                            },
                            valueRange = AndroidPronunciationService.MIN_SPEECH_RATE..AndroidPronunciationService.MAX_SPEECH_RATE,
                            steps = 19,
                        )

                        Text(st.ttsVoiceEnLabel, style = MaterialTheme.typography.labelLarge)
                        if (enVoices.isEmpty()) {
                            Text(
                                text = st.ttsNoOfflineVoices,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = state.settings.ttsPreferredVoiceEn == null,
                                    onClick = { viewModel.updateLearningSettings { it.copy(ttsPreferredVoiceEn = null) } },
                                    label = { Text(st.ttsVoiceDefault) },
                                )
                                enVoices.forEach { voice ->
                                    FilterChip(
                                        selected = state.settings.ttsPreferredVoiceEn == voice.id,
                                        onClick = { viewModel.updateLearningSettings { it.copy(ttsPreferredVoiceEn = voice.id) } },
                                        label = { Text(voice.displayName) },
                                    )
                                }
                            }
                        }

                        Text(st.ttsVoiceTrLabel, style = MaterialTheme.typography.labelLarge)
                        if (trVoices.isEmpty()) {
                            Text(
                                text = st.ttsNoOfflineVoices,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = state.settings.ttsPreferredVoiceTr == null,
                                    onClick = { viewModel.updateLearningSettings { it.copy(ttsPreferredVoiceTr = null) } },
                                    label = { Text(st.ttsVoiceDefault) },
                                )
                                trVoices.forEach { voice ->
                                    FilterChip(
                                        selected = state.settings.ttsPreferredVoiceTr == voice.id,
                                        onClick = { viewModel.updateLearningSettings { it.copy(ttsPreferredVoiceTr = voice.id) } },
                                        label = { Text(voice.displayName) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Optional Study Reminders (WorkManager, no exact alarms, respectful quiet hours)
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(st.remindersSectionTitle, style = MaterialTheme.typography.titleLarge)
                        SettingSwitchRow(
                            title = st.dailyReminderTitle,
                            subtitle = st.dailyReminderSubtitle,
                            checked = state.settings.remindersEnabled,
                            onCheckedChange = { turnOn ->
                                if (turnOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.updateLearningSettings { it.copy(remindersEnabled = turnOn) }
                                }
                            },
                        )
                        if (notificationPermissionDeniedNote) {
                            Text(
                                text = st.notificationDeniedNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (state.settings.remindersEnabled) {
                            Text(
                                text = st.reminderSummaryLine(
                                    "%02d:%02d".format(state.settings.reminderHour, state.settings.reminderMinute),
                                    state.settings.quietHoursStartHour,
                                    state.settings.quietHoursEndHour,
                                    state.settings.reminderFrequencyDays,
                                    state.settings.reminderMinDueCards,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(9, 13, 19, 20).forEach { hr ->
                                    FilterChip(
                                        selected = state.settings.reminderHour == hr,
                                        onClick = { viewModel.updateLearningSettings { it.copy(reminderHour = hr, reminderMinute = 0) } },
                                        label = { Text("%02d:00".format(hr)) },
                                    )
                                }
                                listOf(1, 5, 10).forEach { minDue ->
                                    FilterChip(
                                        selected = state.settings.reminderMinDueCards == minDue,
                                        onClick = { viewModel.updateLearningSettings { it.copy(reminderMinDueCards = minDue) } },
                                        label = { Text(st.minDueChip(minDue)) },
                                    )
                                }
                                FilterChip(
                                    selected = state.settings.reminderLanguage == "en",
                                    onClick = { viewModel.updateLearningSettings { it.copy(reminderLanguage = "en") } },
                                    label = { Text(strings.dictionary.langEnglish) },
                                )
                                FilterChip(
                                    selected = state.settings.reminderLanguage == "tr",
                                    onClick = { viewModel.updateLearningSettings { it.copy(reminderLanguage = "tr") } },
                                    label = { Text(strings.dictionary.langTurkish) },
                                )
                            }

                            Text(st.quietHoursLabel, style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(21 to 7, 22 to 8, 23 to 8, 0 to 0).forEach { (qStart, qEnd) ->
                                    FilterChip(
                                        selected = state.settings.quietHoursStartHour == qStart &&
                                            state.settings.quietHoursEndHour == qEnd,
                                        onClick = {
                                            viewModel.updateLearningSettings {
                                                it.copy(quietHoursStartHour = qStart, quietHoursEndHour = qEnd)
                                            }
                                        },
                                        label = {
                                            Text(if (qStart == qEnd) strings.common.none else st.quietHoursChip(qStart, qEnd))
                                        },
                                    )
                                }
                            }

                            Text(st.reminderFrequencyLabel, style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(1, 2, 3, 7).forEach { freqDays ->
                                    FilterChip(
                                        selected = state.settings.reminderFrequencyDays == freqDays,
                                        onClick = {
                                            viewModel.updateLearningSettings { it.copy(reminderFrequencyDays = freqDays) }
                                        },
                                        label = { Text(st.reminderEveryDaysChip(freqDays)) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Anki, CSV/TSV & Learning Backup/Restore
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(st.ankiBackupSectionTitle, style = MaterialTheme.typography.titleLarge)
                            IconButton(onClick = { showAnkiGuide = true }) {
                                Icon(Icons.Default.HelpOutline, contentDescription = st.ankiGuideDesc)
                            }
                        }
                        Text(
                            text = st.ankiExportNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(st.exportHeading, style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.exportData(ExportFormat.CSV) }) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Text("CSV", modifier = Modifier.padding(start = 6.dp))
                            }
                            OutlinedButton(onClick = { viewModel.exportData(ExportFormat.TSV) }) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Text("TSV", modifier = Modifier.padding(start = 6.dp))
                            }
                            OutlinedButton(onClick = { viewModel.exportData(ExportFormat.ANKI_TEXT_BASIC) }) {
                                Text(st.ankiBasicBtn)
                            }
                            OutlinedButton(onClick = { viewModel.exportData(ExportFormat.ANKI_TEXT_REVERSED) }) {
                                Text(st.ankiReversedBtn)
                            }
                            OutlinedButton(onClick = { viewModel.exportData(ExportFormat.ANKI_TEXT_CLOZE) }) {
                                Text(st.ankiClozeBtn)
                            }
                            Button(onClick = { viewModel.exportData(ExportFormat.ANKI_APKG) }) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Text(strings.learning.ecosystem.ankiApkgExportBtn, modifier = Modifier.padding(start = 6.dp))
                            }
                            Button(onClick = { viewModel.exportData(ExportFormat.JSON_BACKUP) }) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Text(st.fullJsonBackupBtn, modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                        Text(
                            text = strings.learning.ecosystem.ankiApkgNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        HorizontalDivider()
                        Text(st.importRestoreHeading, style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { importApkgLauncher.launch(arrayOf("*/*")) }) {
                                Icon(Icons.Default.Upload, contentDescription = null)
                                Text(strings.learning.ecosystem.ankiApkgImportBtn, modifier = Modifier.padding(start = 6.dp))
                            }
                            OutlinedButton(onClick = { importCsvLauncher.launch(arrayOf("text/*", "*/*")) }) {
                                Icon(Icons.Default.Upload, contentDescription = null)
                                Text(st.importCsvTsvBtn, modifier = Modifier.padding(start = 6.dp))
                            }
                            Button(onClick = { restoreBackupLauncher.launch(arrayOf("application/json", "*/*")) }) {
                                Icon(Icons.Default.Upload, contentDescription = null)
                                Text(st.validateRestoreBackupBtn, modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAnkiGuide) {
        AlertDialog(
            onDismissRequest = { showAnkiGuide = false },
            title = { Text(st.ankiGuideDialogTitle) },
            text = { Text(AnkiTextExporter.importGuideMarkdown(), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { showAnkiGuide = false }) { Text(strings.common.close) } },
        )
    }

    state.pendingRestoreValidation?.let { (rawJson, report) ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRestoreValidation,
            title = { Text(if (report.valid) st.backupValidTitle else st.backupInvalidTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (report.valid) {
                        Text(st.backupSummaryLine(report.noteCount, report.cardCount, report.deckCount, report.reviewEventCount))
                        if (report.warnings.isNotEmpty()) {
                            Text(st.backupWarningsLine(report.warnings.joinToString("; ")), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(st.backupChoosePolicyHint, style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.confirmRestoreBackup(rawJson, RestoreConflictPolicy.SKIP_EXISTING) }) {
                                Text(st.policySkipExistingBtn)
                            }
                            Button(onClick = { viewModel.confirmRestoreBackup(rawJson, RestoreConflictPolicy.MERGE_KEEP_HISTORY) }) {
                                Text(st.policyMergeKeepHistoryBtn)
                            }
                            OutlinedButton(
                                onClick = { pendingReplaceAllJson = rawJson },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Text(st.policyReplaceAllBtn)
                            }
                        }
                    } else {
                        Text(report.errors.joinToString("\n"), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissRestoreValidation) {
                    Text(if (report.valid) strings.common.cancel else strings.common.close)
                }
            },
        )
    }

    pendingReplaceAllJson?.let { rawJson ->
        AlertDialog(
            onDismissRequest = { pendingReplaceAllJson = null },
            title = { Text(st.replaceAllWarningTitle) },
            text = { Text(st.replaceAllWarningBody) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingReplaceAllJson = null
                        viewModel.confirmRestoreBackup(rawJson, RestoreConflictPolicy.REPLACE_ALL)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(st.confirmReplaceAllBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingReplaceAllJson = null }) { Text(strings.common.cancel) }
            },
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = title },
        )
    }
}
