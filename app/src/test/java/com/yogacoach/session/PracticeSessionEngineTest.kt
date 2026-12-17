package com.yogacoach.session

import com.yogacoach.model.BodySide
import com.yogacoach.model.Chapter
import com.yogacoach.model.PoseEvaluationResult
import com.yogacoach.model.PoseStepInstruction
import com.yogacoach.model.PracticePreferences
import com.yogacoach.model.RoutineStep
import com.yogacoach.model.YogaPose
import com.yogacoach.model.YogaRoutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeSessionEngineTest {

    // -------------------------------------------------------------------------
    // VoiceCueScheduler tests (persistence >= 900ms, cooldown >= 4500ms)
    // -------------------------------------------------------------------------

    @Test
    fun voiceCueScheduler_enforces900msPersistenceAnd4500msCooldown() {
        val scheduler = VoiceCueScheduler()

        // Violation starts at t = 1000ms.
        assertNull(scheduler.onViolation("knee", "Bend your front knee", 1000L))
        assertNull(scheduler.onViolation("knee", "Bend your front knee", 1500L))
        assertNull(scheduler.onViolation("knee", "Bend your front knee", 1899L))

        // At 900ms continuous persistence -> speaks!
        assertEquals("Bend your front knee", scheduler.onViolation("knee", "Bend your front knee", 1900L))

        // During < 4500ms cooldown -> silent even for ongoing violation.
        assertNull(scheduler.onViolation("knee", "Bend your front knee", 3000L))
        assertNull(scheduler.onViolation("knee", "Bend your front knee", 6399L))

        // At >= 4500ms since last spoken (1900 + 4500 = 6400) -> speaks again!
        assertEquals("Bend your front knee", scheduler.onViolation("knee", "Bend your front knee", 6400L))
    }

    @Test
    fun voiceCueScheduler_resetsPersistenceWhenBriefViolationClearsAndConfirmsAlignmentOnce() {
        val scheduler = VoiceCueScheduler()

        // Brief 500ms wobble clears -> never speaks.
        assertNull(scheduler.onViolation("arm", "Lift your front arm", 1000L))
        assertNull(scheduler.onViolation("arm", "Lift your front arm", 1500L))
        assertNull(scheduler.onViolation(null, null, 1600L))

        // Re-appearing violation must persist a fresh 900ms from 2000ms.
        assertNull(scheduler.onViolation("arm", "Lift your front arm", 2000L))
        assertNull(scheduler.onViolation("arm", "Lift your front arm", 2800L))
        assertEquals("Lift your front arm", scheduler.onViolation("arm", "Lift your front arm", 2900L))

        // Alignment confirmation speaks once per step until resetForStep().
        val alignedCue = scheduler.onAligned(breaths = 5, nowMs = 3100L)
        assertNotNull(alignedCue)
        assertTrue(alignedCue!!.contains("5 breaths"))
        assertNull(scheduler.onAligned(breaths = 5, nowMs = 4000L))

        scheduler.resetForStep()
        val alignedCueAfterReset = scheduler.onAligned(breaths = 1, nowMs = 4500L)
        assertNotNull(alignedCueAfterReset)
        assertTrue(alignedCueAfterReset!!.contains("1 breath"))
    }

    // -------------------------------------------------------------------------
    // Framing check & Hysteresis gate tests
    // -------------------------------------------------------------------------

    @Test
    fun cameraCoach_framingCheckAdvancesAfter600msFramingOkOr5sTimeout() {
        val pose = mountainPose()
        val engine = PracticeSessionEngine.forSinglePose(
            pose = pose,
            preferences = PracticePreferences(cameraCoachEnabled = true, waitUntilAligned = true),
        )

        assertEquals(SessionPhase.FRAMING_CHECK, engine.currentState.phase)
        assertTrue(engine.currentState.canManualOverrideTimer)

        // Framing OK starts at t = 100ms, still checking at 699ms (599ms elapsed).
        engine.onPoseEvaluation(eval(score = 70, framingOk = true), nowMs = 100L)
        engine.onPoseEvaluation(eval(score = 70, framingOk = true), nowMs = 699L)
        assertEquals(SessionPhase.FRAMING_CHECK, engine.currentState.phase)

        // At 700ms (600ms continuous framingOk) -> advances to ALIGNING!
        engine.onPoseEvaluation(eval(score = 70, framingOk = true), nowMs = 700L)
        assertEquals(SessionPhase.ALIGNING, engine.currentState.phase)

        // Separate engine tests the 5s framing timeout fallback.
        val timeoutEngine = PracticeSessionEngine.forSinglePose(
            pose = pose,
            preferences = PracticePreferences(cameraCoachEnabled = true, waitUntilAligned = true),
        )
        timeoutEngine.onTick(deltaMs = 4000L, nowMs = 4000L)
        assertEquals(SessionPhase.FRAMING_CHECK, timeoutEngine.currentState.phase)
        timeoutEngine.onTick(deltaMs = 1000L, nowMs = 5000L)
        assertEquals(SessionPhase.ALIGNING, timeoutEngine.currentState.phase)
    }

    @Test
    fun hysteresisGate_entersAt80Survives800msDipBelow68AndDropsAfter1200ms() {
        val pose = mountainPose()
        val engine = PracticeSessionEngine.forSinglePose(
            pose = pose,
            preferences = PracticePreferences(
                cameraCoachEnabled = true,
                waitUntilAligned = true,
                secondsPerBreath = 5,
            ),
            breaths = 4,
        )

        // Pass framing check.
        engine.onPoseEvaluation(eval(score = 75, framingOk = true), nowMs = 0L)
        engine.onPoseEvaluation(eval(score = 75, framingOk = true), nowMs = 600L)
        assertEquals(SessionPhase.ALIGNING, engine.currentState.phase)
        assertFalse(engine.currentState.isAligned)

        // Safety violation blocks alignment even when score >= 80.
        engine.onPoseEvaluation(eval(score = 88, hasSafetyViolation = true), nowMs = 800L)
        assertFalse(engine.currentState.isAligned)
        assertEquals(SessionPhase.ALIGNING, engine.currentState.phase)

        // Enter aligned at score >= 80 and no safety violation.
        val chimeBefore = engine.currentState.playAlignedChimeEventId
        engine.onPoseEvaluation(eval(score = 84, hasSafetyViolation = false), nowMs = 1000L)
        assertTrue(engine.currentState.isAligned)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)
        assertEquals(chimeBefore + 1L, engine.currentState.playAlignedChimeEventId)

        // Hysteresis band (68..79) stays aligned indefinitely.
        engine.onPoseEvaluation(eval(score = 72), nowMs = 2000L)
        engine.onPoseEvaluation(eval(score = 70), nowMs = 4000L)
        assertTrue(engine.currentState.isAligned)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)

        // Brief dip below 68 for 800ms keeps isAligned == true and HOLDING.
        engine.onPoseEvaluation(eval(score = 55), nowMs = 5000L)
        engine.onPoseEvaluation(eval(score = 55), nowMs = 5800L)
        assertTrue("Expected brief 800ms dip to stay aligned", engine.currentState.isAligned)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)

        // Recovering into 68..79 cancels the dip timer cleanly.
        engine.onPoseEvaluation(eval(score = 72), nowMs = 5900L)
        assertTrue(engine.currentState.isAligned)

        // Sustained dip below 68 for >= 1200ms drops alignment and pauses breath hold timer.
        engine.onPoseEvaluation(
            eval(score = 55, topCueRuleId = "spine", topSpokenCue = "Stack shoulders over hips"),
            nowMs = 7000L,
        )
        engine.onPoseEvaluation(
            eval(score = 55, topCueRuleId = "spine", topSpokenCue = "Stack shoulders over hips"),
            nowMs = 8199L,
        )
        assertTrue(engine.currentState.isAligned)

        engine.onPoseEvaluation(
            eval(score = 55, topCueRuleId = "spine", topSpokenCue = "Stack shoulders over hips"),
            nowMs = 8200L,
        )
        assertFalse("Expected >= 1200ms dip below 68 to drop alignment", engine.currentState.isAligned)
        assertEquals(SessionPhase.ALIGNING, engine.currentState.phase)

        // Breath timer does not advance while back in ALIGNING.
        val remainingBefore = engine.currentState.remainingHoldSeconds
        engine.onTick(deltaMs = 3000L, nowMs = 11_200L)
        assertEquals(remainingBefore, engine.currentState.remainingHoldSeconds)
    }

    @Test
    fun lowVisibilityFallback_satisfiesAlignmentGateAutomatically() {
        val pose = mountainPose()
        val engine = PracticeSessionEngine.forSinglePose(
            pose = pose,
            preferences = PracticePreferences(cameraCoachEnabled = true, waitUntilAligned = true),
        )

        // Advance past framing check.
        engine.onTick(deltaMs = 5000L, nowMs = 5000L)
        assertEquals(SessionPhase.ALIGNING, engine.currentState.phase)

        engine.onPoseEvaluation(
            PoseEvaluationResult(
                alignmentScore = 100,
                hasSafetyViolation = false,
                framingOk = true,
                lowVisibilityFallback = true,
            ),
            nowMs = 5200L,
        )
        assertTrue(engine.currentState.isAligned)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)
    }

    // -------------------------------------------------------------------------
    // Bilateral Right -> Left & Multi-round (5 rounds) tests
    // -------------------------------------------------------------------------

    @Test
    fun bilateralPose_automaticallyTransitionsFromRightToLeftWithSideSwitchAnnouncement() {
        val warrior = warriorTwoPose()
        val engine = PracticeSessionEngine.forSinglePose(
            pose = warrior,
            preferences = PracticePreferences(
                cameraCoachEnabled = false,
                secondsPerBreath = 5,
            ),
            breaths = 2, // 10 seconds per side
        )

        assertEquals(2, engine.currentState.totalSteps)
        assertEquals(BodySide.RIGHT, engine.currentState.currentSide)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)

        // Hold Right side for full 10 seconds -> transitions to SIDE_TRANSITION on LEFT side.
        engine.onTick(deltaMs = 5000L, nowMs = 5000L)
        assertEquals(1, engine.currentState.remainingBreaths)
        assertEquals(BodySide.RIGHT, engine.currentState.currentSide)

        engine.onTick(deltaMs = 5000L, nowMs = 10_000L)
        assertEquals(SessionPhase.SIDE_TRANSITION, engine.currentState.phase)
        assertEquals(BodySide.LEFT, engine.currentState.currentSide)
        assertEquals(1, engine.currentState.currentStepIndex)
        assertEquals(PracticeSessionEngine.SWITCH_SIDES_CUE, engine.currentState.activeSpokenCue)

        // After 2000ms side transition -> enters HOLDING for Left side.
        engine.onTick(deltaMs = 2000L, nowMs = 12_000L)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)
        assertEquals(BodySide.LEFT, engine.currentState.currentSide)
        assertEquals(2, engine.currentState.remainingBreaths)

        // Complete Left side hold -> COMPLETED.
        engine.onTick(deltaMs = 10_000L, nowMs = 22_000L)
        assertEquals(SessionPhase.COMPLETED, engine.currentState.phase)
        assertNotNull(engine.currentState.completedRecord)
        assertEquals(22, engine.currentState.completedRecord!!.durationSeconds)
    }

    @Test
    fun multiRoundRoutine_tracksFiveRoundsAndAnnouncesRoundAdvances() {
        val mountain = mountainPose()
        val forwardFold = forwardFoldPose()
        val routine = YogaRoutine(
            id = "sun_flow_5",
            chapter = Chapter.MORNING,
            title = "Five-Round Energizer",
            subtitle = "Flow steadily for 5 rounds",
            estimatedMinutes = 8,
            rounds = 5,
            steps = listOf(
                RoutineStep(1, mountain.id, breaths = 1, transitionCue = "Reach tall."),
                RoutineStep(2, forwardFold.id, breaths = 1, transitionCue = "Fold forward."),
            ),
        )

        val engine = PracticeSessionEngine(
            routine = routine,
            posesById = mapOf(mountain.id to mountain, forwardFold.id to forwardFold),
            preferences = PracticePreferences(cameraCoachEnabled = false, secondsPerBreath = 3),
        )

        assertEquals(10, engine.currentState.totalSteps)
        assertEquals(5, engine.currentState.totalRounds)
        assertEquals(1, engine.currentState.currentRound)

        val roundAnnouncements = mutableListOf<String>()
        var clockMs = 0L
        while (engine.currentState.phase != SessionPhase.COMPLETED) {
            val prevRound = engine.currentState.currentRound
            clockMs += 3000L
            engine.onTick(deltaMs = 3000L, nowMs = clockMs)
            val newRound = engine.currentState.currentRound
            if (newRound > prevRound) {
                engine.currentState.activeSpokenCue?.let { roundAnnouncements.add(it) }
            }
        }

        assertEquals(SessionPhase.COMPLETED, engine.currentState.phase)
        assertEquals(5, engine.currentState.currentRound)
        assertEquals(4, roundAnnouncements.size)
        assertTrue(roundAnnouncements[0].contains("Round 2 of 5"))
        assertTrue(roundAnnouncements[1].contains("Round 3 of 5"))
        assertTrue(roundAnnouncements[2].contains("Round 4 of 5"))
        assertTrue(roundAnnouncements[3].contains("Round 5 of 5"))
        assertEquals(30, engine.currentState.completedRecord!!.durationSeconds)
    }

    // -------------------------------------------------------------------------
    // Controls: override, skip, previous, pause/interruption, toggles, mode switch
    // -------------------------------------------------------------------------

    @Test
    fun controls_overrideSkipPreviousPauseInterruptionAndTogglesWorkDeterministically() {
        val mountain = mountainPose()
        val forwardFold = forwardFoldPose()
        val routine = YogaRoutine(
            id = "quick_reset",
            chapter = Chapter.AFTERNOON,
            title = "Quick Reset",
            subtitle = "Two-pose stretch",
            estimatedMinutes = 2,
            rounds = 1,
            steps = listOf(
                RoutineStep(1, mountain.id, breaths = 2, transitionCue = "Stand tall."),
                RoutineStep(2, forwardFold.id, breaths = 2, transitionCue = "Hinge at hips."),
            ),
        )

        val engine = PracticeSessionEngine(
            routine = routine,
            posesById = mapOf(mountain.id to mountain, forwardFold.id to forwardFold),
            preferences = PracticePreferences(cameraCoachEnabled = true, waitUntilAligned = true, secondsPerBreath = 5),
        )

        assertEquals(SessionPhase.FRAMING_CHECK, engine.currentState.phase)

        // Manual override starts timer directly in HOLDING without waiting for framing/alignment.
        engine.overrideStartTimer(nowMs = 100L)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)
        assertFalse(engine.currentState.canManualOverrideTimer)

        engine.onTick(deltaMs = 2000L, nowMs = 2100L)
        assertEquals(8, engine.currentState.remainingHoldSeconds)

        // Pause for interruption is idempotent and stops timer progression.
        engine.pauseForInterruption()
        engine.pauseForInterruption()
        assertEquals(SessionPhase.PAUSED, engine.currentState.phase)
        engine.onTick(deltaMs = 5000L, nowMs = 7100L)
        assertEquals(8, engine.currentState.remainingHoldSeconds)
        assertEquals(2, engine.currentState.elapsedSeconds)

        // Resume restores HOLDING cleanly.
        engine.togglePause()
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)

        // Toggle overlay & voice controls.
        assertTrue(engine.currentState.showDiffOverlay)
        engine.toggleDiffOverlay()
        assertFalse(engine.currentState.showDiffOverlay)

        assertTrue(engine.currentState.voiceEnabled)
        val speechIdBeforeMute = engine.currentState.lastSpeechEventId
        engine.toggleVoice()
        assertFalse(engine.currentState.voiceEnabled)
        assertNull(engine.currentState.activeSpokenCue)

        // Skip forward to step 2 while muted (does not emit speech event).
        engine.nextStep(nowMs = 8000L)
        assertEquals(1, engine.currentState.currentStepIndex)
        assertEquals(forwardFold.id, engine.currentState.currentPose.id)
        assertEquals(SessionPhase.ALIGNING, engine.currentState.phase)
        assertEquals(speechIdBeforeMute, engine.currentState.lastSpeechEventId)

        // Previous step goes back to step 0 with full breaths reset.
        engine.previousStep(nowMs = 9000L)
        assertEquals(0, engine.currentState.currentStepIndex)
        assertEquals(mountain.id, engine.currentState.currentPose.id)
        assertEquals(2, engine.currentState.remainingBreaths)

        // Disabling camera coach mid-session transitions ALIGNING -> HOLDING seamlessly.
        engine.setCameraCoachEnabled(false, nowMs = 9500L)
        assertFalse(engine.currentState.cameraCoachEnabled)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)
    }

    // -------------------------------------------------------------------------
    // Audio-Only & Camera Coach PracticeSessionRecord generation tests
    // -------------------------------------------------------------------------

    @Test
    fun audioOnlyMode_completesWithoutCameraFramesAndLeavesAlignmentNull() {
        val pose = mountainPose()
        val engine = PracticeSessionEngine.forSinglePose(
            pose = pose,
            preferences = PracticePreferences(cameraCoachEnabled = false, secondsPerBreath = 4),
            breaths = 3, // 12 seconds
            startEpochMs = 1_700_000_000_000L,
        )

        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)
        assertFalse(engine.currentState.cameraCoachEnabled)

        repeat(12) { sec ->
            engine.onTick(deltaMs = 1000L, nowMs = (sec + 1) * 1000L)
        }

        assertEquals(SessionPhase.COMPLETED, engine.currentState.phase)
        val record = engine.currentState.completedRecord
        assertNotNull(record)
        assertEquals("single_${pose.id}", record!!.routineId)
        assertEquals(pose.englishName, record.routineTitle)
        assertEquals(pose.chapter, record.chapter)
        assertEquals(12, record.durationSeconds)
        assertEquals(1_700_000_012_000L, record.completedAtEpochMs)
        assertNull(record.averageAlignmentPercent)
        assertFalse(record.usedCameraCoach)
    }

    @Test
    fun cameraCoachMode_buildsSessionRecordWithAccurateDurationAndAverageAlignment() {
        val pose = mountainPose()
        val engine = PracticeSessionEngine.forSinglePose(
            pose = pose,
            preferences = PracticePreferences(
                cameraCoachEnabled = true,
                waitUntilAligned = true,
                secondsPerBreath = 5,
            ),
            breaths = 2, // 10s hold
            startEpochMs = 1_700_000_000_000L,
        )

        // 1s framing check.
        engine.onPoseEvaluation(eval(score = 80, framingOk = true), nowMs = 0L)
        engine.onTick(deltaMs = 1000L, nowMs = 1000L)
        engine.onPoseEvaluation(eval(score = 80, framingOk = true), nowMs = 1000L)
        assertEquals(SessionPhase.ALIGNING, engine.currentState.phase)

        // Evaluate 3 framed samples in ALIGNING/HOLDING: 80, 90, 100 -> exact average = 90.
        engine.onPoseEvaluation(eval(score = 80, framingOk = true), nowMs = 1500L)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)
        engine.onPoseEvaluation(eval(score = 90, framingOk = true), nowMs = 3000L)
        engine.onPoseEvaluation(eval(score = 100, framingOk = true), nowMs = 6000L)

        // Hold for 10s -> total session duration = 1s + 10s = 11s.
        engine.onTick(deltaMs = 5000L, nowMs = 6500L)
        engine.onTick(deltaMs = 5000L, nowMs = 11_500L)

        assertEquals(SessionPhase.COMPLETED, engine.currentState.phase)
        val record = engine.currentState.completedRecord
        assertNotNull(record)
        assertEquals(11, record!!.durationSeconds)
        assertEquals(90, record.averageAlignmentPercent)
        assertTrue(record.usedCameraCoach)
        assertEquals(1_700_000_011_000L, record.completedAtEpochMs)
    }

    // -------------------------------------------------------------------------
    // Helpers & Fixtures
    // -------------------------------------------------------------------------

    private fun eval(
        score: Int,
        framingOk: Boolean = true,
        hasSafetyViolation: Boolean = false,
        topCueRuleId: String? = null,
        topSpokenCue: String? = null,
    ): PoseEvaluationResult = PoseEvaluationResult(
        alignmentScore = score,
        hasSafetyViolation = hasSafetyViolation,
        framingOk = framingOk,
        topCueRuleId = topCueRuleId,
        topSpokenCue = topSpokenCue,
    )

    private fun mountainPose(): YogaPose = YogaPose(
        id = "mountain",
        englishName = "Mountain Pose",
        sanskritName = "Tadasana",
        chapter = Chapter.MORNING,
        defaultBreaths = 5,
        holdDurationLabel = "5 breaths",
        isBilateral = false,
        floorLowVisibility = false,
        steps = listOf(PoseStepInstruction(1, "Root evenly through both feet and lengthen tall.", "mountain")),
        alignmentTips = listOf("Relax shoulders down."),
        canonicalSkeleton = emptyMap(),
        angleRules = emptyList(),
    )

    private fun forwardFoldPose(): YogaPose = YogaPose(
        id = "forward_fold",
        englishName = "Standing Forward Fold",
        sanskritName = "Uttanasana",
        chapter = Chapter.MORNING,
        defaultBreaths = 5,
        holdDurationLabel = "5 breaths",
        isBilateral = false,
        floorLowVisibility = false,
        steps = listOf(PoseStepInstruction(1, "Hinge smoothly from the hips.", "forward_fold")),
        alignmentTips = listOf("Keep a soft micro-bend in knees."),
        canonicalSkeleton = emptyMap(),
        angleRules = emptyList(),
    )

    private fun warriorTwoPose(): YogaPose = YogaPose(
        id = "warrior_2",
        englishName = "Warrior II",
        sanskritName = "Virabhadrasana II",
        chapter = Chapter.MORNING,
        defaultBreaths = 5,
        holdDurationLabel = "5 breaths per side",
        isBilateral = true,
        floorLowVisibility = false,
        steps = listOf(PoseStepInstruction(1, "Step wide and reach out through both arms.", "warrior_2")),
        alignmentTips = listOf("Stack front knee over ankle."),
        canonicalSkeleton = emptyMap(),
        angleRules = emptyList(),
    )
}
