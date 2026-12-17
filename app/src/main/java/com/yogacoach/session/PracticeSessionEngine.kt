package com.yogacoach.session

import com.yogacoach.model.BodySide
import com.yogacoach.model.Chapter
import com.yogacoach.model.PoseEvaluationResult
import com.yogacoach.model.PracticePreferences
import com.yogacoach.model.PracticeSessionRecord
import com.yogacoach.model.YogaPose
import com.yogacoach.model.YogaRoutine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class SessionPhase {
    FRAMING_CHECK,
    ALIGNING,
    HOLDING,
    SIDE_TRANSITION,
    PAUSED,
    COMPLETED,
}

data class ExpandedStep(
    val pose: YogaPose,
    val side: BodySide,
    val breaths: Int,
    val holdSecondsOverride: Int?,
    val transitionCue: String,
    val roundNumber: Int,
    val totalRounds: Int,
    val subRoundNumber: Int = 1,
    val totalSubRounds: Int = 1,
    val originalStepNumber: Int = 1,
)

data class PracticeSessionUiState(
    val routineId: String,
    val routineTitle: String,
    val chapter: Chapter,
    val phase: SessionPhase,
    val currentStepIndex: Int,
    val totalSteps: Int,
    val currentRound: Int,
    val totalRounds: Int,
    val currentPose: YogaPose,
    val currentSide: BodySide,
    val transitionCue: String,
    val remainingBreaths: Int,
    val totalBreaths: Int,
    val breathProgressFraction: Float,
    val remainingHoldSeconds: Int,
    val elapsedSeconds: Int,
    val isAligned: Boolean,
    val alignmentScore: Int,
    val latestEvaluation: PoseEvaluationResult?,
    val activeSpokenCue: String?,
    val lastSpeechEventId: Long,
    val playAlignedChimeEventId: Long,
    val cameraCoachEnabled: Boolean,
    val waitUntilAligned: Boolean,
    val showDiffOverlay: Boolean,
    val voiceEnabled: Boolean,
    val secondsPerBreath: Int,
    val canManualOverrideTimer: Boolean,
    val completedRecord: PracticeSessionRecord?,
)

/**
 * Deterministic, pure-Kotlin state machine driving guided yoga practice in both
 * Camera Coach and Audio-Only + Silhouette modes.
 */
