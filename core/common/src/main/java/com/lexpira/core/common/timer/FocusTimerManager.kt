package com.lexpira.core.common.timer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

enum class FocusTimerPreset(val minutes: Int, val isBreak: Boolean = false) {
    SPRINT_15(15),
    POMODORO_25(25),
    DEEP_READ_45(45),
    SHORT_BREAK_5(5, isBreak = true),
}

data class FocusTimerState(
    val preset: FocusTimerPreset = FocusTimerPreset.POMODORO_25,
    val totalSeconds: Int = FocusTimerPreset.POMODORO_25.minutes * 60,
    val remainingSeconds: Int = FocusTimerPreset.POMODORO_25.minutes * 60,
    val running: Boolean = false,
    val active: Boolean = false,
    val completedCount: Int = 0,
    val justCompleted: Boolean = false,
) {
    val progress: Float
        get() = if (totalSeconds > 0) {
            ((totalSeconds - remainingSeconds).toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    fun formattedRemaining(): String {
        val m = (remainingSeconds / 60).coerceAtLeast(0)
        val s = (remainingSeconds % 60).coerceAtLeast(0)
        return "%02d:%02d".format(m, s)
    }
}

/**
 * Calm, guilt-free reading focus / Pomodoro timer shared across Library and Reader.
 * No streaks, no pressure notifications, pure local session pacing.
 */
@Singleton
class FocusTimerManager @Inject constructor() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(FocusTimerState())
    val state: StateFlow<FocusTimerState> = _state.asStateFlow()
    private var tickJob: Job? = null

    fun selectPreset(preset: FocusTimerPreset) {
        tickJob?.cancel()
        val secs = preset.minutes * 60
        _state.update {
            it.copy(
                preset = preset,
                totalSeconds = secs,
                remainingSeconds = secs,
                running = false,
                active = true,
                justCompleted = false,
            )
        }
    }

    fun start(preset: FocusTimerPreset? = null) {
        if (preset != null) {
            selectPreset(preset)
        }
        val current = _state.value
        val startSecs = if (current.remainingSeconds <= 0) current.totalSeconds else current.remainingSeconds
        _state.update {
            it.copy(
                remainingSeconds = startSecs,
                running = true,
                active = true,
                justCompleted = false,
            )
        }
        startTicker()
    }

    fun pause() {
        tickJob?.cancel()
        _state.update { it.copy(running = false) }
    }

    fun togglePlayPause() {
        if (_state.value.running) pause() else start()
    }

    fun reset() {
        tickJob?.cancel()
        _state.update {
            it.copy(
                remainingSeconds = it.totalSeconds,
                running = false,
                justCompleted = false,
            )
        }
    }

    fun dismiss() {
        tickJob?.cancel()
        _state.update {
            FocusTimerState(
                preset = it.preset,
                totalSeconds = it.preset.minutes * 60,
                remainingSeconds = it.preset.minutes * 60,
                completedCount = it.completedCount,
            )
        }
    }

    fun acknowledgeCompletion() {
        _state.update { it.copy(justCompleted = false) }
    }

    private fun startTicker() {
        tickJob?.cancel()
        tickJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                val next = _state.value.remainingSeconds - 1
                if (next <= 0) {
                    _state.update {
                        it.copy(
                            remainingSeconds = 0,
                            running = false,
                            completedCount = it.completedCount + 1,
                            justCompleted = true,
                        )
                    }
                    break
                } else {
                    _state.update { it.copy(remainingSeconds = next) }
                }
            }
        }
    }
}
