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
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import com.lexpira.core.learning.domain.ExportFormat
import com.lexpira.core.learning.interoperability.anki.AnkiTextExporter
import com.lexpira.core.learning.interoperability.backup.RestoreConflictPolicy
import com.lexpira.core.learning.scheduler.ReviewOrder
import com.lexpira.feature.learning.VocabularyStudioViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LearningSettingsAndExportScreen(
    onBack: () -> Unit,
    viewModel: VocabularyStudioViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var showAdvancedFsrs by remember { mutableStateOf(false) }
    var showAnkiGuide by remember { mutableStateOf(false) }
    var notificationPermissionDeniedNote by remember { mutableStateOf(false) }

    val defaultPreset = state.presets.firstOrNull { it.isDefault } ?: state.presets.firstOrNull()
    var retentionSlider by remember(defaultPreset?.configuration?.desiredRetention) {
        mutableFloatStateOf((defaultPreset?.configuration?.desiredRetention ?: 0.90).toFloat())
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
                    out.write(pending.content.toByteArray(Charsets.UTF_8))
                }
            }
        }
        viewModel.clearLatestExport()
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
                title = { Text("Learning Settings, Anki & Backup") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                        Text("Spaced Repetition (FSRS-6)", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "Pinned algorithm: ${defaultPreset?.configuration?.schedulerVersion?.id ?: "FSRS-6.1.0"} · Parameters: ${defaultPreset?.configuration?.parametersVersion ?: "fsrs-6.1.0-default"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Desired retention: ${(retentionSlider * 100).roundToInt()}% (recommended default: 90%)",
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
                            title = "Bury new sibling cards until next study day",
                            subtitle = "Prevents showing multiple cards from the same learning note back-to-back.",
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
                            title = "Bury review sibling cards until next study day",
                            subtitle = "Reduces answer spoilers between recognition, cloze, and reverse cards.",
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
                            title = "S Pen stylus-only writing on Study Pad",
                            subtitle = "Fingers scroll the card while S Pen writes on the handwriting answer pad.",
                            checked = state.settings.spenStylusOnlyDefault,
                            onCheckedChange = { enabled ->
                                viewModel.updateLearningSettings { it.copy(spenStylusOnlyDefault = enabled) }
                            },
                        )
                        SettingSwitchRow(
                            title = "Offline-only study mode",
                            subtitle = "Blocks all optional EVREN / remote AI card assistance during study.",
                            checked = state.settings.offlineOnlyStudyMode,
                            onCheckedChange = { enabled ->
                                viewModel.updateLearningSettings { it.copy(offlineOnlyStudyMode = enabled) }
                            },
                        )

                        // Collapsible Advanced FSRS Settings
                        TextButton(onClick = { showAdvancedFsrs = !showAdvancedFsrs }) {
                            Icon(if (showAdvancedFsrs) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                            Text(if (showAdvancedFsrs) "Hide Advanced FSRS & Template Options" else "Show Advanced FSRS & Template Options")
                        }

                        if (showAdvancedFsrs && defaultPreset != null) {
                            HorizontalDivider()
                            val cfg = defaultPreset.configuration
                            Text("Daily new cards limit: ${cfg.newCardsPerDay}", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(10, 20, 30, 50).forEach { limit ->
                                    FilterChip(
                                        selected = cfg.newCardsPerDay == limit,
                                        onClick = {
                                            viewModel.savePreset(defaultPreset.copy(configuration = cfg.copy(newCardsPerDay = limit)))
                                        },
                                        label = { Text("$limit / day") },
                                    )
                                }
                            }
                            Text("Maximum reviews/day: ${cfg.maxReviewsPerDay}", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(50, 100, 200, 400).forEach { limit ->
                                    FilterChip(
                                        selected = cfg.maxReviewsPerDay == limit,
                                        onClick = {
                                            viewModel.savePreset(defaultPreset.copy(configuration = cfg.copy(maxReviewsPerDay = limit)))
                                        },
                                        label = { Text("$limit / day") },
                                    )
                                }
                            }
                            Text("Review ordering", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ReviewOrder.entries.forEach { order ->
                                    FilterChip(
                                        selected = cfg.reviewOrder == order,
                                        onClick = {
                                            viewModel.savePreset(defaultPreset.copy(configuration = cfg.copy(reviewOrder = order)))
                                        },
                                        label = { Text(order.name.lowercase().replace('_', ' ')) },
                                    )
                                }
                            }
                            Text(
                                text = "Learning steps: ${cfg.learningStepsSeconds.joinToString { "${it / 60}m" }} · Relearning: ${cfg.relearningStepsSeconds.joinToString { "${it / 60}m" }} · Max interval: ${cfg.maximumIntervalDays}d · Study day rollover: ${cfg.dayStartHour}:00 local",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            HorizontalDivider()
                            Text("Enabled Card Templates (for new vocabulary)", style = MaterialTheme.typography.titleSmall)
                            state.templates.forEach { tpl ->
                                SettingSwitchRow(
                                    title = tpl.name,
                                    subtitle = tpl.cardType.name.lowercase().replace('_', ' '),
                                    checked = tpl.enabled,
                                    onCheckedChange = { enabled -> viewModel.setTemplateEnabled(tpl.id, enabled) },
                                )
                            }
                        }
                    }
                }
            }

            // Optional Study Reminders (WorkManager, no exact alarms, respectful quiet hours)
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Optional Review Reminders", style = MaterialTheme.typography.titleLarge)
                        SettingSwitchRow(
                            title = "Daily review reminder",
                            subtitle = "Neutral notification via WorkManager only when due cards meet your threshold. Never sent during quiet hours.",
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
                                text = "Notification permission was denied. Review sessions and offline scheduling still work normally without reminders.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (state.settings.remindersEnabled) {
                            Text(
                                text = "Preferred time: ${"%02d:%02d".format(state.settings.reminderHour, state.settings.reminderMinute)} · Quiet hours: ${state.settings.quietHoursStartHour}:00–${state.settings.quietHoursEndHour}:00 · Min due cards: ${state.settings.reminderMinDueCards}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(9, 13, 19, 20).forEach { hr ->
                                    FilterChip(
                                        selected = state.settings.reminderHour == hr,
                                        onClick = { viewModel.updateLearningSettings { it.copy(reminderHour = hr, reminderMinute = 0) } },
                                        label = { Text("${"%02d:00".format(hr)}") },
                                    )
                                }
                                listOf(1, 5, 10).forEach { minDue ->
                                    FilterChip(
                                        selected = state.settings.reminderMinDueCards == minDue,
                                        onClick = { viewModel.updateLearningSettings { it.copy(reminderMinDueCards = minDue) } },
                                        label = { Text("Min $minDue due") },
                                    )
                                }
                                FilterChip(
                                    selected = state.settings.reminderLanguage == "en",
                                    onClick = { viewModel.updateLearningSettings { it.copy(reminderLanguage = "en") } },
                                    label = { Text("English") },
                                )
                                FilterChip(
                                    selected = state.settings.reminderLanguage == "tr",
                                    onClick = { viewModel.updateLearningSettings { it.copy(reminderLanguage = "tr") } },
                                    label = { Text("Türkçe") },
                                )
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
                            Text("Anki Interoperability & Backup", style = MaterialTheme.typography.titleLarge)
                            IconButton(onClick = { showAnkiGuide = true }) {
                                Icon(Icons.Default.HelpOutline, contentDescription = "Anki import guide")
                            }
                        }
                        Text(
                            text = "All exports use UTF-8 without BOM and never include API credentials or private PDF bytes. Binary .apkg packaging is deferred until verified against a live Anki environment; use headered Anki TSV exports for full compatibility.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text("Export", style = MaterialTheme.typography.titleSmall)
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
                                Text("Anki Basic (.tsv)")
                            }
                            OutlinedButton(onClick = { viewModel.exportData(ExportFormat.ANKI_TEXT_REVERSED) }) {
                                Text("Anki Reversed (.tsv)")
                            }
                            OutlinedButton(onClick = { viewModel.exportData(ExportFormat.ANKI_TEXT_CLOZE) }) {
                                Text("Anki Cloze (.tsv)")
                            }
                            Button(onClick = { viewModel.exportData(ExportFormat.JSON_BACKUP) }) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Text("Full JSON Backup (with FSRS history)", modifier = Modifier.padding(start = 6.dp))
                            }
                        }

                        HorizontalDivider()
                        Text("Import & Restore", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { importCsvLauncher.launch(arrayOf("text/*", "*/*")) }) {
                                Icon(Icons.Default.Upload, contentDescription = null)
                                Text("Import CSV / TSV", modifier = Modifier.padding(start = 6.dp))
                            }
                            Button(onClick = { restoreBackupLauncher.launch(arrayOf("application/json", "*/*")) }) {
                                Icon(Icons.Default.Upload, contentDescription = null)
                                Text("Validate & Restore JSON Backup", modifier = Modifier.padding(start = 6.dp))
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
            title = { Text("Anki Import Guide") },
            text = { Text(AnkiTextExporter.importGuideMarkdown(), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { showAnkiGuide = false }) { Text("Close") } },
        )
    }

    state.pendingRestoreValidation?.let { (rawJson, report) ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRestoreValidation,
            title = { Text(if (report.valid) "Backup Dry-Run Validated" else "Backup Validation Failed") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (report.valid) {
                        Text("Notes: ${report.noteCount} · Cards: ${report.cardCount} · Decks: ${report.deckCount} · Review events: ${report.reviewEventCount}")
                        if (report.warnings.isNotEmpty()) {
                            Text("Warnings: ${report.warnings.joinToString("; ")}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Choose how to restore into your local database:", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(report.errors.joinToString("\n"), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                if (report.valid) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { viewModel.confirmRestoreBackup(rawJson, RestoreConflictPolicy.SKIP_EXISTING) }) {
                            Text("Skip Existing")
                        }
                        Button(onClick = { viewModel.confirmRestoreBackup(rawJson, RestoreConflictPolicy.MERGE_KEEP_HISTORY) }) {
                            Text("Merge & Keep History")
                        }
                    }
                } else {
                    TextButton(onClick = viewModel::dismissRestoreValidation) { Text("Close") }
                }
            },
            dismissButton = {
                if (report.valid) {
                    TextButton(onClick = viewModel::dismissRestoreValidation) { Text("Cancel") }
                }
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
