package com.yogacoach.ui.practice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.yogacoach.catalog.YogaCatalog
import com.yogacoach.model.Chapter
import com.yogacoach.model.PoseFrame
import com.yogacoach.model.PracticePreferences
import com.yogacoach.poseengine.PoseDiffEvaluator
import com.yogacoach.session.PracticeSessionEngine
import com.yogacoach.session.PracticeSessionUiState
import com.yogacoach.session.SessionPhase
import com.yogacoach.storage.PracticeDataSource
import com.yogacoach.vision.SimulatedPoseFeed
import com.yogacoach.vision.SimulatedPoseMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coordinates [PracticeSessionEngine], [PoseDiffEvaluator], 100ms session ticks,
 * camera permission wait-gating, async preference loading, optional [SimulatedPoseFeed]
 * QA injection, and one-time session persistence via [PracticeDataSource].
 */
class PracticeViewModel(
    private val routineId: String?,
    private val singlePoseId: String?,
    private val overrideCameraCoach: Boolean?,
    private val repository: PracticeDataSource,
    simulatedPoseEnabled: Boolean = false,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    autoStartTicker: Boolean = true,
    initialHasCameraPermission: Boolean = true,
    deferTickerUntilFirstFrame: Boolean = false,
) : ViewModel() {

    private val posesById = YogaCatalog.allPoses.associateBy { it.id }
    private val evaluator = PoseDiffEvaluator()
    private val isSimulatedPose: Boolean = simulatedPoseEnabled

    private var engine: PracticeSessionEngine = buildEngine(
        preferences = PracticePreferences(
            cameraCoachEnabled = overrideCameraCoach ?: true,
        ),
    )

    // Tracks explicit user-initiated actions only (never system lifecycle pauses).
    private var hasUserInteracted: Boolean = false
    private var pausedBySystemInterruption: Boolean = false
    private var hasCameraPermission: Boolean = initialHasCameraPermission
    private var sessionSaved: Boolean = false

    private val _preferencesLoaded = MutableStateFlow(false)
    val preferencesLoaded: StateFlow<Boolean> = _preferencesLoaded.asStateFlow()

    private val _firstFrameRendered = MutableStateFlow(!deferTickerUntilFirstFrame)

    private val _awaitingCameraPermission = MutableStateFlow(
        computeAwaitingCameraPermission(engine.currentState.cameraCoachEnabled),
    )
    val awaitingCameraPermission: StateFlow<Boolean> = _awaitingCameraPermission.asStateFlow()

    private val _uiState = MutableStateFlow(engine.currentState)
    val uiState: StateFlow<PracticeSessionUiState> = _uiState.asStateFlow()

    private val _useFrontCamera = MutableStateFlow(true)
    val useFrontCamera: StateFlow<Boolean> = _useFrontCamera.asStateFlow()

    private val _cameraError = MutableStateFlow<String?>(null)
    val cameraError: StateFlow<String?> = _cameraError.asStateFlow()

    private val _simulatedMode = MutableStateFlow<SimulatedPoseMode?>(
        if (simulatedPoseEnabled) SimulatedPoseMode.MISALIGNED else null,
    )
    val simulatedMode: StateFlow<SimulatedPoseMode?> = _simulatedMode.asStateFlow()

    init {
        viewModelScope.launch {
            val savedPrefs = runCatching { repository.preferencesFlow.first() }
                .getOrDefault(PracticePreferences())
            val effectivePrefs = if (overrideCameraCoach != null) {
                savedPrefs.copy(cameraCoachEnabled = overrideCameraCoach)
            } else {
                savedPrefs
            }
            if (!hasUserInteracted && engine.currentState.phase != SessionPhase.COMPLETED) {
                engine = buildEngine(effectivePrefs)
                evaluator.reset()
                pausedBySystemInterruption = false
                updateAwaitingCameraPermission()
                syncState(engine.currentState)
            } else {
                updateAwaitingCameraPermission()
            }
            _preferencesLoaded.value = true
        }

        if (autoStartTicker) {
            viewModelScope.launch {
                _firstFrameRendered.first { it }
                while (isActive) {
                    delay(TICK_INTERVAL_MS)
                    if (!_preferencesLoaded.value || _awaitingCameraPermission.value) {
                        continue
                    }
                    val current = engine.currentState
                    if (current.phase != SessionPhase.PAUSED &&
                        current.phase != SessionPhase.COMPLETED
                    ) {
                        val now = clockMs()
                        val simMode = _simulatedMode.value
                        if (simMode != null && current.cameraCoachEnabled) {
                            val simFrame = SimulatedPoseFeed.generateFrame(
                                pose = current.currentPose,
                                side = current.currentSide,
                                mode = simMode,
                                timestampMs = now,
                            )
                            val eval = evaluator.evaluate(
                                frame = simFrame,
                                pose = current.currentPose,
                                side = current.currentSide,
                            )
                            engine.onPoseEvaluation(eval, now)
                        }
                        syncState(engine.onTick(TICK_INTERVAL_MS, now))
                    }
                }
            }
        }
    }

    private fun buildEngine(preferences: PracticePreferences): PracticeSessionEngine {
        val now = clockMs()
        if (!singlePoseId.isNullOrBlank()) {
            val pose = YogaCatalog.poseById(singlePoseId) ?: YogaCatalog.allPoses.first()
            return PracticeSessionEngine.forSinglePose(
                pose = pose,
                preferences = preferences,
                startEpochMs = now,
            )
        }
        val routine = routineId?.let { YogaCatalog.routineById(it) }
            ?: YogaCatalog.routineForChapter(Chapter.MORNING)
        return PracticeSessionEngine.forRoutine(
            routine = routine,
            posesById = posesById,
            preferences = preferences,
            startEpochMs = now,
        )
    }

    private fun computeAwaitingCameraPermission(cameraCoachEnabled: Boolean): Boolean =
        cameraCoachEnabled && !hasCameraPermission && !isSimulatedPose

    private fun updateAwaitingCameraPermission() {
        _awaitingCameraPermission.value = computeAwaitingCameraPermission(
            engine.currentState.cameraCoachEnabled,
        )
    }

    fun onFirstFrameRendered() {
        _firstFrameRendered.value = true
    }

    /**
     * Synchronizes runtime CAMERA permission state from the UI host.
     * While permission is missing in Camera Coach mode, the ticker and pose frames stay gated.
     * When permission is granted after a system permission-dialog interruption, automatically
     * resumes out of system-paused state so live frames process immediately.
     */
    fun onCameraPermissionStateChanged(hasPermission: Boolean) {
        hasCameraPermission = hasPermission
        updateAwaitingCameraPermission()
        if (hasPermission &&
            engine.currentState.phase == SessionPhase.PAUSED &&
            pausedBySystemInterruption
        ) {
            pausedBySystemInterruption = false
            syncState(engine.togglePause())
        }
    }

    fun onPoseFrame(frame: PoseFrame) {
        if (_awaitingCameraPermission.value) {
            return
        }
        val current = engine.currentState
        if (!current.cameraCoachEnabled ||
            current.phase == SessionPhase.PAUSED ||
            current.phase == SessionPhase.COMPLETED
        ) {
            return
        }
        val eval = evaluator.evaluate(
            frame = frame,
            pose = current.currentPose,
            side = current.currentSide,
        )
        syncState(engine.onPoseEvaluation(eval, clockMs()))
    }

    fun onCameraError(message: String) {
        if (message.isNotBlank()) {
            _cameraError.value = message
        }
    }

    fun clearCameraError() {
        _cameraError.value = null
    }

    fun togglePause() {
        hasUserInteracted = true
        pausedBySystemInterruption = false
        syncState(engine.togglePause())
    }

    /**
     * System lifecycle / audio focus interruption pause.
     * Intentionally does NOT mark [hasUserInteracted] so async DataStore preferences
     * loading on session entry are never discarded by an early system ON_PAUSE.
     */
    fun pauseForInterruption() {
        val currentPhase = engine.currentState.phase
        if (currentPhase != SessionPhase.PAUSED && currentPhase != SessionPhase.COMPLETED) {
            pausedBySystemInterruption = true
            syncState(engine.pauseForInterruption())
        }
    }

    fun nextStep() {
        hasUserInteracted = true
        evaluator.reset()
        syncState(engine.nextStep(clockMs()))
    }

    fun previousStep() {
        hasUserInteracted = true
        evaluator.reset()
        syncState(engine.previousStep(clockMs()))
    }

    fun overrideStartTimer() {
        hasUserInteracted = true
        syncState(engine.overrideStartTimer(clockMs()))
    }

    fun toggleDiffOverlay() {
        hasUserInteracted = true
        syncState(engine.toggleDiffOverlay())
    }

    fun toggleVoice() {
        hasUserInteracted = true
        syncState(engine.toggleVoice())
    }

    fun setCameraCoachEnabled(enabled: Boolean) {
        hasUserInteracted = true
        if (!enabled) {
            _cameraError.value = null
        }
        evaluator.reset()
        var updated = engine.setCameraCoachEnabled(enabled, clockMs())
        if (!enabled && updated.phase == SessionPhase.PAUSED && pausedBySystemInterruption) {
            pausedBySystemInterruption = false
            updated = engine.togglePause()
        } else if (!enabled && updated.phase != SessionPhase.PAUSED) {
            pausedBySystemInterruption = false
        }
        updateAwaitingCameraPermission()
        syncState(updated)
    }

    fun toggleCameraLens() {
        _useFrontCamera.value = !_useFrontCamera.value
        evaluator.reset()
    }

    fun injectSimulatedMode(mode: SimulatedPoseMode?) {
        hasUserInteracted = true
        _simulatedMode.value = mode
        if (mode != null) {
            val current = engine.currentState
            if (current.cameraCoachEnabled && current.phase != SessionPhase.COMPLETED) {
                val now = clockMs()
                val frame = SimulatedPoseFeed.generateFrame(
                    pose = current.currentPose,
                    side = current.currentSide,
                    mode = mode,
                    timestampMs = now,
                )
                val eval = evaluator.evaluate(
                    frame = frame,
                    pose = current.currentPose,
                    side = current.currentSide,
                )
                syncState(engine.onPoseEvaluation(eval, now))
            }
        }
    }

    private fun syncState(state: PracticeSessionUiState) {
        _uiState.value = state
        val record = state.completedRecord
        if (state.phase == SessionPhase.COMPLETED && record != null && !sessionSaved) {
            sessionSaved = true
            viewModelScope.launch {
                runCatching { repository.recordSession(record) }
            }
        }
    }

    class Factory(
        private val routineId: String?,
        private val singlePoseId: String?,
        private val overrideCameraCoach: Boolean? = null,
        private val repository: PracticeDataSource,
        private val simulatedPoseEnabled: Boolean = false,
        private val initialHasCameraPermission: Boolean = true,
        private val deferTickerUntilFirstFrame: Boolean = false,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(PracticeViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return PracticeViewModel(
                routineId = routineId,
                singlePoseId = singlePoseId,
                overrideCameraCoach = overrideCameraCoach,
                repository = repository,
                simulatedPoseEnabled = simulatedPoseEnabled,
                initialHasCameraPermission = initialHasCameraPermission,
                deferTickerUntilFirstFrame = deferTickerUntilFirstFrame,
            ) as T
        }
    }

    companion object {
        const val TICK_INTERVAL_MS = 100L
    }
}
