package com.lexpira.feature.learning

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.ink.BuiltInBrushPresets
import com.lexpira.core.ink.InkAffineTransform
import com.lexpira.core.ink.InkCoordinateBridge
import com.lexpira.core.ink.InkOverlayView
import com.lexpira.core.ink.InkPagePoint
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.ink.InkToolStateMachine

/**
 * Ephemeral S Pen Handwriting Answer Surface for Study & Practice Modes (Section 19).
 *
 * Reuses Phase 2's native Jetpack Ink [InkOverlayView] (low-latency wet stroke surface,
 * vector completed strokes, stylus/eraser tool detection, palm rejection, and finger
 * scroll pass-through when [stylusOnly] is enabled).
 *
 * Strict isolation guarantees:
 * - Strokes live ONLY in local session memory (`remember(resetKey)`) and are NEVER written
 *   to `ink_strokes` or any PDF document.
 * - Handwritten strokes are NEVER sent to EVREN or any remote service.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudyHandwritingPad(
    resetKey: String,
    initialStylusOnly: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val s = strings.learning.session
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var stylusOnly by remember { mutableStateOf(initialStylusOnly) }
    var toolMode by remember(resetKey) { mutableStateOf(InkToolStateMachine.InkMode.WRITE) }
    val strokes = remember(resetKey) { mutableStateListOf<InkStroke>() }

    val identityTransform = remember { InkAffineTransform(1f, 1f, 0f, 0f) }
    val padBridge = remember {
        object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint =
                InkPagePoint(viewportX, viewportY)

            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float): InkPagePoint =
                InkPagePoint(pageX, pageY)

            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int = 0
        }
    }
    val padTransforms = remember { mapOf(0 to identityTransform) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = s.spenPadTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                FilterChip(
                    selected = toolMode == InkToolStateMachine.InkMode.WRITE,
                    onClick = { toolMode = InkToolStateMachine.InkMode.WRITE },
                    leadingIcon = { Icon(Icons.Default.Create, contentDescription = null) },
                    label = { Text(s.spenToolPen) },
                )
                FilterChip(
                    selected = toolMode == InkToolStateMachine.InkMode.ERASE,
                    onClick = { toolMode = InkToolStateMachine.InkMode.ERASE },
                    leadingIcon = { Icon(Icons.Default.CleaningServices, contentDescription = null) },
                    label = { Text(s.spenToolEraser) },
                )
                TextButton(
                    onClick = { strokes.clear() },
                    enabled = strokes.isNotEmpty(),
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null)
                    Text(strings.common.clear, modifier = Modifier.padding(start = 4.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (stylusOnly) s.spenStylusOnlyLabel else s.spenStylusAndFingerLabel,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Switch(
                        checked = stylusOnly,
                        onCheckedChange = { stylusOnly = it },
                        modifier = Modifier.semantics {
                            contentDescription = s.spenStylusOnlySwitchDesc
                        },
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (strokes.isEmpty()) {
                        Text(
                            text = if (stylusOnly) {
                                s.spenHintStylusOnly
                            } else {
                                s.spenHintStylusOrFinger
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(16.dp),
                        )
                    }
                    val useNativeInk = remember { !Build.FINGERPRINT.equals("robolectric", ignoreCase = true) }
                    val padStrokes = strokes
                    if (useNativeInk) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                InkOverlayView(ctx).apply {
                                    documentId = "ephemeral-study-pad"
                                    documentRevision = 0
                                    coordinateBridge = padBridge
                                    pageTransformsProvider = { page -> if (page == 0) identityTransform else null }
                                    brushSpec = BuiltInBrushPresets.BALLPOINT.copy(thickness = 3.2f)
                                    darkAppearance = isDark
                                    allowFingerDrawing = !stylusOnly
                                    setMode(toolMode)
                                    listener = object : InkOverlayView.Listener {
                                        override fun onStrokeCommitted(
                                            stroke: InkStroke,
                                            inkRender: androidx.ink.strokes.Stroke?,
                                        ) {
                                            if (padStrokes.none { it.id == stroke.id }) {
                                                padStrokes.add(stroke)
                                            }
                                        }

                                        override fun onStrokesCommitted(
                                            strokes: List<InkStroke>,
                                            inkRenders: Map<String, androidx.ink.strokes.Stroke>,
                                        ) {
                                            val existingIds = padStrokes.mapTo(HashSet(padStrokes.size)) { it.id }
                                            for (stroke in strokes) {
                                                if (stroke.id !in existingIds) {
                                                    padStrokes.add(stroke)
                                                    existingIds.add(stroke.id)
                                                }
                                            }
                                        }

                                        override fun onStrokesEraseRequested(strokeIds: List<String>) {
                                            val removeSet = strokeIds.toSet()
                                            padStrokes.removeAll { it.id in removeSet }
                                        }

                                        override fun onLassoSelection(
                                            lassoPagePoints: List<InkPagePoint>,
                                            strokeIds: List<String>,
                                        ) = Unit
                                    }
                                }
                            },
                            update = { view ->
                                view.darkAppearance = isDark
                                view.allowFingerDrawing = !stylusOnly
                                view.setMode(toolMode)
                                val snapshot = strokes.toList()
                                if (!view.hasSameSubmittedStrokes(snapshot)) {
                                    view.submitStrokes(snapshot, padTransforms)
                                }
                            },
                        )
                    } else {
                        Canvas(modifier = Modifier.fillMaxSize()) {}
                    }
                }
            }
        }
    }
}
