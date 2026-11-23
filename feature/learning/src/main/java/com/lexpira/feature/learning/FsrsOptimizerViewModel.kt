package com.lexpira.feature.learning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.ReviewHistoryRepository
import com.lexpira.core.learning.domain.StudyCardRepository
import com.lexpira.core.learning.scheduler.Fsrs6ParameterOptimizer
import com.lexpira.core.learning.scheduler.Fsrs6Parameters
import com.lexpira.core.learning.scheduler.FsrsOptimizationReport
import com.lexpira.core.learning.scheduler.SchedulerConfiguration
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.scheduler.SchedulerVersion
import com.lexpira.core.learning.scheduler.SpacedRepetitionScheduler
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.scheduler.WorkloadSimulationResult
import com.lexpira.core.learning.scheduler.WorkloadSimulator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToInt

data class FsrsOptimizerUiState(
    val activeReviewCount: Int = 0,
    val minReviewsRequired: Int = Fsrs6ParameterOptimizer.DEFAULT_MIN_REVIEWS,
    val optimizing: Boolean = false,
    val report: FsrsOptimizationReport? = null,
    val presets: List<SchedulerPreset> = emptyList(),
    val decks: List<LearningDeck> = emptyList(),
    val selectedPresetId: String? = null,
    val selectedTargetDeckId: String? = null,
    val replayHistoryOnSave: Boolean = true,
    // 90-day Workload Simulator
    val simulatorRetention: Float = 0.90f,
    val simulatorNewPerDay: Int = 10,
    val simulation: WorkloadSimulationResult? = null,
    val message: String? = null,
)

