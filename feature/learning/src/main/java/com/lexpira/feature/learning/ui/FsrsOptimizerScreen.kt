package com.lexpira.feature.learning.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.learning.scheduler.SimulatedDayWorkload
import com.lexpira.feature.learning.FsrsOptimizerViewModel
import kotlin.math.roundToInt

/**
 * On-device FSRS-6 Parameter Optimizer, 90-Day Workload Simulator, and Multi-Preset Manager
 * (Phase 6.4).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FsrsOptimizerScreen(
    onBack: () -> Unit,
    viewModel: FsrsOptimizerViewModel = hiltViewModel(),
) {
    val strings = LocalAppStrings.current
    val eco = strings.learning.ecosystem
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var optimizedPresetName by remember { mutableStateOf("FSRS-6 Personalized") }
    var showNewPresetDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }
    var newPresetRetention by remember { mutableFloatStateOf(0.90f) }
    var newPresetNewPerDay by remember { mutableStateOf(20) }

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
                title = { Text(eco.optimizerTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. On-device FSRS-6 Parameter Optimizer
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(eco.optimizerTitle, style = MaterialTheme.typography.titleLarge)
                        }

                        val ready = state.activeReviewCount >= state.minReviewsRequired
                        Text(
                            text = if (ready) {
                                eco.optimizerStatusReady(state.activeReviewCount)
                            } else {
                                eco.optimizerStatusNeedMore(state.activeReviewCount, state.minReviewsRequired)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LinearProgressIndicator(
                            progress = {
                                (state.activeReviewCount.toFloat() / state.minReviewsRequired.coerceAtLeast(1).toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        if (state.optimizing) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                enabled = ready && !state.optimizing,
                                onClick = viewModel::runOptimization,
                            ) {
                                Text(eco.runOptimizerBtn)
                            }
                            OutlinedButton(
                                enabled = !state.optimizing,
                                onClick = viewModel::resetDefaultPresetParameters,
                            ) {
                                Icon(Icons.Default.Restore, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(eco.resetDefaultParamsBtn)
                            }
                        }

                        state.report?.let { rep ->
                            HorizontalDivider()
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = if (rep.improved) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = if (rep.improved) eco.optimizerImprovedBanner else eco.optimizerNoImprovementBanner,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                    Text(
                                        text = eco.optimizerBaselineMetrics(
                                            String.format(strings.locale, "%.4f", rep.baselineLogLoss),
                                            String.format(strings.locale, "%.4f", rep.baselineRmse),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Text(
                                        text = eco.optimizerNewMetrics(
                                            String.format(strings.locale, "%.4f", rep.optimizedLogLoss),
                                            String.format(strings.locale, "%.4f", rep.optimizedRmse),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (rep.improved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            if (rep.improved) {
                                OutlinedTextField(
                                    value = optimizedPresetName,
                                    onValueChange = { optimizedPresetName = it },
                                    label = { Text(eco.presetNameLabel) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                )
                                if (state.decks.isNotEmpty()) {
                                    Text(eco.selectDeckLabel, style = MaterialTheme.typography.labelLarge)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        state.decks.forEach { deck ->
                                            FilterChip(
                                                selected = state.selectedTargetDeckId == deck.id,
                                                onClick = { viewModel.selectTargetDeck(deck.id) },
                                                label = { Text(deck.title) },
                                            )
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = state.replayHistoryOnSave,
                                        onCheckedChange = viewModel::setReplayHistoryOnSave,
                                    )
                                    Text(eco.replayHistoryCheckbox, style = MaterialTheme.typography.bodyMedium)
                                }
                                Button(onClick = { viewModel.saveOptimizedAsPreset(optimizedPresetName) }) {
                                    Text(eco.saveOptimizedPresetBtn)
                                }
                            }
                        }
                    }
                }
            }

            // 2. 90-Day Workload Simulator
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(eco.simulatorSectionTitle, style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = eco.simulatorRetentionLabel((state.simulatorRetention * 100).roundToInt()),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Slider(
                            value = state.simulatorRetention,
                            onValueChange = viewModel::updateSimulatorRetention,
                            valueRange = 0.75f..0.97f,
                            steps = 21,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(5, 10, 20, 30).forEach { newPerDay ->
                                FilterChip(
                                    selected = state.simulatorNewPerDay == newPerDay,
                                    onClick = { viewModel.updateSimulatorNewPerDay(newPerDay) },
                                    label = { Text(strings.learning.settings.perDayChip(newPerDay)) },
                                )
                            }
                        }
                        state.simulation?.let { sim ->
                            WorkloadBarChart(
                                points = sim.dailyPoints,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp),
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    eco.simulatorAvgDaily(String.format(strings.locale, "%.1f", sim.averageDailyReviews)),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(eco.simulatorPeakDaily(sim.peakDailyReviews), style = MaterialTheme.typography.labelLarge)
                                Text(eco.simulatorTotal90d(sim.totalReviewsInHorizon), style = MaterialTheme.typography.labelLarge)
                                Text(
                                    eco.simulatorRetainedEnd(sim.estimatedRetainedCardsAtEnd),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }

            // 3. Scheduler Presets CRUD
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(eco.presetsSectionTitle, style = MaterialTheme.typography.titleLarge)
                            OutlinedButton(onClick = { showNewPresetDialog = true }) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text(eco.newPresetBtn)
                            }
                        }
                        state.presets.forEach { preset ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                tonalElevation = 1.dp,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(preset.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "${preset.configuration.schedulerVersion.id} · ${(preset.configuration.desiredRetention * 100).roundToInt()}% · ${preset.configuration.parametersVersion}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (!preset.isDefault) {
                                        IconButton(onClick = { viewModel.deletePreset(preset.id) }) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = strings.common.delete,
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewPresetDialog) {
        AlertDialog(
            onDismissRequest = { showNewPresetDialog = false },
            title = { Text(eco.newPresetBtn) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newPresetName,
                        onValueChange = { newPresetName = it },
                        label = { Text(eco.presetNameLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(eco.simulatorRetentionLabel((newPresetRetention * 100).roundToInt()), style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = newPresetRetention,
                        onValueChange = { newPresetRetention = it },
                        valueRange = 0.75f..0.97f,
                        steps = 21,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(10, 20, 30, 50).forEach { n ->
                            FilterChip(
                                selected = newPresetNewPerDay == n,
                                onClick = { newPresetNewPerDay = n },
                                label = { Text(strings.learning.settings.perDayChip(n)) },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = newPresetName.isNotBlank(),
                    onClick = {
                        viewModel.createCustomPreset(
                            name = newPresetName,
                            desiredRetention = ((newPresetRetention * 100).roundToInt() / 100.0),
                            newPerDay = newPresetNewPerDay,
                        )
                        newPresetName = ""
                        showNewPresetDialog = false
                    },
                ) { Text(strings.common.save) }
            },
            dismissButton = {
                TextButton(onClick = { showNewPresetDialog = false }) { Text(strings.common.cancel) }
            },
        )
    }
}

@Composable
private fun WorkloadBarChart(
    points: List<SimulatedDayWorkload>,
    modifier: Modifier = Modifier,
) {
    val dueColor = MaterialTheme.colorScheme.primary
    val newColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            if (points.isEmpty()) return@Canvas
            val maxTotal = (points.maxOfOrNull { it.totalReviews } ?: 1).coerceAtLeast(1).toFloat()
            val barSlot = size.width / points.size.toFloat()
            val barWidth = (barSlot * 0.72f).coerceAtLeast(1.5f)

            // Subtle horizontal guide lines
            drawLine(gridColor.copy(alpha = 0.4f), Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
            drawLine(gridColor.copy(alpha = 0.25f), Offset(0f, size.height * 0.5f), Offset(size.width, size.height * 0.5f), strokeWidth = 1f)

            points.forEachIndexed { idx, pt ->
                val x = idx * barSlot
                val dueH = (pt.dueReviews / maxTotal) * size.height
                val newH = (pt.newCardsIntroduced / maxTotal) * size.height
                if (dueH > 0f) {
                    drawRect(
                        color = dueColor,
                        topLeft = Offset(x, size.height - dueH),
                        size = Size(barWidth, dueH),
                    )
                }
                if (newH > 0f) {
                    drawRect(
                        color = newColor,
                        topLeft = Offset(x, size.height - dueH - newH),
                        size = Size(barWidth, newH),
                    )
                }
            }
        }
    }
}
