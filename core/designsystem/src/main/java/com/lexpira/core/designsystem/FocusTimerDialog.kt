package com.lexpira.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.timer.FocusTimerPreset
import com.lexpira.core.common.timer.FocusTimerState

/** Formats a duration in milliseconds into a calm human-readable label (e.g. `1h 18m` or `1s 18dk`). */
fun formatCalmDuration(durationMs: Long, language: AppLanguage): String {
    val totalMinutes = (durationMs / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (language == AppLanguage.TURKISH) {
        when {
            hours > 0 && minutes > 0 -> "${hours}sa ${minutes}dk"
            hours > 0 -> "${hours}sa"
            else -> "${minutes}dk"
        }
    } else {
        when {
            hours > 0 && minutes > 0 -> "${hours}h ${minutes}m"
            hours > 0 -> "${hours}h"
            else -> "${minutes}m"
        }
    }
}

/** Compact calm focus timer status pill (clickable to open controls). */
@Composable
fun FocusTimerPill(
    state: FocusTimerState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = if (state.running) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Timer,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (state.running) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = if (state.active) state.formattedRemaining() else strings.library.v2.focusTimerBtn,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (state.running) FontWeight.SemiBold else FontWeight.Medium,
                color = if (state.running) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

/** Calm, guilt-free reading / Pomodoro timer dialog shared by Library and Reader. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusTimerDialog(
    state: FocusTimerState,
    onSelectPreset: (FocusTimerPreset) -> Unit,
    onTogglePlayPause: () -> Unit,
    onReset: () -> Unit,
    onStopAndDismiss: () -> Unit,
    onCloseDialog: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2

    AlertDialog(
        onDismissRequest = onCloseDialog,
        title = { Text(v2.focusTimerTitle) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = v2.focusTimerSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Text(
                    text = state.formattedRemaining(),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )

                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )

                if (state.justCompleted) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = v2.focusTimerDoneBanner,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val presets = listOf(
                        FocusTimerPreset.SPRINT_15 to v2.focusPresetSprint,
                        FocusTimerPreset.POMODORO_25 to v2.focusPresetPomodoro,
                        FocusTimerPreset.DEEP_READ_45 to v2.focusPresetDeepRead,
                        FocusTimerPreset.SHORT_BREAK_5 to v2.focusPresetBreak,
                    )
                    presets.forEach { (preset, label) ->
                        FilterChip(
                            selected = state.preset == preset,
                            onClick = { onSelectPreset(preset) },
                            label = { Text(label) },
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(onClick = onTogglePlayPause) {
                        Icon(
                            imageVector = if (state.running) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.running) v2.focusTimerPause else v2.focusTimerStart)
                    }
                    OutlinedButton(onClick = onReset) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(v2.focusTimerReset)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCloseDialog) {
                Text(strings.common.close)
            }
        },
        dismissButton = if (state.active) {
            {
                TextButton(onClick = {
                    onStopAndDismiss()
                    onCloseDialog()
                }) {
                    Text(strings.common.clear)
                }
            }
        } else {
            null
        },
    )
}
