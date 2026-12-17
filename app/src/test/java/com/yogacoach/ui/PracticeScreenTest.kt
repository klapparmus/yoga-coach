package com.yogacoach.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.yogacoach.catalog.YogaCatalog
import com.yogacoach.model.BodySide
import com.yogacoach.model.PracticePreferences
import com.yogacoach.model.PracticeSessionRecord
import com.yogacoach.poseengine.PoseDiffEvaluator
import com.yogacoach.session.SessionPhase
import com.yogacoach.storage.InMemoryPracticeDataSource
import com.yogacoach.storage.PracticeDataSource
import com.yogacoach.storage.PracticeStats
import com.yogacoach.ui.practice.PracticeScreen
import com.yogacoach.ui.practice.PracticeViewModel
import com.yogacoach.vision.SimulatedPoseFeed
import com.yogacoach.vision.SimulatedPoseMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PracticeScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun audioOnlyFallbackRendersSilhouetteHeaderBreathStatusAndMatControlsWithoutCameraPermission() {
        val repository = InMemoryPracticeDataSource()

        composeRule.setContent {
            PracticeScreen(
                routineId = "morning_sun_salutation_a",
                singlePoseId = null,
                overrideCameraCoach = false,
                repository = repository,
                onClose = {},
                onSessionComplete = {},
            )
        }

        composeRule.onNodeWithTag("practice_audio_fallback").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_hud_header").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_voice_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_permission_card").assertDoesNotExist()

        composeRule.onNodeWithText("Sun Salutation A").assertIsDisplayed()
        composeRule.onNodeWithText("Mountain Pose").assertIsDisplayed()
        composeRule.onNodeWithText("STEP 1 OF 60").assertIsDisplayed()

        composeRule.onNodeWithTag("practice_btn_previous").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_btn_pause").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_btn_skip").assertIsDisplayed()

        // Pause toggles cleanly to Resume
        composeRule.onNodeWithTag("practice_btn_pause").performClick()
        composeRule.onNodeWithTag("practice_btn_pause").assertTextContains("Resume")

        // Skip advances cleanly to step 2 (Upward Salute)
        composeRule.onNodeWithTag("practice_btn_skip").performClick()
        composeRule.onNodeWithText("Upward Salute").assertIsDisplayed()
        composeRule.onNodeWithText("STEP 2 OF 60").assertIsDisplayed()
    }

    @Test
    fun cameraDeniedShowsPrivacyRationaleCardAndSwitchesCleanlyToAudioOnly() {
        val repository = InMemoryPracticeDataSource()

        composeRule.setContent {
            PracticeScreen(
                routineId = "afternoon_midday_pick_me_up",
                singlePoseId = null,
                overrideCameraCoach = true,
                repository = repository,
                onClose = {},
                onSessionComplete = {},
            )
        }

        composeRule.onNodeWithTag("practice_permission_card").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Posture coaching runs 100% on your device. No video is ever recorded or uploaded.",
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Allow Camera").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_btn_audio_only").assertIsDisplayed()

        composeRule.onNodeWithTag("practice_btn_audio_only").performClick()

        composeRule.onNodeWithTag("practice_audio_fallback").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_permission_card").assertDoesNotExist()
    }

    @Test
    fun grantingCameraPermissionAfterSystemPauseResumesCameraCoachingAndProcessesFrames() {
        val repository = InMemoryPracticeDataSource()
        var nowMs = 1_000L
        val vm = PracticeViewModel(
            routineId = null,
            singlePoseId = "warrior_2",
            overrideCameraCoach = true,
            repository = repository,
            simulatedPoseEnabled = false,
            clockMs = { nowMs },
            autoStartTicker = false,
            initialHasCameraPermission = false,
        )

        assertTrue(vm.awaitingCameraPermission.value)
        vm.pauseForInterruption()
        assertEquals(SessionPhase.PAUSED, vm.uiState.value.phase)

        // User grants CAMERA permission -> resumes out of system pause into FRAMING_CHECK
        vm.onCameraPermissionStateChanged(hasPermission = true)
        assertFalse(vm.awaitingCameraPermission.value)
        assertEquals(SessionPhase.FRAMING_CHECK, vm.uiState.value.phase)

        // Incoming camera frames are immediately processed
        val warrior2 = requireNotNull(YogaCatalog.poseById("warrior_2"))
        vm.onPoseFrame(SimulatedPoseFeed.generateFrame(warrior2, BodySide.RIGHT, SimulatedPoseMode.ALIGNED, nowMs))
        nowMs += 700L
        vm.onPoseFrame(SimulatedPoseFeed.generateFrame(warrior2, BodySide.RIGHT, SimulatedPoseMode.ALIGNED, nowMs))
        assertEquals(SessionPhase.ALIGNING, vm.uiState.value.phase)
    }

    @Test
    fun delayedSavedAudioOnlyPreferencesWaitForLoadAndNeverShowPermissionCard() {
        val prefsGate = CompletableDeferred<PracticePreferences>()
        val delayedRepo = object : PracticeDataSource {
            override val sessionsFlow: Flow<List<PracticeSessionRecord>> = flowOf(emptyList())
            override val statsFlow: Flow<PracticeStats> = flowOf(PracticeStats(0, 0, 0, null))
            override val preferencesFlow: Flow<PracticePreferences> = flow { emit(prefsGate.await()) }
            override suspend fun recordSession(session: PracticeSessionRecord): Long = 1L
            override suspend fun getAllSessionsOnce(): List<PracticeSessionRecord> = emptyList()
            override suspend fun clearHistory() = Unit
            override suspend fun setCameraCoachEnabled(enabled: Boolean) = Unit
            override suspend fun setWaitUntilAligned(enabled: Boolean) = Unit
            override suspend fun setSecondsPerBreath(seconds: Int) = Unit
            override suspend fun setVoiceEnabled(enabled: Boolean) = Unit
            override suspend fun setShowDiffOverlay(enabled: Boolean) = Unit
        }

        composeRule.setContent {
            PracticeScreen(
                routineId = "morning_sun_salutation_a",
                singlePoseId = null,
                overrideCameraCoach = null,
                repository = delayedRepo,
                onClose = {},
                onSessionComplete = {},
                simulatedPoseEnabled = false,
            )
        }

        // Before preferences emit: calm loading canvas shown, zero camera permission card!
        composeRule.onNodeWithTag("practice_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_permission_card").assertDoesNotExist()

        prefsGate.complete(
            PracticePreferences(
                cameraCoachEnabled = false,
                waitUntilAligned = false,
                secondsPerBreath = 6,
            ),
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("practice_audio_fallback").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_permission_card").assertDoesNotExist()
    }

    @Test
    fun simulatedPoseFeedProducesCoralArrowsWhenMisalignedAndEmeraldAlignmentWhenAligned() {
        val evaluator = PoseDiffEvaluator(enableSmoothing = false)
        val posesToVerify = listOf(
            "warrior_2" to BodySide.RIGHT,
            "warrior_2" to BodySide.LEFT,
            "mountain" to BodySide.NONE,
            "chair" to BodySide.NONE,
            "downward_facing_dog" to BodySide.NONE,
            "plank" to BodySide.NONE,
        )

        var ts = 1_000L
        for ((poseId, side) in posesToVerify) {
            val pose = requireNotNull(YogaCatalog.poseById(poseId))
            evaluator.reset()

            val misalignedFrame = SimulatedPoseFeed.generateFrame(
                pose = pose,
                side = side,
                mode = SimulatedPoseMode.MISALIGNED,
                timestampMs = ts,
            )
            ts += 100L
            val misalignedEval = evaluator.evaluate(misalignedFrame, pose, side)
            assertTrue("Expected framingOk for misaligned $poseId ($side)", misalignedEval.framingOk)
            assertTrue(
                "Expected misaligned score < 80 for $poseId ($side), got ${misalignedEval.alignmentScore}",
                misalignedEval.alignmentScore < 80,
            )
            assertTrue(
                "Expected 1..2 coral arrows for $poseId ($side), got ${misalignedEval.correctionArrows.size}",
                misalignedEval.correctionArrows.size in 1..2,
            )
            assertTrue(
                "Expected at least one misaligned coral segment for $poseId ($side)",
                misalignedEval.segmentDiffs.any { !it.isAligned },
            )

            val alignedFrame = SimulatedPoseFeed.generateFrame(
                pose = pose,
                side = side,
                mode = SimulatedPoseMode.ALIGNED,
                timestampMs = ts,
            )
            ts += 100L
            val alignedEval = evaluator.evaluate(alignedFrame, pose, side)
            assertTrue("Expected framingOk for aligned $poseId ($side)", alignedEval.framingOk)
            assertTrue(
                "Expected aligned score >= 80 for $poseId ($side), got ${alignedEval.alignmentScore}",
                alignedEval.alignmentScore >= 80,
            )
            assertFalse("Expected no safety violation when aligned for $poseId", alignedEval.hasSafetyViolation)
            assertTrue(
                "Expected 0 arrows when aligned for $poseId ($side), got ${alignedEval.correctionArrows.size}",
                alignedEval.correctionArrows.isEmpty(),
            )
            assertTrue(
                "Expected all segments emerald-aligned for $poseId ($side)",
                alignedEval.segmentDiffs.all { it.isAligned },
            )
        }

        // Verify cropped framing hint & floor low-visibility fallback
        val warrior = requireNotNull(YogaCatalog.poseById("warrior_2"))
        evaluator.reset()
        val croppedEval = evaluator.evaluate(
            SimulatedPoseFeed.generateFrame(warrior, BodySide.RIGHT, SimulatedPoseMode.CROPPED_FRAMING, 5_000L),
            warrior,
            BodySide.RIGHT,
        )
        assertFalse(croppedEval.framingOk)
        assertNotNull(croppedEval.framingHint)

        val corpse = requireNotNull(YogaCatalog.poseById("corpse"))
        evaluator.reset()
        evaluator.evaluate(
            SimulatedPoseFeed.generateFrame(corpse, BodySide.NONE, SimulatedPoseMode.LOW_VISIBILITY_FLOOR, 6_000L),
            corpse,
            BodySide.NONE,
        )
        val floorFallbackEval = evaluator.evaluate(
            SimulatedPoseFeed.generateFrame(corpse, BodySide.NONE, SimulatedPoseMode.LOW_VISIBILITY_FLOOR, 8_200L),
            corpse,
            BodySide.NONE,
        )
        assertTrue(floorFallbackEval.lowVisibilityFallback)
        assertEquals(100, floorFallbackEval.alignmentScore)
    }

    @Test
    fun simulatedCameraModeRendersHudOverlayAndControlsCleanly() {
        val repository = InMemoryPracticeDataSource()

        composeRule.setContent {
            PracticeScreen(
                routineId = null,
                singlePoseId = "warrior_2",
                overrideCameraCoach = true,
                repository = repository,
                onClose = {},
                onSessionComplete = {},
                simulatedPoseEnabled = true,
            )
        }

        composeRule.onNodeWithTag("practice_hud_header").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_alignment_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_diff_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_voice_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Ideal Target").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_btn_diff_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_btn_override_timer").assertIsDisplayed()
    }

    @Test
    fun completingSinglePoseAudioSessionViaSkipPersistsRecordAndInvokesCallback() {
        val repository = InMemoryPracticeDataSource()
        var completedRecord: PracticeSessionRecord? = null

        composeRule.setContent {
            PracticeScreen(
                routineId = null,
                singlePoseId = "mountain",
                overrideCameraCoach = false,
                repository = repository,
                onClose = {},
                onSessionComplete = { record -> completedRecord = record },
            )
        }

        composeRule.onNodeWithTag("practice_audio_fallback").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_btn_skip").performClick()

        composeRule.waitUntil(timeoutMillis = 3_000L) {
            completedRecord != null
        }

        val record = requireNotNull(completedRecord)
        assertEquals("single_mountain", record.routineId)
        assertEquals("Mountain Pose", record.routineTitle)
        assertFalse(record.usedCameraCoach)
        assertNull(record.averageAlignmentPercent)

        val persisted = runBlocking { repository.getAllSessionsOnce() }
        assertEquals(1, persisted.size)
        assertEquals("single_mountain", persisted.first().routineId)
        assertFalse(persisted.first().usedCameraCoach)
    }
}