class PracticeSessionEngine(
    private val routineId: String,
    private val routineTitle: String,
    private val chapter: Chapter,
    val steps: List<ExpandedStep>,
    initialPreferences: PracticePreferences = PracticePreferences(),
    private val startEpochMs: Long = 0L,
    private val voiceCueScheduler: VoiceCueScheduler = VoiceCueScheduler(),
) {
    constructor(
        routine: YogaRoutine,
        posesById: Map<String, YogaPose>,
        preferences: PracticePreferences = PracticePreferences(),
        startEpochMs: Long = 0L,
        voiceCueScheduler: VoiceCueScheduler = VoiceCueScheduler(),
    ) : this(
        routineId = routine.id,
        routineTitle = routine.title,
        chapter = routine.chapter,
        steps = expandRoutine(routine, posesById),
        initialPreferences = preferences,
        startEpochMs = startEpochMs,
        voiceCueScheduler = voiceCueScheduler,
    )

    companion object {
        const val ALIGN_ENTER_THRESHOLD = 80
        const val ALIGN_DROP_THRESHOLD = 68
        const val ALIGN_DROP_PERSISTENCE_MS = 1200L
        const val FRAMING_OK_REQUIRED_MS = 600L
        const val FRAMING_MAX_DURATION_MS = 5000L
        const val SIDE_TRANSITION_DURATION_MS = 2000L
        const val SWITCH_SIDES_CUE = "Switch sides — now left side"

        private const val FRAMING_HINT_RULE_ID = "framing_hint"

        fun expandRoutine(
            routine: YogaRoutine,
            posesById: Map<String, YogaPose>,
        ): List<ExpandedStep> {
            val totalRounds = routine.rounds.coerceAtLeast(1)
            val expanded = mutableListOf<ExpandedStep>()

            for (round in 1..totalRounds) {
                for (step in routine.steps) {
                    val pose = requireNotNull(posesById[step.poseId]) {
                        "Routine '${routine.id}' references unknown poseId '${step.poseId}'"
                    }
                    val isBilateral = step.bilateralOverride ?: pose.isBilateral
                    val totalSubRounds = step.subRounds.coerceAtLeast(1)
                    val safeBreaths = step.breaths.coerceAtLeast(1)

                    for (subRound in 1..totalSubRounds) {
                        if (isBilateral) {
                            expanded.add(
                                ExpandedStep(
                                    pose = pose,
                                    side = BodySide.RIGHT,
                                    breaths = safeBreaths,
                                    holdSecondsOverride = step.holdSecondsOverride,
                                    transitionCue = step.transitionCue,
                                    roundNumber = round,
                                    totalRounds = totalRounds,
                                    subRoundNumber = subRound,
                                    totalSubRounds = totalSubRounds,
                                    originalStepNumber = step.stepNumber,
                                )
                            )
                            expanded.add(
                                ExpandedStep(
                                    pose = pose,
                                    side = BodySide.LEFT,
                                    breaths = safeBreaths,
                                    holdSecondsOverride = step.holdSecondsOverride,
                                    transitionCue = step.transitionCue,
                                    roundNumber = round,
                                    totalRounds = totalRounds,
                                    subRoundNumber = subRound,
                                    totalSubRounds = totalSubRounds,
                                    originalStepNumber = step.stepNumber,
                                )
                            )
                        } else {
                            expanded.add(
                                ExpandedStep(
                                    pose = pose,
                                    side = BodySide.NONE,
                                    breaths = safeBreaths,
                                    holdSecondsOverride = step.holdSecondsOverride,
                                    transitionCue = step.transitionCue,
                                    roundNumber = round,
                                    totalRounds = totalRounds,
                                    subRoundNumber = subRound,
                                    totalSubRounds = totalSubRounds,
                                    originalStepNumber = step.stepNumber,
                                )
                            )
                        }
                    }
                }
            }

            require(expanded.isNotEmpty()) {
                "Routine '${routine.id}' expanded to zero steps"
            }
            return expanded
        }

        fun forRoutine(
            routine: YogaRoutine,
            posesById: Map<String, YogaPose>,
            preferences: PracticePreferences = PracticePreferences(),
            startEpochMs: Long = 0L,
            voiceCueScheduler: VoiceCueScheduler = VoiceCueScheduler(),
        ): PracticeSessionEngine = PracticeSessionEngine(
            routine = routine,
            posesById = posesById,
            preferences = preferences,
            startEpochMs = startEpochMs,
            voiceCueScheduler = voiceCueScheduler,
        )

        fun forSinglePose(
            pose: YogaPose,
            preferences: PracticePreferences = PracticePreferences(),
            breaths: Int = pose.defaultBreaths,
            startEpochMs: Long = 0L,
            voiceCueScheduler: VoiceCueScheduler = VoiceCueScheduler(),
        ): PracticeSessionEngine {
            val safeBreaths = breaths.coerceAtLeast(1)
            val cue = pose.steps.firstOrNull()?.instruction ?: "Ease steadily into ${pose.englishName}."
            val singleSteps = if (pose.isBilateral) {
                listOf(
                    ExpandedStep(
                        pose = pose,
                        side = BodySide.RIGHT,
                        breaths = safeBreaths,
                        holdSecondsOverride = null,
                        transitionCue = cue,
                        roundNumber = 1,
                        totalRounds = 1,
                    ),
                    ExpandedStep(
                        pose = pose,
                        side = BodySide.LEFT,
                        breaths = safeBreaths,
                        holdSecondsOverride = null,
                        transitionCue = cue,
                        roundNumber = 1,
                        totalRounds = 1,
                    ),
                )
            } else {
                listOf(
                    ExpandedStep(
                        pose = pose,
                        side = BodySide.NONE,
                        breaths = safeBreaths,
                        holdSecondsOverride = null,
                        transitionCue = cue,
                        roundNumber = 1,
                        totalRounds = 1,
                    )
                )
            }

            return PracticeSessionEngine(
                routineId = "single_${pose.id}",
                routineTitle = pose.englishName,
                chapter = pose.chapter,
                steps = singleSteps,
                initialPreferences = preferences,
                startEpochMs = startEpochMs,
                voiceCueScheduler = voiceCueScheduler,
            )
        }
    }

    init {
        require(steps.isNotEmpty()) { "PracticeSessionEngine requires at least one step" }
    }

    private var cameraCoachEnabled: Boolean = initialPreferences.cameraCoachEnabled
    private var waitUntilAligned: Boolean = initialPreferences.waitUntilAligned
    private var showDiffOverlay: Boolean = initialPreferences.showDiffOverlay
    private var voiceEnabled: Boolean = initialPreferences.voiceEnabled
    private val secondsPerBreath: Int = initialPreferences.secondsPerBreath.coerceAtLeast(1)

    private var usedCameraCoachAnyTime: Boolean = cameraCoachEnabled
    private var framingCompletedOnce: Boolean = !cameraCoachEnabled

    private var currentStepIndex: Int = 0
    private var phase: SessionPhase = if (cameraCoachEnabled) {
        SessionPhase.FRAMING_CHECK
    } else {
        SessionPhase.HOLDING
    }
    private var phaseBeforePause: SessionPhase? = null

    private var framingElapsedMs: Long = 0L
    private var framingOkSinceMs: Long? = null
    private var sideTransitionElapsedMs: Long = 0L

    private var stepHoldElapsedMs: Long = 0L
    private var totalSessionElapsedMs: Long = 0L

    private var isAligned: Boolean = false
    private var alignmentScore: Int = 0
    private var belowDropThresholdSinceMs: Long? = null
    private var manualTimerOverride: Boolean = false
    private var latestEvaluation: PoseEvaluationResult? = null

    private var alignmentScoreSum: Long = 0L
    private var alignmentScoreSamples: Int = 0

    private var activeSpokenCue: String? = null
    private var lastSpeechEventId: Long = 0L
    private var playAlignedChimeEventId: Long = 0L
    private var completedRecord: PracticeSessionRecord? = null

    private val _uiState: MutableStateFlow<PracticeSessionUiState>
    val uiState: StateFlow<PracticeSessionUiState>

    val currentState: PracticeSessionUiState
        get() = _uiState.value

    init {
        val firstStep = steps[0]
        if (cameraCoachEnabled) {
            emitSpeech("Step into view on your mat for ${firstStep.pose.englishName}.")
        } else {
            emitSpeech(stepStartAnnouncement(firstStep))
        }
        _uiState = MutableStateFlow(buildUiState())
        uiState = _uiState.asStateFlow()
    }

    fun onPoseEvaluation(
        eval: PoseEvaluationResult,
        nowMs: Long,
    ): PracticeSessionUiState {
        if (!cameraCoachEnabled || phase == SessionPhase.PAUSED || phase == SessionPhase.COMPLETED) {
            return publishState()
        }

        latestEvaluation = eval
        alignmentScore = eval.alignmentScore

        when (phase) {
            SessionPhase.FRAMING_CHECK -> {
                if (eval.framingOk) {
                    val since = framingOkSinceMs
                    if (since == null || nowMs < since) {
                        framingOkSinceMs = nowMs
                    } else if (nowMs - since >= FRAMING_OK_REQUIRED_MS) {
                        finishFramingCheck()
                    }
                } else {
                    framingOkSinceMs = null
                }
            }

            SessionPhase.SIDE_TRANSITION -> {
                // Keep camera overlay live during brief bilateral side transition.
            }

            SessionPhase.ALIGNING,
            SessionPhase.HOLDING -> {
                if (eval.framingOk) {
                    alignmentScoreSum += eval.alignmentScore
                    alignmentScoreSamples += 1
                }
                applyAlignmentHysteresis(eval, nowMs)
            }

            SessionPhase.PAUSED,
            SessionPhase.COMPLETED -> Unit
        }

        return publishState()
    }

    fun onTick(deltaMs: Long, nowMs: Long): PracticeSessionUiState {
        if (deltaMs <= 0L || phase == SessionPhase.PAUSED || phase == SessionPhase.COMPLETED) {
            return publishState()
        }

        totalSessionElapsedMs += deltaMs

        when (phase) {
            SessionPhase.FRAMING_CHECK -> {
                framingElapsedMs += deltaMs
                if (framingElapsedMs >= FRAMING_MAX_DURATION_MS) {
                    finishFramingCheck()
                }
            }

            SessionPhase.SIDE_TRANSITION -> {
                sideTransitionElapsedMs += deltaMs
                if (sideTransitionElapsedMs >= SIDE_TRANSITION_DURATION_MS) {
                    sideTransitionElapsedMs = 0L
                    phase = defaultActivePhase()
                }
            }

            SessionPhase.ALIGNING -> {
                if (!cameraCoachEnabled || !waitUntilAligned || manualTimerOverride) {
                    phase = SessionPhase.HOLDING
                    advanceHoldTimer(deltaMs, nowMs)
                }
            }

            SessionPhase.HOLDING -> {
                advanceHoldTimer(deltaMs, nowMs)
            }

            SessionPhase.PAUSED,
            SessionPhase.COMPLETED -> Unit
        }

        return publishState()
    }

    fun togglePause(): PracticeSessionUiState {
        if (phase == SessionPhase.COMPLETED) {
            return publishState()
        }

        if (phase == SessionPhase.PAUSED) {
            phase = phaseBeforePause ?: defaultActivePhase()
            phaseBeforePause = null
            belowDropThresholdSinceMs = null
            framingOkSinceMs = null
        } else {
            phaseBeforePause = phase
            phase = SessionPhase.PAUSED
        }
        return publishState()
    }

    fun pauseForInterruption(): PracticeSessionUiState {
        if (phase != SessionPhase.PAUSED && phase != SessionPhase.COMPLETED) {
            phaseBeforePause = phase
            phase = SessionPhase.PAUSED
        }
        return publishState()
    }

    fun nextStep(nowMs: Long = 0L): PracticeSessionUiState {
        if (phase == SessionPhase.COMPLETED) {
            return publishState()
        }

        if (currentStepIndex + 1 >= steps.size) {
            completeSession(nowMs)
            return publishState()
        }

        val previousStep = steps[currentStepIndex]
        currentStepIndex += 1
        val next = steps[currentStepIndex]
        resetStepTracking()
        framingCompletedOnce = true

        val targetPhase = defaultActivePhase()
        if (phase == SessionPhase.PAUSED) {
            phaseBeforePause = targetPhase
        } else {
            phase = targetPhase
        }

        emitStepTransitionSpeech(previousStep, next)
        return publishState()
    }

    fun previousStep(nowMs: Long = 0L): PracticeSessionUiState {
        if (phase == SessionPhase.COMPLETED) {
            return publishState()
        }

        if (currentStepIndex > 0) {
            currentStepIndex -= 1
        }
        resetStepTracking()
        framingCompletedOnce = true

        val targetPhase = defaultActivePhase()
        if (phase == SessionPhase.PAUSED) {
            phaseBeforePause = targetPhase
        } else {
            phase = targetPhase
        }

        emitSpeech(stepStartAnnouncement(steps[currentStepIndex]))
        return publishState()
    }

    fun overrideStartTimer(nowMs: Long = 0L): PracticeSessionUiState {
        if (phase == SessionPhase.COMPLETED || phase == SessionPhase.PAUSED) {
            return publishState()
        }

        framingCompletedOnce = true
        framingOkSinceMs = null
        sideTransitionElapsedMs = 0L
        manualTimerOverride = true
        phase = SessionPhase.HOLDING

        val remaining = computeRemainingBreaths()
        val unit = if (remaining == 1) "breath" else "breaths"
        emitSpeech("Starting hold timer. Hold for $remaining $unit.")
        return publishState()
    }

    fun toggleDiffOverlay(): PracticeSessionUiState {
        showDiffOverlay = !showDiffOverlay
        return publishState()
    }

    fun toggleVoice(): PracticeSessionUiState {
        voiceEnabled = !voiceEnabled
        if (!voiceEnabled) {
            activeSpokenCue = null
        }
        return publishState()
    }

    fun setCameraCoachEnabled(enabled: Boolean, nowMs: Long = 0L): PracticeSessionUiState {
        if (cameraCoachEnabled == enabled) {
            return publishState()
        }

        cameraCoachEnabled = enabled
        if (enabled) {
            usedCameraCoachAnyTime = true
            val targetPhase = when {
                !framingCompletedOnce -> {
                    framingElapsedMs = 0L
                    framingOkSinceMs = null
                    SessionPhase.FRAMING_CHECK
                }
                waitUntilAligned && !manualTimerOverride && !isAligned -> SessionPhase.ALIGNING
                else -> SessionPhase.HOLDING
            }

            if (phase == SessionPhase.PAUSED) {
                phaseBeforePause = targetPhase
            } else if (phase != SessionPhase.COMPLETED && phase != SessionPhase.SIDE_TRANSITION) {
                phase = targetPhase
            }
        } else {
            latestEvaluation = null
            alignmentScore = 0
            isAligned = false
            belowDropThresholdSinceMs = null
            framingOkSinceMs = null

            if (phase == SessionPhase.PAUSED) {
                if (phaseBeforePause == SessionPhase.FRAMING_CHECK ||
                    phaseBeforePause == SessionPhase.ALIGNING
                ) {
                    phase = SessionPhase.HOLDING
                    phaseBeforePause = null
                }
            } else if (phase == SessionPhase.FRAMING_CHECK || phase == SessionPhase.ALIGNING) {
                phase = SessionPhase.HOLDING
            }

            if (phase != SessionPhase.COMPLETED) {
                emitSpeech("Audio guide mode. Hold ${steps[currentStepIndex].pose.englishName}.")
            }
        }

        return publishState()
    }

    private fun finishFramingCheck() {
        framingCompletedOnce = true
        framingOkSinceMs = null
        phase = defaultActivePhase()
        emitSpeech(stepStartAnnouncement(steps[currentStepIndex]))
    }

    private fun applyAlignmentHysteresis(eval: PoseEvaluationResult, nowMs: Long) {
        val meetsEnterCondition = eval.lowVisibilityFallback ||
            (eval.framingOk && eval.alignmentScore >= ALIGN_ENTER_THRESHOLD && !eval.hasSafetyViolation)
        val meetsDropCondition = !eval.lowVisibilityFallback &&
            (!eval.framingOk || eval.alignmentScore < ALIGN_DROP_THRESHOLD || eval.hasSafetyViolation)

        if (!isAligned) {
            belowDropThresholdSinceMs = null
            if (meetsEnterCondition) {
                isAligned = true
                playAlignedChimeEventId += 1L
                if (phase == SessionPhase.ALIGNING) {
                    phase = SessionPhase.HOLDING
                }
                val alignedCue = voiceCueScheduler.onAligned(computeRemainingBreaths(), nowMs)
                if (alignedCue != null) {
                    emitSpeech(alignedCue)
                }
            } else {
                val cueRuleId = eval.topCueRuleId ?: if (!eval.framingOk) FRAMING_HINT_RULE_ID else null
                val cueText = eval.topSpokenCue ?: eval.framingHint
                val spokenCue = voiceCueScheduler.onViolation(cueRuleId, cueText, nowMs)
                if (spokenCue != null) {
                    emitSpeech(spokenCue)
                }
            }
        } else {
            if (meetsDropCondition) {
                val dropSince = belowDropThresholdSinceMs
                if (dropSince == null || nowMs < dropSince) {
                    belowDropThresholdSinceMs = nowMs
                } else if (nowMs - dropSince >= ALIGN_DROP_PERSISTENCE_MS) {
                    isAligned = false
                    belowDropThresholdSinceMs = null
                    if (waitUntilAligned && !manualTimerOverride && phase == SessionPhase.HOLDING) {
                        phase = SessionPhase.ALIGNING
                    }
                    val cueRuleId = eval.topCueRuleId ?: if (!eval.framingOk) FRAMING_HINT_RULE_ID else null
                    val cueText = eval.topSpokenCue ?: eval.framingHint
                    val spokenCue = voiceCueScheduler.onViolation(cueRuleId, cueText, nowMs)
                    if (spokenCue != null) {
                        emitSpeech(spokenCue)
                    }
                }
            } else {
                belowDropThresholdSinceMs = null
            }
        }
    }

    private fun advanceHoldTimer(deltaMs: Long, nowMs: Long) {
        stepHoldElapsedMs += deltaMs
        val targetHoldMs = currentStepHoldMs()
        if (stepHoldElapsedMs >= targetHoldMs) {
            if (currentStepIndex + 1 >= steps.size) {
                completeSession(nowMs)
            } else {
                advanceToNextStepAutomatically()
            }
        }
    }

    private fun advanceToNextStepAutomatically() {
        val previousStep = steps[currentStepIndex]
        currentStepIndex += 1
        val next = steps[currentStepIndex]
        resetStepTracking()

        val isBilateralSwitch = isBilateralSideSwitch(previousStep, next)
        if (isBilateralSwitch) {
            phase = SessionPhase.SIDE_TRANSITION
            sideTransitionElapsedMs = 0L
            emitSpeech(SWITCH_SIDES_CUE)
        } else {
            phase = defaultActivePhase()
            emitStepTransitionSpeech(previousStep, next)
        }
    }

    private fun completeSession(nowMs: Long) {
        phase = SessionPhase.COMPLETED
        phaseBeforePause = null
        stepHoldElapsedMs = currentStepHoldMs()

        val averageAlignment = if (alignmentScoreSamples > 0) {
            (alignmentScoreSum.toDouble() / alignmentScoreSamples.toDouble())
                .roundToInt()
                .coerceIn(0, 100)
        } else {
            null
        }

        val completedAt = if (startEpochMs > 0L) {
            startEpochMs + totalSessionElapsedMs
        } else {
            nowMs
        }

        completedRecord = PracticeSessionRecord(
            id = 0L,
            routineId = routineId,
            routineTitle = routineTitle,
            chapter = chapter,
            completedAtEpochMs = completedAt,
            durationSeconds = (totalSessionElapsedMs / 1000L).toInt(),
            averageAlignmentPercent = averageAlignment,
            usedCameraCoach = usedCameraCoachAnyTime,
        )

        emitSpeech("Practice complete. Well done.")
    }

    private fun resetStepTracking() {
        stepHoldElapsedMs = 0L
        sideTransitionElapsedMs = 0L
        isAligned = false
        belowDropThresholdSinceMs = null
        manualTimerOverride = false
        voiceCueScheduler.resetForStep()
    }

    private fun defaultActivePhase(): SessionPhase {
        return if (cameraCoachEnabled && waitUntilAligned) {
            SessionPhase.ALIGNING
        } else {
            SessionPhase.HOLDING
        }
    }

    private fun isBilateralSideSwitch(previous: ExpandedStep, next: ExpandedStep): Boolean {
        return previous.pose.id == next.pose.id &&
            previous.side == BodySide.RIGHT &&
            next.side == BodySide.LEFT
    }

    private fun emitStepTransitionSpeech(previous: ExpandedStep, next: ExpandedStep) {
        val announcement = when {
            isBilateralSideSwitch(previous, next) -> SWITCH_SIDES_CUE
            next.roundNumber > previous.roundNumber -> {
                "Round ${next.roundNumber} of ${next.totalRounds}. ${next.pose.englishName}${sideSuffix(next.side)}."
            }
            else -> stepStartAnnouncement(next)
        }
        emitSpeech(announcement)
    }

    private fun stepStartAnnouncement(step: ExpandedStep): String {
        val sideText = sideSuffix(step.side)
        val cue = step.transitionCue.trim()
        return if (cue.isNotEmpty()) {
            "${step.pose.englishName}$sideText. $cue"
        } else {
            val unit = if (step.breaths == 1) "breath" else "breaths"
            "${step.pose.englishName}$sideText. Hold for ${step.breaths} $unit."
        }
    }

    private fun sideSuffix(side: BodySide): String = when (side) {
        BodySide.RIGHT -> " — right side"
        BodySide.LEFT -> " — left side"
        BodySide.NONE -> ""
    }

    private fun emitSpeech(cue: String) {
        if (!voiceEnabled) {
            return
        }
        activeSpokenCue = cue
        lastSpeechEventId += 1L
    }

    private fun currentStepHoldMs(): Long {
        val step = steps[currentStepIndex]
        val holdSeconds = (step.holdSecondsOverride ?: (step.breaths * secondsPerBreath)).coerceAtLeast(1)
        return holdSeconds * 1000L
    }

    private fun computeRemainingBreaths(): Int {
        val step = steps[currentStepIndex]
        val totalBreaths = step.breaths.coerceAtLeast(1)
        val holdMs = currentStepHoldMs()
        val remainingMs = (holdMs - stepHoldElapsedMs).coerceAtLeast(0L)
        if (remainingMs == 0L) {
            return 0
        }
        val msPerBreath = holdMs.toDouble() / totalBreaths.toDouble()
        return ceil(remainingMs / msPerBreath).toInt().coerceIn(0, totalBreaths)
    }

    private fun buildUiState(): PracticeSessionUiState {
        val step = steps[currentStepIndex]
        val totalBreaths = step.breaths.coerceAtLeast(1)
        val holdMs = currentStepHoldMs()
        val remainingMs = (holdMs - stepHoldElapsedMs).coerceAtLeast(0L)
        val remainingHoldSeconds = ceil(remainingMs / 1000.0).toInt().coerceAtLeast(0)
        val remainingBreaths = computeRemainingBreaths()
        val progress = (stepHoldElapsedMs.toFloat() / holdMs.toFloat()).coerceIn(0f, 1f)
        val canOverride = phase == SessionPhase.FRAMING_CHECK ||
            phase == SessionPhase.SIDE_TRANSITION ||
            (phase == SessionPhase.ALIGNING && !manualTimerOverride)

        return PracticeSessionUiState(
            routineId = routineId,
            routineTitle = routineTitle,
            chapter = chapter,
            phase = phase,
            currentStepIndex = currentStepIndex,
            totalSteps = steps.size,
            currentRound = step.roundNumber,
            totalRounds = step.totalRounds,
            currentPose = step.pose,
            currentSide = step.side,
            transitionCue = step.transitionCue,
            remainingBreaths = remainingBreaths,
            totalBreaths = totalBreaths,
            breathProgressFraction = progress,
            remainingHoldSeconds = remainingHoldSeconds,
            elapsedSeconds = (totalSessionElapsedMs / 1000L).toInt(),
            isAligned = isAligned,
            alignmentScore = alignmentScore,
            latestEvaluation = latestEvaluation,
            activeSpokenCue = activeSpokenCue,
            lastSpeechEventId = lastSpeechEventId,
            playAlignedChimeEventId = playAlignedChimeEventId,
            cameraCoachEnabled = cameraCoachEnabled,
            waitUntilAligned = waitUntilAligned,
            showDiffOverlay = showDiffOverlay,
            voiceEnabled = voiceEnabled,
            secondsPerBreath = secondsPerBreath,
            canManualOverrideTimer = canOverride,
            completedRecord = completedRecord,
        )
    }

    private fun publishState(): PracticeSessionUiState {
        val snapshot = buildUiState()
        _uiState.value = snapshot
        return snapshot
    }
}
