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
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Stylus diagnostics") },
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
                "Touch, draw and hover with the S Pen inside the pad below. " +
                    "Everything listed here is observed on this device; unobserved features " +
                    "stay off and are never assumed.",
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
                    Text("Observed device capabilities", style = MaterialTheme.typography.titleSmall)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    CapabilityRow("Device", capabilities.deviceName)
                    CapabilityRow("Tool kinds", capabilities.toolKinds.joinToString { it.name }.ifEmpty { "none yet" })
                    CapabilityRow("Pressure", capabilities.hasPressure.toStatus(capabilities.maxPressure))
                    CapabilityRow("Tilt", capabilities.hasTilt.toStatus())
                    CapabilityRow("Orientation", capabilities.hasOrientation.toStatus())
                    CapabilityRow("Distance (hover depth)", capabilities.hasDistance.toStatus())
                    CapabilityRow("Hover events", capabilities.hasHover.toStatus())
                    CapabilityRow("Stylus buttons", capabilities.hasButtons.toStatus())
                    CapabilityRow("Eraser tool", capabilities.hasEraser.toStatus())
                    CapabilityRow("Historical batch points", capabilities.hasHistoricalEvents.toStatus())
                }
            }

            Spacer(Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row {
                        Text("Recent events", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Button(onClick = {
                            recentEvents.clear()
                            recentEffects.clear()
                        }) { Text("Clear") }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    if (recentEvents.isEmpty()) {
                        Text("No input observed yet.", style = MaterialTheme.typography.bodySmall)
                    }
                    recentEvents.forEach { event ->
                        Text(
                            "${event.type} · ${event.toolKind} · " +
                                "x=${event.x.toInt()} y=${event.y.toInt()} · " +
                                "p=${"%.2f".format(event.pressure)} · " +
                                "tilt=${"%.2f".format(event.tiltRadians)} · " +
                                "hist=${event.historical.size}" +
                                if (event.cancelled) " · CANCELLED" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Gesture arbitration", style = MaterialTheme.typography.titleSmall)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    if (recentEffects.isEmpty()) {
                        Text("No gestures yet.", style = MaterialTheme.typography.bodySmall)
                    }
                    recentEffects.forEach { effect ->
                        Text(effect.describe(), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun Boolean.toStatus(extra: Float? = null): String = when {
    this && extra != null -> "observed (max=$extra)"
    this -> "observed"
    else -> "not observed"
}

private fun StylusGestureController.Effect.describe(): String = when (this) {
    is StylusGestureController.Effect.HoverSessionStarted -> "hover started"
    is StylusGestureController.Effect.HoverMoved ->
        "hover moved" + if (wordLookupEligible) " (word lookup)" else ""
    is StylusGestureController.Effect.HoverSessionEnded -> "hover ended ($reason)"
    is StylusGestureController.Effect.StrokeStarted -> "stroke started (${toolKind})"
    is StylusGestureController.Effect.StrokeProgress -> "stroke points: ${points.size}"
    is StylusGestureController.Effect.StrokeEnded -> "stroke ended" + if (cancelled) " (cancelled)" else ""
    is StylusGestureController.Effect.InputRejected -> "input rejected (palm rejection, $toolKind)"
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