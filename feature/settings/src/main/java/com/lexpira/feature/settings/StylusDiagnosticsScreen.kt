package com.lexpira.feature.settings

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lexpira.core.common.i18n.StylusStrings
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.input.AndroidStylusInputSource
import com.lexpira.core.input.StylusCapabilities
import com.lexpira.core.input.StylusEvent
import com.lexpira.core.input.StylusGestureController

/**
 * Developer diagnostics for stylus input. Shows ONLY capabilities and events that
 * were actually observed on the connected device — never assumed Samsung features.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StylusDiagnosticsScreen(onBack: () -> Unit) {
    val strings = LocalAppStrings.current
    val s = strings.stylus
    val source = remember { AndroidStylusInputSource() }
    val controller = remember { StylusGestureController() }

    var capabilities by remember { mutableStateOf(StylusCapabilities.EMPTY) }
    val recentEvents = remember { mutableStateListOf<StylusEvent>() }
    val recentEffects = remember { mutableStateListOf<StylusGestureController.Effect>() }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                    }
                },
                title = { Text(s.title) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text(
                s.intro,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline),
                factory = { context ->
                    DiagnosticPad(context) { event ->
                        val decoded = source.decode(event)
                        capabilities = source.capabilitiesFor(decoded.deviceId)
                        recentEvents.add(0, decoded)
                        if (recentEvents.size > 12) recentEvents.removeAt(recentEvents.size - 1)
                        for (effect in controller.onEvent(decoded)) {
                            recentEffects.add(0, effect)
                            if (recentEffects.size > 12) recentEffects.removeAt(recentEffects.size - 1)
                        }
                    }
                },
            )

            Spacer(Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(s.observedCapabilitiesTitle, style = MaterialTheme.typography.titleSmall)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    CapabilityRow(s.deviceLabel, capabilities.deviceName)
                    CapabilityRow(s.toolKindsLabel, capabilities.toolKinds.joinToString { it.name }.ifEmpty { s.noneYet })
                    CapabilityRow(s.pressureLabel, capabilities.hasPressure.toStatus(s, capabilities.maxPressure))
                    CapabilityRow(s.tiltLabel, capabilities.hasTilt.toStatus(s))
                    CapabilityRow(s.orientationLabel, capabilities.hasOrientation.toStatus(s))
                    CapabilityRow(s.distanceLabel, capabilities.hasDistance.toStatus(s))
                    CapabilityRow(s.hoverEventsLabel, capabilities.hasHover.toStatus(s))
                    CapabilityRow(s.stylusButtonsLabel, capabilities.hasButtons.toStatus(s))
                    CapabilityRow(s.eraserToolLabel, capabilities.hasEraser.toStatus(s))
                    CapabilityRow(s.historicalBatchLabel, capabilities.hasHistoricalEvents.toStatus(s))
                }
            }

            Spacer(Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row {
                        Text(s.recentEventsTitle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Button(onClick = {
                            recentEvents.clear()
                            recentEffects.clear()
                        }) { Text(strings.common.clear) }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    if (recentEvents.isEmpty()) {
                        Text(s.noInputYet, style = MaterialTheme.typography.bodySmall)
                    }
                    recentEvents.forEach { event ->
                        Text(
                            "${event.type} · ${event.toolKind} · " +
                                "x=${event.x.toInt()} y=${event.y.toInt()} · " +
                                "p=${"%.2f".format(event.pressure)} · " +
                                "tilt=${"%.2f".format(event.tiltRadians)} · " +
                                "hist=${event.historical.size}" +
                                if (event.cancelled) s.cancelledSuffix else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(s.gestureArbitrationTitle, style = MaterialTheme.typography.titleSmall)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    if (recentEffects.isEmpty()) {
                        Text(s.noGesturesYet, style = MaterialTheme.typography.bodySmall)
                    }
                    recentEffects.forEach { effect ->
                        Text(effect.describe(s), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun Boolean.toStatus(s: StylusStrings, extra: Float? = null): String = when {
    this && extra != null -> s.observedWithMax(extra.toString())
    this -> s.observed
    else -> s.notObserved
}

private fun StylusGestureController.Effect.describe(s: StylusStrings): String = when (this) {
    is StylusGestureController.Effect.HoverSessionStarted -> s.effectHoverStarted
    is StylusGestureController.Effect.HoverMoved -> s.effectHoverMoved(wordLookupEligible)
    is StylusGestureController.Effect.HoverSessionEnded -> s.effectHoverEnded(reason.toString())
    is StylusGestureController.Effect.StrokeStarted -> s.effectStrokeStarted(toolKind.toString())
    is StylusGestureController.Effect.StrokeProgress -> s.effectStrokeProgress(points.size)
    is StylusGestureController.Effect.StrokeEnded -> s.effectStrokeEnded(cancelled)
    is StylusGestureController.Effect.InputRejected -> s.effectInputRejected(toolKind.toString())
}

@Composable
private fun CapabilityRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

/** Plain view that forwards every touch/hover/motion event to [onEvent]. */
private class DiagnosticPad(
    context: Context,
    private val onEvent: (MotionEvent) -> Unit,
) : View(context) {

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        onEvent(event)
        performClick()
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        onEvent(event)
        return true
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }
}