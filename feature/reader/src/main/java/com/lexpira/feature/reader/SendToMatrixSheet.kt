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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lexpira.core.annotation.model.MatrixColumnId
import com.lexpira.core.annotation.model.MatrixId
import com.lexpira.core.annotation.model.SynthesisMatrixDetail
import com.lexpira.core.designsystem.LocalAppStrings

/** Pending highlight / selection payload being sent from the PDF reader into a synthesis matrix cell. */
internal data class PendingMatrixSend(
    val initialSnippet: String,
    val pageIndex: Int,
    val annotationId: String?,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SendToMatrixSheet(
    pending: PendingMatrixSend,
    matrices: List<SynthesisMatrixDetail>,
    onCreateDefaultMatrix: ((SynthesisMatrixDetail) -> Unit) -> Unit,
    onConfirm: (MatrixId, MatrixColumnId, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val w2 = strings.research.workspace2

    var selectedMatrixId by remember(matrices) { mutableStateOf(matrices.firstOrNull()?.matrix?.id) }
    val selectedMatrix = matrices.firstOrNull { it.matrix.id == selectedMatrixId } ?: matrices.firstOrNull()
    var selectedColumnId by remember(selectedMatrix?.matrix?.id, selectedMatrix?.columns) {
        mutableStateOf(selectedMatrix?.columns?.firstOrNull()?.id)
    }
    var snippet by remember(pending) {
        val clean = pending.initialSnippet.replace("\n", " ").trim()
        mutableStateOf(
            if (clean.isNotBlank()) "\"$clean\" (${strings.common.pageNumber(pending.pageIndex + 1)})" else "",
        )
    }

    LaunchedEffect(matrices) {
        if (selectedMatrixId == null && matrices.isNotEmpty()) {
            selectedMatrixId = matrices.first().matrix.id
            selectedColumnId = matrices.first().columns.firstOrNull()?.id
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.TableChart, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(w2.sendToMatrixTitle, style = MaterialTheme.typography.titleMedium)
            }

            if (matrices.isEmpty()) {
                Text(
                    text = w2.noMatricesYet,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = {
                        onCreateDefaultMatrix { created ->
                            selectedMatrixId = created.matrix.id
                            selectedColumnId = created.columns.firstOrNull()?.id
                        }
                    },
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(w2.newMatrixBtn)
                }
            } else {
                Text(w2.selectMatrixLabel, style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    matrices.forEach { detail ->
                        val isSelected = detail.matrix.id == selectedMatrix?.matrix?.id
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedMatrixId = detail.matrix.id
                                selectedColumnId = detail.columns.firstOrNull()?.id
                            },
                            label = { Text(detail.matrix.title) },
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onCreateDefaultMatrix { created ->
                                selectedMatrixId = created.matrix.id
                                selectedColumnId = created.columns.firstOrNull()?.id
                            }
                        },
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(w2.newMatrixBtn)
                    }
                }

                val cols = selectedMatrix?.columns.orEmpty()
                if (cols.isNotEmpty()) {
                    Text(w2.selectColumnLabel, style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        cols.forEach { col ->
                            FilterChip(
                                selected = col.id == selectedColumnId,
                                onClick = { selectedColumnId = col.id },
                                label = { Text(col.title) },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = snippet,
                    onValueChange = { snippet = it },
                    label = { Text(w2.cellContentLabel) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 5,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = {
                            val mId = selectedMatrix?.matrix?.id ?: return@FilledTonalButton
                            val cId = selectedColumnId ?: return@FilledTonalButton
                            onConfirm(mId, cId, snippet.trim())
                        },
                        enabled = selectedMatrix != null && selectedColumnId != null && snippet.isNotBlank(),
                    ) {
                        Text(strings.annotate.sendToMatrix)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