@HiltViewModel
class FsrsOptimizerViewModel @Inject constructor(
    private val reviewHistoryRepository: ReviewHistoryRepository,
    private val cardRepository: StudyCardRepository,
    private val deckRepository: DeckRepository,
    private val scheduler: SpacedRepetitionScheduler,
    private val preferencesSource: UserPreferenceSource,
    private val clock: StudyDayClock,
) : ViewModel() {

    private val optimizer = Fsrs6ParameterOptimizer(scheduler)
    private val simulator = WorkloadSimulator(scheduler)

    private val _state = MutableStateFlow(FsrsOptimizerUiState())
    val state: StateFlow<FsrsOptimizerUiState> = _state.asStateFlow()

    private var cachedStates: List<SchedulerMemoryState> = emptyList()

    init {
        viewModelScope.launch {
            deckRepository.ensureDefaults()
            combine(
                reviewHistoryRepository.observeActiveEvents(),
                deckRepository.observePresets(),
                deckRepository.observeDecks(),
                cardRepository.observeSchedulingStates(),
            ) { events, presets, decks, statesMap ->
                FourTuple(events.size, presets, decks.filterNot { it.archived }, statesMap.values.toList())
            }.collect { (reviewCount, presets, decks, states) ->
                cachedStates = states
                val defaultPreset = presets.firstOrNull { it.isDefault } ?: presets.firstOrNull()
                _state.update { current ->
                    current.copy(
                        activeReviewCount = reviewCount,
                        presets = presets,
                        decks = decks,
                        selectedPresetId = current.selectedPresetId ?: defaultPreset?.id,
                        selectedTargetDeckId = current.selectedTargetDeckId ?: decks.firstOrNull { it.isDefault }?.id,
                    )
                }
                recomputeSimulation()
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    fun setReplayHistoryOnSave(enabled: Boolean) {
        _state.update { it.copy(replayHistoryOnSave = enabled) }
    }

    fun selectTargetDeck(deckId: String) {
        _state.update { it.copy(selectedTargetDeckId = deckId) }
    }

    fun updateSimulatorRetention(retention: Float) {
        val clamped = ((retention * 100f).roundToInt() / 100f).coerceIn(0.75f, 0.97f)
        _state.update { it.copy(simulatorRetention = clamped) }
        recomputeSimulation()
    }

    fun updateSimulatorNewPerDay(newPerDay: Int) {
        _state.update { it.copy(simulatorNewPerDay = newPerDay.coerceIn(0, 60)) }
        recomputeSimulation()
    }

    private fun recomputeSimulation() {
        val snapshot = _state.value
        val activePreset = snapshot.presets.firstOrNull { it.id == snapshot.selectedPresetId }
            ?: snapshot.presets.firstOrNull { it.isDefault }
            ?: snapshot.presets.firstOrNull()
        val params = snapshot.report?.takeIf { it.improved }?.optimizedParameters
            ?: activePreset?.configuration?.parameters
            ?: Fsrs6Parameters.DEFAULT_6_1_0
        val cfg = (activePreset?.configuration ?: SchedulerConfiguration()).copy(
            parameters = params,
            desiredRetention = snapshot.simulatorRetention.toDouble(),
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                simulator.simulate(
                    existingStates = cachedStates,
                    configuration = cfg,
                    newCardsPerDay = snapshot.simulatorNewPerDay,
                    horizonDays = WorkloadSimulator.DEFAULT_HORIZON_DAYS,
                    nowMillis = clock.nowMillis(),
                )
            }
            _state.update { it.copy(simulation = result) }
        }
    }

    fun runOptimization() {
        if (_state.value.optimizing) return
        viewModelScope.launch {
            _state.update { it.copy(optimizing = true, message = null) }
            val events = reviewHistoryRepository.allActiveEvents()
            val activePreset = _state.value.presets.firstOrNull { it.isDefault } ?: _state.value.presets.firstOrNull()
            val baseline = activePreset?.configuration?.parameters ?: Fsrs6Parameters.DEFAULT_6_1_0
            val report = withContext(Dispatchers.Default) {
                optimizer.optimize(
                    reviews = events,
                    baselineParameters = baseline,
                )
            }
            _state.update { it.copy(optimizing = false, report = report) }
            recomputeSimulation()
        }
    }

    fun saveOptimizedAsPreset(presetName: String) {
        val report = _state.value.report ?: return
        if (!report.improved) return
        val cleanName = presetName.trim().ifBlank { "FSRS-6 Personalized" }
        val targetDeckId = _state.value.selectedTargetDeckId
        val replay = _state.value.replayHistoryOnSave
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val baseConfig = _state.value.presets.firstOrNull { it.isDefault }?.configuration
                ?: SchedulerConfiguration()
            val now = clock.nowMillis()
            val preset = SchedulerPreset(
                id = "preset-opt-${UUID.randomUUID()}",
                name = cleanName,
                configuration = baseConfig.copy(
                    schedulerVersion = SchedulerVersion.FSRS_6_1_0,
                    parameters = report.optimizedParameters,
                    parametersVersion = "fsrs-6.1.0-opt-${now / 1000}",
                    desiredRetention = _state.value.simulatorRetention.toDouble(),
                ),
                isDefault = false,
                createdAt = now,
                updatedAt = now,
            )
            when (val saved = deckRepository.savePreset(preset)) {
                is AppResult.Ok -> {
                    var replayed = 0
                    if (targetDeckId != null) {
                        val assigned = deckRepository.assignPresetToDeck(targetDeckId, preset.id, replayHistory = replay)
                        if (assigned is AppResult.Ok) replayed = assigned.value
                    }
                    _state.update {
                        it.copy(
                            selectedPresetId = preset.id,
                            message = strings.learning.ecosystem.optimizedPresetSavedToast(cleanName, replayed),
                        )
                    }
                }
                is AppResult.Err -> _state.update { it.copy(message = saved.error.displayMessage(strings)) }
            }
        }
    }

    fun resetDefaultPresetParameters() {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val (_, defaultPreset) = deckRepository.ensureDefaults()
            val restored = defaultPreset.copy(
                configuration = defaultPreset.configuration.copy(
                    schedulerVersion = SchedulerVersion.FSRS_6_1_0,
                    parameters = Fsrs6Parameters.DEFAULT_6_1_0,
                    parametersVersion = "fsrs-6.1.0-default",
                ),
                updatedAt = clock.nowMillis(),
            )
            when (val res = deckRepository.savePreset(restored)) {
                is AppResult.Ok -> {
                    _state.update {
                        it.copy(
                            report = null,
                            message = strings.learning.common.msgPresetSaved(restored.name),
                        )
                    }
                    recomputeSimulation()
                }
                is AppResult.Err -> _state.update { it.copy(message = res.error.displayMessage(strings)) }
            }
        }
    }

    fun createCustomPreset(name: String, desiredRetention: Double, newPerDay: Int) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val now = clock.nowMillis()
            val preset = SchedulerPreset(
                id = "preset-${UUID.randomUUID()}",
                name = cleanName,
                configuration = SchedulerConfiguration(
                    schedulerVersion = SchedulerVersion.FSRS_6_1_0,
                    parameters = Fsrs6Parameters.DEFAULT_6_1_0,
                    parametersVersion = "fsrs-6.1.0-default",
                    desiredRetention = desiredRetention.coerceIn(0.75, 0.97),
                    newCardsPerDay = newPerDay.coerceIn(1, 100),
                ),
                isDefault = false,
                createdAt = now,
                updatedAt = now,
            )
            when (val res = deckRepository.savePreset(preset)) {
                is AppResult.Ok -> _state.update { it.copy(message = strings.learning.common.msgPresetSaved(cleanName)) }
                is AppResult.Err -> _state.update { it.copy(message = res.error.displayMessage(strings)) }
            }
        }
    }

    fun deletePreset(presetId: String) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            when (val res = deckRepository.deleteNonDefaultPreset(presetId)) {
                is AppResult.Ok -> _state.update { it.copy(message = strings.common.delete) }
                is AppResult.Err -> _state.update { it.copy(message = res.error.displayMessage(strings)) }
            }
        }
    }

    fun assignPresetToDeck(deckId: String, presetId: String, replayHistory: Boolean) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val presetName = _state.value.presets.firstOrNull { it.id == presetId }?.name ?: presetId
            when (val res = deckRepository.assignPresetToDeck(deckId, presetId, replayHistory)) {
                is AppResult.Ok -> _state.update {
                    it.copy(message = strings.learning.ecosystem.presetAssignedToast(presetName, res.value))
                }
                is AppResult.Err -> _state.update { it.copy(message = res.error.displayMessage(strings)) }
            }
        }
    }

    private data class FourTuple<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
