package com.lexpira.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lexpira.core.common.preferences.ExtendedMarginPref
import com.lexpira.core.common.preferences.ExtendedMarginPreset
import com.lexpira.core.common.preferences.ExtendedMarginSide
import com.lexpira.core.common.preferences.MarginPaperPattern
import com.lexpira.core.designsystem.LocalAppStrings

/**
 * Per-document Extended Virtual Margin configuration dialog:
 * - Margin width preset: `0%` (Off), `25%` (Medium), `40%` (Wide)
 * - Side: `RIGHT` or `LEFT` of the PDF page
 * - Paper guide: `PLAIN`, `RULED`, or `DOTTED`
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtendedMarginConfigDialog(
    config: ExtendedMarginPref,
    onUpdate: (ExtendedMarginPref) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.annotate.extendedMarginTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ExtendedMarginPreset.entries.forEach { preset ->
                        val label = when (preset) {
                            ExtendedMarginPreset.NONE -> strings.annotate.marginOff
                            ExtendedMarginPreset.MEDIUM -> strings.annotate.marginMedium
                            ExtendedMarginPreset.WIDE -> strings.annotate.marginWide
                        }
                        FilterChip(
                            selected = config.preset == preset,
                            onClick = { onUpdate(config.copy(preset = preset)) },
                            label = { Text(label) },
                        )
                    }
                }

                if (config.isEnabled) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ExtendedMarginSide.entries.forEach { side ->
                            val label = when (side) {
                                ExtendedMarginSide.RIGHT -> strings.annotate.marginSideRight
                                ExtendedMarginSide.LEFT -> strings.annotate.marginSideLeft
                            }
                            FilterChip(
                                selected = config.side == side,
                                onClick = { onUpdate(config.copy(side = side)) },
                                label = { Text(label) },
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MarginPaperPattern.entries.forEach { pattern ->
                            val label = when (pattern) {
                                MarginPaperPattern.PLAIN -> strings.annotate.marginPatternPlain
                                MarginPaperPattern.RULED -> strings.annotate.marginPatternRuled
                                MarginPaperPattern.DOTTED -> strings.annotate.marginPatternDotted
                            }
                            FilterChip(
                                selected = config.pattern == pattern,
                                onClick = { onUpdate(config.copy(pattern = pattern)) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.common.done)
            }
        },
    )
}

/**
 * Compact status pill shown unobtrusively when Extended Virtual Margin is enabled on a document,
 * letting the reader adjust width/pattern/side or disable it in one tap.
 */
@Composable
fun ExtendedMarginStatusPill(
    config: ExtendedMarginPref,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!config.isEnabled) return
    val strings = LocalAppStrings.current
    val pctLabel = when (config.preset) {
        ExtendedMarginPreset.MEDIUM -> "25%"
        ExtendedMarginPreset.WIDE -> "40%"
        ExtendedMarginPreset.NONE -> "0%"
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
        tonalElevation = 4.dp,
        modifier = modifier,
    ) {
        Text(
            text = "${strings.annotate.extendedMarginMenuLabel} · $pctLabel",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}
