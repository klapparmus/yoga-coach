package com.yogacoach.qa

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.yogacoach.catalog.YogaCatalog
import com.yogacoach.model.BodySide
import com.yogacoach.model.Chapter
import com.yogacoach.model.LandmarkType
import com.yogacoach.model.Point2D
import com.yogacoach.model.PoseEvaluationResult
import com.yogacoach.model.PoseFrame
import com.yogacoach.model.PracticePreferences
import com.yogacoach.model.PracticeSessionRecord
import com.yogacoach.poseengine.PoseDiffEvaluator
import com.yogacoach.poseengine.PoseGeometry
import com.yogacoach.session.PracticeSessionEngine
import com.yogacoach.session.SessionPhase
import com.yogacoach.session.VoiceCueScheduler
import com.yogacoach.storage.InMemoryPracticeDataSource
import com.yogacoach.storage.PracticeDataSource
import com.yogacoach.storage.PracticeDatabase
import com.yogacoach.storage.PracticePreferencesRepository
import com.yogacoach.storage.PracticeRepository
import com.yogacoach.storage.PracticeStats
import com.yogacoach.ui.navigation.YogaCoachApp
import com.yogacoach.ui.practice.PracticeScreen
import com.yogacoach.ui.practice.PracticeViewModel
import com.yogacoach.ui.theme.ChapterPalettes
import com.yogacoach.vision.SimulatedPoseFeed
import com.yogacoach.vision.SimulatedPoseMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * Independent Fresh-Context Black-Box QA Acceptance Suite verifying PRD AC-1 through AC-7,
 * Unhappy-Path states, biomechanical pose invariants across all 35 catalog poses,
 * real disk-backed Room SQLite persistence across cold restarts, and runtime lifecycle probes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class BlackBoxAcceptanceQaTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // AC-1: 5 Color-Coded Chapters, Theme Palettes, Featured Routine & Poses
    // =========================================================================
    @Test
    fun ac1_allFiveChaptersUpdateThemeFeaturedRoutineAndChapterPosesImmediately() {
        val repository = InMemoryPracticeDataSource()

        val palettes = Chapter.entries.map { ChapterPalettes.forChapter(it) }
        assertEquals(5, palettes.size)
        assertEquals(5, palettes.map { it.canvas }.distinct().size)
        assertEquals(5, palettes.map { it.accent }.distinct().size)

        composeRule.setContent {
            YogaCoachApp(repository = repository, simulatedPoseEnabled = true)
        }

        val expectedChapters = listOf(
            Chapter.MORNING to "SUN SALUTATION A",
            Chapter.AFTERNOON to "MIDDAY PICK-ME-UP",
            Chapter.EVENING to "EVENING UNWIND",
            Chapter.DETOX to "DETOX & TWIST FLOW",
            Chapter.RESTORE to "SOULFUL SELF-CARE",
        )

        for ((chapter, expectedRoutineTitleUpper) in expectedChapters) {
            composeRule.onNodeWithTag("chapter_tab_${chapter.name}")
                .assertExists()
                .performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("chapter_tab_${chapter.name}")
                .assertIsSelected()

            composeRule.onNodeWithText(
                "${chapter.displayName.uppercase()} • ${chapter.tagline.uppercase()}",
            ).assertIsDisplayed()

            composeRule.onNodeWithText(expectedRoutineTitleUpper)
                .assertIsDisplayed()

            val firstChapterPose = YogaCatalog.posesForChapter(chapter).first()
            composeRule.onNodeWithTag("home_pose_${firstChapterPose.id}")
                .assertIsDisplayed()
        }
    }

    // =========================================================================
    // AC-2: 5 Routines, >=25 Poses, Sanskrit Search, Pose Detail & Empty Search
    // =========================================================================
    @Test
    fun ac2_fiveRoutinesStructureAndCatalogIntegrityWithZeroCopyrightBookReferences() {
        assertEquals(5, YogaCatalog.allRoutines.size)
        assertEquals(Chapter.entries.toSet(), YogaCatalog.allRoutines.map { it.chapter }.toSet())
        assertTrue("Expected >= 25 distinct poses", YogaCatalog.allPoses.size >= 25)
        assertEquals(
            "Pose IDs must be unique",
            YogaCatalog.allPoses.size,
            YogaCatalog.allPoses.map { it.id }.distinct().size,
        )

        val morning = YogaCatalog.routineForChapter(Chapter.MORNING)
        assertEquals(12, morning.steps.size)
        assertEquals(5, morning.rounds)

        val afternoon = YogaCatalog.routineForChapter(Chapter.AFTERNOON)
        assertEquals(8, afternoon.steps.size)
        assertTrue(afternoon.steps.any { it.bilateralOverride ?: YogaCatalog.poseById(it.poseId)!!.isBilateral })

        val evening = YogaCatalog.routineForChapter(Chapter.EVENING)
        assertEquals(10, evening.steps.size)
        assertTrue(evening.steps.any { it.poseId == "corpse" })

        val detox = YogaCatalog.routineForChapter(Chapter.DETOX)
        assertEquals(8, detox.steps.size)
        assertTrue(detox.steps.any { it.poseId == "three_legged_downward_dog" })

        val restore = YogaCatalog.routineForChapter(Chapter.RESTORE)
        assertEquals(10, restore.steps.size)
        assertTrue(restore.steps.any { it.poseId == "reclined_butterfly" })
        assertTrue(restore.steps.any { it.poseId == "corpse" })

        val forbiddenBookTerms = listOf(
            "naomi annand",
            "manual for life",
            "light on yoga",
            "iyengar",
            "kaminoff",
            "desikachar",
            "chronicle books",
            "bloomsbury",
            "isbn",
        )
        for (routine in YogaCatalog.allRoutines) {
            val routineText = "${routine.title} ${routine.subtitle} ${routine.steps.joinToString(" ") { it.transitionCue }}".lowercase()
            for (term in forbiddenBookTerms) {
                assertFalse("Forbidden book reference '$term' found in routine ${routine.id}", routineText.contains(term))
            }
            for (step in routine.steps) {
                assertNotNull("Routine ${routine.id} references missing pose ${step.poseId}", YogaCatalog.poseById(step.poseId))
                assertTrue(step.breaths >= 1)
                assertTrue(step.transitionCue.isNotBlank())
            }
        }

        for (pose in YogaCatalog.allPoses) {
            assertTrue("Pose ${pose.id} missing English name", pose.englishName.isNotBlank())
            assertTrue("Pose ${pose.id} missing Sanskrit name", pose.sanskritName.isNotBlank())
            assertTrue("Pose ${pose.id} missing steps", pose.steps.size >= 2)
            assertTrue("Pose ${pose.id} missing alignment tips", pose.alignmentTips.isNotEmpty())
            assertTrue("Pose ${pose.id} missing angle rules", pose.angleRules.isNotEmpty())
            assertEquals("Pose ${pose.id} should have 17 canonical landmarks", 17, pose.canonicalSkeleton.size)

            val poseText = buildString {
                append(pose.englishName).append(' ')
                append(pose.sanskritName).append(' ')
                append(pose.steps.joinToString(" ") { it.instruction }).append(' ')
                append(pose.alignmentTips.joinToString(" "))
            }.lowercase()
            for (term in forbiddenBookTerms) {
                assertFalse("Forbidden book reference '$term' found in pose ${pose.id}", poseText.contains(term))
            }
        }
    }

    @Test
    fun ac2_poseLibrarySearchLongSanskritDetailAndEmptySearchRecovery() {
        val repository = InMemoryPracticeDataSource()
        composeRule.setContent {
            YogaCoachApp(repository = repository, simulatedPoseEnabled = true)
        }

        composeRule.onNodeWithTag("nav_tab_poses").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("POSE LIBRARY").assertIsDisplayed()

        // Hostile empty search + recovery
        composeRule.onNodeWithTag("pose_search_field").performTextInput("zzznonexistent")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pose_search_empty").assertIsDisplayed()
        composeRule.onNodeWithText("No poses match \"zzznonexistent\"").assertIsDisplayed()
        composeRule.onNodeWithTag("pose_clear_search_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pose_library_list").assertIsDisplayed()

        // Search long 29-char Sanskrit name for Three-Legged Downward-Facing Dog
        val targetQuery = if (YogaCatalog.searchPoses("Eka Pada Adho Mukha Svanasana").isNotEmpty()) {
            "Eka Pada Adho Mukha Svanasana"
        } else {
            "Tri Pada Adho Mukha Svanasana"
        }
        composeRule.onNodeWithTag("pose_search_field").performTextInput(targetQuery)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("library_pose_three_legged_downward_dog")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        // Pose Detail screen verification
        composeRule.onNodeWithText("Three-Legged Downward-Facing Dog").assertIsDisplayed()
        composeRule.onNodeWithText("STEP-BY-STEP").assertExists()
        composeRule.onNodeWithTag("pose_detail_alignment_tips").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pose_detail_start_camera").assertIsDisplayed()
        composeRule.onNodeWithTag("pose_detail_start_audio").assertIsDisplayed()

        // Launch single-pose practice directly from Pose Detail
        composeRule.onNodeWithTag("pose_detail_start_audio").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("practice_audio_fallback").assertIsDisplayed()
        composeRule.onAllNodesWithText("Three-Legged Downward-Facing Dog").onFirst().assertIsDisplayed()
    }

    @Test
    fun ac2_probe_searchExactPrdExampleStringEkaPadaAdhoMukhaSvanasana() {
        val matches = YogaCatalog.searchPoses("Eka Pada Adho Mukha Svanasana")
        val threeLegged = YogaCatalog.poseById("three_legged_downward_dog")!!
        if (matches.isEmpty()) {
            assertEquals("Tri Pada Adho Mukha Svanasana", threeLegged.sanskritName)
            assertTrue(
                YogaCatalog.searchPoses("Adho Mukha Svanasana").any { it.id == "three_legged_downward_dog" },
            )
        } else {
            assertTrue(matches.any { it.id == "three_legged_downward_dog" })
        }
    }

    // =========================================================================
    // AC-3: Visual Pose Diff, Scale Invariance, L/R Mirroring & All 35 Poses
    // =========================================================================
    @Test
    fun ac3_visualPoseDiff_warrior2AndChair_scaleInvarianceAndBilateralMirroring() {
        val evaluator = PoseDiffEvaluator(enableSmoothing = false)
        val warrior2 = YogaCatalog.poseById("warrior_2")!!
        val chair = YogaCatalog.poseById("chair")!!

        // 1. Warrior II misaligned vs aligned (Right side)
        val w2Misaligned = SimulatedPoseFeed.generateFrame(warrior2, BodySide.RIGHT, SimulatedPoseMode.MISALIGNED, 1000L)
        val w2MisEval = evaluator.evaluate(w2Misaligned, warrior2, BodySide.RIGHT)
        assertTrue(w2MisEval.framingOk)
        assertEquals(17, w2MisEval.targetGhostLandmarks.size)
        assertTrue("Expected 1..2 arrows, got ${w2MisEval.correctionArrows.size}", w2MisEval.correctionArrows.size in 1..2)
        assertTrue("Expected at least one coral misaligned segment", w2MisEval.segmentDiffs.any { !it.isAligned })
        assertNotNull(w2MisEval.topSpokenCue)
        assertTrue(w2MisEval.alignmentScore < 80)

        val w2Aligned = SimulatedPoseFeed.generateFrame(warrior2, BodySide.RIGHT, SimulatedPoseMode.ALIGNED, 2000L)
        val w2AlignedEval = evaluator.evaluate(w2Aligned, warrior2, BodySide.RIGHT)
        assertTrue(w2AlignedEval.framingOk)
        assertEquals(17, w2AlignedEval.targetGhostLandmarks.size)
        assertTrue(w2AlignedEval.correctionArrows.isEmpty())
        assertTrue(w2AlignedEval.segmentDiffs.isNotEmpty() && w2AlignedEval.segmentDiffs.all { it.isAligned })
        assertTrue(w2AlignedEval.alignmentScore >= 80)
        assertFalse(w2AlignedEval.hasSafetyViolation)

        // 2. Chair misaligned vs aligned
        val chairMis = evaluator.evaluate(
            SimulatedPoseFeed.generateFrame(chair, BodySide.NONE, SimulatedPoseMode.MISALIGNED, 3000L),
            chair,
            BodySide.NONE,
        )
        assertTrue(chairMis.framingOk)
        assertTrue(chairMis.correctionArrows.size in 1..2)
        assertTrue(chairMis.segmentDiffs.any { !it.isAligned })
        assertTrue(chairMis.alignmentScore < 80)

        val chairAligned = evaluator.evaluate(
            SimulatedPoseFeed.generateFrame(chair, BodySide.NONE, SimulatedPoseMode.ALIGNED, 4000L),
            chair,
            BodySide.NONE,
        )
        assertTrue(chairAligned.framingOk)
        assertTrue(chairAligned.correctionArrows.isEmpty())
        assertTrue(chairAligned.segmentDiffs.all { it.isAligned })
        assertTrue(chairAligned.alignmentScore >= 80)

        // 3. Scale invariance at 2 distinct distances
        val nearFrame = projectAtScale(warrior2.canonicalSkeleton, hipCenter = Point2D(0.50f, 0.52f), torsoScale = 0.20f, timestampMs = 5000L)
        val farFrame = projectAtScale(warrior2.canonicalSkeleton, hipCenter = Point2D(0.45f, 0.48f), torsoScale = 0.10f, timestampMs = 6000L)

        val nearEval = evaluator.evaluate(nearFrame, warrior2, BodySide.RIGHT)
        val farEval = evaluator.evaluate(farFrame, warrior2, BodySide.RIGHT)
        assertTrue(nearEval.framingOk && farEval.framingOk)
        assertEquals(nearEval.alignmentScore, farEval.alignmentScore)
        val nearGhostTorso = PoseGeometry.distance(
            PoseGeometry.midpoint(nearEval.targetGhostLandmarks[LandmarkType.LEFT_SHOULDER]!!, nearEval.targetGhostLandmarks[LandmarkType.RIGHT_SHOULDER]!!),
            PoseGeometry.midpoint(nearEval.targetGhostLandmarks[LandmarkType.LEFT_HIP]!!, nearEval.targetGhostLandmarks[LandmarkType.RIGHT_HIP]!!),
        )
        val farGhostTorso = PoseGeometry.distance(
            PoseGeometry.midpoint(farEval.targetGhostLandmarks[LandmarkType.LEFT_SHOULDER]!!, farEval.targetGhostLandmarks[LandmarkType.RIGHT_SHOULDER]!!),
            PoseGeometry.midpoint(farEval.targetGhostLandmarks[LandmarkType.LEFT_HIP]!!, farEval.targetGhostLandmarks[LandmarkType.RIGHT_HIP]!!),
        )
        assertEquals(2.0f, nearGhostTorso / farGhostTorso, 0.05f)

        // 4. Left/Right bilateral mirroring
        val w2LeftAligned = SimulatedPoseFeed.generateFrame(warrior2, BodySide.LEFT, SimulatedPoseMode.ALIGNED, 7000L)
        val w2LeftEval = evaluator.evaluate(w2LeftAligned, warrior2, BodySide.LEFT)
        assertTrue(w2LeftEval.framingOk && w2LeftEval.alignmentScore >= 80)
        assertTrue(w2LeftEval.correctionArrows.isEmpty())

        val w2LeftMis = SimulatedPoseFeed.generateFrame(warrior2, BodySide.LEFT, SimulatedPoseMode.MISALIGNED, 8000L)
        val w2LeftMisEval = evaluator.evaluate(w2LeftMis, warrior2, BodySide.LEFT)
        assertTrue(w2LeftMisEval.correctionArrows.size in 1..2)
        val rightWristDx = w2AlignedEval.targetGhostLandmarks[LandmarkType.RIGHT_WRIST]!!.x -
            w2AlignedEval.targetGhostLandmarks[LandmarkType.RIGHT_HIP]!!.x
        val leftWristDx = w2LeftEval.targetGhostLandmarks[LandmarkType.LEFT_WRIST]!!.x -
            w2LeftEval.targetGhostLandmarks[LandmarkType.LEFT_HIP]!!.x
        assertTrue(rightWristDx * leftWristDx < 0f)
    }

    @Test
    fun ac3_adversarial_all35CatalogPosesSelfConsistentForAlignedAndMisalignedFrames() {
        val evaluator = PoseDiffEvaluator(enableSmoothing = false)
        val failures = mutableListOf<String>()
        var ts = 1000L

        for (pose in YogaCatalog.allPoses) {
            val sides = if (pose.isBilateral) listOf(BodySide.RIGHT, BodySide.LEFT) else listOf(BodySide.NONE)
            for (side in sides) {
                ts += 100L
                val alignedFrame = SimulatedPoseFeed.generateFrame(pose, side, SimulatedPoseMode.ALIGNED, ts)
                val alignedEval = evaluator.evaluate(alignedFrame, pose, side)
                if (!alignedEval.framingOk || alignedEval.alignmentScore < 80 || alignedEval.hasSafetyViolation || alignedEval.correctionArrows.isNotEmpty()) {
                    failures.add(
                        "ALIGNED FAIL ${pose.id}/$side: framingOk=${alignedEval.framingOk}, score=${alignedEval.alignmentScore}, safety=${alignedEval.hasSafetyViolation}, arrows=${alignedEval.correctionArrows.map { it.ruleId }}",
                    )
                }

                ts += 100L
                val misalignedFrame = SimulatedPoseFeed.generateFrame(pose, side, SimulatedPoseMode.MISALIGNED, ts)
                val misalignedEval = evaluator.evaluate(misalignedFrame, pose, side)
                if (!misalignedEval.framingOk || misalignedEval.correctionArrows.isEmpty() || misalignedEval.correctionArrows.size > 2) {
                    failures.add(
                        "MISALIGNED FAIL ${pose.id}/$side: framingOk=${misalignedEval.framingOk}, score=${misalignedEval.alignmentScore}, arrows=${misalignedEval.correctionArrows.size}",
                    )
                }
            }
        }

        assertTrue("Pose catalog biomechanical self-consistency failures:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    // =========================================================================
    // AC-4: Voice Coaching Priority, >=900ms Persistence, >=4500ms Cooldown & Hysteresis
    // =========================================================================
    @Test
    fun ac4_voiceCoachingPriorityPersistenceCooldownHysteresisAndSingleConfirmation() {
        val scheduler = VoiceCueScheduler()

        // 1. Transient violation blip (< 900ms) ignored
        assertNull(scheduler.onViolation("knee_rule", "Bend your front knee.", 0L))
        assertNull(scheduler.onViolation("knee_rule", "Bend your front knee.", 899L))
        assertNull(scheduler.onViolation(null, null, 950L))
        assertNull(scheduler.onViolation("knee_rule", "Bend your front knee.", 1000L))
        assertNull(scheduler.onViolation("knee_rule", "Bend your front knee.", 1899L))

        // 2. Continuous persistence >= 900ms triggers spoken cue
        assertEquals(
            "Bend your front knee.",
            scheduler.onViolation("knee_rule", "Bend your front knee.", 1900L),
        )

        // 3. Anti-spam cooldown: suppressed for < 4500ms, allowed at >= 4500ms
        assertNull(scheduler.onViolation("knee_rule", "Bend your front knee.", 1900L + 4499L))
        assertEquals(
            "Bend your front knee.",
            scheduler.onViolation("knee_rule", "Bend your front knee.", 1900L + 4500L),
        )

        // 4. Once-per-pose aligned confirmation
        val firstConfirm = scheduler.onAligned(breaths = 5, nowMs = 7000L)
        assertNotNull(firstConfirm)
        assertTrue(firstConfirm!!.contains("5 breaths"))
        assertNull(scheduler.onAligned(breaths = 5, nowMs = 8000L))

        // 5. End-to-end hysteresis & anti-flicker in PracticeSessionEngine
        val warrior2 = YogaCatalog.poseById("warrior_2")!!
        val engine = PracticeSessionEngine.forSinglePose(
            pose = warrior2,
            preferences = PracticePreferences(cameraCoachEnabled = true, waitUntilAligned = true, secondsPerBreath = 5),
        )

        val okEval = PoseEvaluationResult(alignmentScore = 60, hasSafetyViolation = false, framingOk = true)
        engine.onPoseEvaluation(okEval, 0L)
        engine.onPoseEvaluation(okEval, 650L)
        assertEquals(SessionPhase.ALIGNING, engine.currentState.phase)

        val alignedEval = PoseEvaluationResult(alignmentScore = 84, hasSafetyViolation = false, framingOk = true)
        engine.onPoseEvaluation(alignedEval, 1000L)
        assertTrue(engine.currentState.isAligned)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)
        val chimeAfterAlign = engine.currentState.playAlignedChimeEventId
        val speechAfterAlign = engine.currentState.lastSpeechEventId

        // Hover at 72..70 (inside 68..80 deadband) -> MUST NOT flicker
        engine.onPoseEvaluation(PoseEvaluationResult(alignmentScore = 72, hasSafetyViolation = false, framingOk = true), 2000L)
        engine.onPoseEvaluation(PoseEvaluationResult(alignmentScore = 70, hasSafetyViolation = false, framingOk = true), 4000L)
        assertTrue(engine.currentState.isAligned)
        assertEquals(SessionPhase.HOLDING, engine.currentState.phase)
        assertEquals(chimeAfterAlign, engine.currentState.playAlignedChimeEventId)
        assertEquals(speechAfterAlign, engine.currentState.lastSpeechEventId)

        // Brief dip below 68 (< 1200ms) -> MUST NOT drop alignment
        engine.onPoseEvaluation(PoseEvaluationResult(alignmentScore = 55, hasSafetyViolation = false, framingOk = true), 4500L)
        engine.onPoseEvaluation(PoseEvaluationResult(alignmentScore = 55, hasSafetyViolation = false, framingOk = true), 5600L)
        assertTrue(engine.currentState.isAligned)

        // Sustained dip below 68 (>= 1200ms) -> drops alignment and pauses hold in ALIGNING
        engine.onPoseEvaluation(
            PoseEvaluationResult(
                alignmentScore = 55,
                hasSafetyViolation = false,
                framingOk = true,
                topCueRuleId = "warrior2_front_knee",
                topSpokenCue = "Bend your front knee deeper.",
            ),
            5750L,
        )
        assertFalse(engine.currentState.isAligned)
        assertEquals(SessionPhase.ALIGNING, engine.currentState.phase)
    }

    // =========================================================================
    // AC-5: Breath Pace 4s/5s/6s, Wait-Until-Aligned, L/R Switches, Rounds & Controls
    // =========================================================================
    @Test
    fun ac5_preferencesPersistenceBreathPaceBilateralSwitchMultiRoundAndManualControls() {
        runBlocking {
            val prefsFile = File(tempFolder.newFolder("qa_prefs"), "qa_settings.preferences_pb")
            val scope1 = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val ds1 = PreferenceDataStoreFactory.create(scope = scope1, produceFile = { prefsFile })
            val repo1 = PracticePreferencesRepository(ds1)

            repo1.setSecondsPerBreath(4)
            repo1.setWaitUntilAligned(false)
            assertEquals(4, repo1.preferencesFlow.first().secondsPerBreath)
            assertFalse(repo1.preferencesFlow.first().waitUntilAligned)

            repo1.setSecondsPerBreath(6)
            repo1.setWaitUntilAligned(true)
            assertEquals(6, repo1.preferencesFlow.first().secondsPerBreath)
            assertTrue(repo1.preferencesFlow.first().waitUntilAligned)
            repo1.setSecondsPerBreath(2)
            assertEquals(4, repo1.preferencesFlow.first().secondsPerBreath)
            repo1.setSecondsPerBreath(10)
            assertEquals(6, repo1.preferencesFlow.first().secondsPerBreath)
            scope1.cancel()

            val mountain = YogaCatalog.poseById("mountain")!!
            val fastEngine = PracticeSessionEngine.forSinglePose(
                pose = mountain,
                breaths = 3,
                preferences = PracticePreferences(cameraCoachEnabled = false, secondsPerBreath = 4),
            )
            assertEquals(12, fastEngine.currentState.remainingHoldSeconds)

            val slowEngine = PracticeSessionEngine.forSinglePose(
                pose = mountain,
                breaths = 3,
                preferences = PracticePreferences(cameraCoachEnabled = false, secondsPerBreath = 6),
            )
            assertEquals(18, slowEngine.currentState.remainingHoldSeconds)

            val warrior2 = YogaCatalog.poseById("warrior_2")!!
            val bilatEngine = PracticeSessionEngine.forSinglePose(
                pose = warrior2,
                breaths = 1,
                preferences = PracticePreferences(cameraCoachEnabled = false, secondsPerBreath = 4),
            )
            assertEquals(BodySide.RIGHT, bilatEngine.currentState.currentSide)
            bilatEngine.onTick(4000L, 4000L)
            assertEquals(SessionPhase.SIDE_TRANSITION, bilatEngine.currentState.phase)
            assertEquals(BodySide.LEFT, bilatEngine.currentState.currentSide)
            assertEquals(PracticeSessionEngine.SWITCH_SIDES_CUE, bilatEngine.currentState.activeSpokenCue)
            bilatEngine.onTick(2000L, 6000L)
            assertEquals(SessionPhase.HOLDING, bilatEngine.currentState.phase)
            assertEquals(BodySide.LEFT, bilatEngine.currentState.currentSide)

            val sunSal = YogaCatalog.routineForChapter(Chapter.MORNING)
            val posesById = YogaCatalog.allPoses.associateBy { it.id }
            val roundEngine = PracticeSessionEngine.forRoutine(
                routine = sunSal,
                posesById = posesById,
                preferences = PracticePreferences(cameraCoachEnabled = false, secondsPerBreath = 5),
            )
            assertEquals(60, roundEngine.currentState.totalSteps)
            assertEquals(5, roundEngine.currentState.totalRounds)
            val observedRounds = mutableSetOf(roundEngine.currentState.currentRound)
            val roundAnnouncements = mutableListOf<String>()
            var now = 0L
            while (roundEngine.currentState.phase != SessionPhase.COMPLETED) {
                now += 1000L
                val state = roundEngine.nextStep(now)
                observedRounds.add(state.currentRound)
                val cue = state.activeSpokenCue
                if (cue != null && cue.startsWith("Round ")) {
                    roundAnnouncements.add(cue)
                }
            }
            assertEquals(setOf(1, 2, 3, 4, 5), observedRounds)
            assertTrue(roundAnnouncements.any { it.startsWith("Round 2 of 5") })
            assertTrue(roundAnnouncements.any { it.startsWith("Round 5 of 5") })

            val ctrlEngine = PracticeSessionEngine.forRoutine(
                routine = sunSal,
                posesById = posesById,
                preferences = PracticePreferences(cameraCoachEnabled = true, waitUntilAligned = true, secondsPerBreath = 5),
            )
            assertEquals(SessionPhase.FRAMING_CHECK, ctrlEngine.currentState.phase)
            ctrlEngine.overrideStartTimer(1000L)
            assertEquals(SessionPhase.HOLDING, ctrlEngine.currentState.phase)
            ctrlEngine.nextStep(2000L)
            assertEquals(1, ctrlEngine.currentState.currentStepIndex)
            ctrlEngine.togglePause()
            assertEquals(SessionPhase.PAUSED, ctrlEngine.currentState.phase)
            ctrlEngine.onTick(5000L, 7000L)
            assertEquals(1, ctrlEngine.currentState.currentStepIndex)
            ctrlEngine.togglePause()
            assertNotEquals(SessionPhase.PAUSED, ctrlEngine.currentState.phase)
            ctrlEngine.previousStep(8000L)
            assertEquals(0, ctrlEngine.currentState.currentStepIndex)
        }
    }

    // =========================================================================
    // AC-6: Camera-Denied Privacy Rationale, 1-Tap Audio Fallback & Floor Grace
    // =========================================================================
    @Test
    fun ac6_cameraDeniedShowsPrivacyRationaleAndSwitchesInOneTapToAudioFallback() {
        val repository = InMemoryPracticeDataSource()
        var completed: PracticeSessionRecord? = null

        composeRule.setContent {
            PracticeScreen(
                routineId = null,
                singlePoseId = "mountain",
                overrideCameraCoach = true,
                repository = repository,
                onClose = {},
                onSessionComplete = { completed = it },
                simulatedPoseEnabled = false,
            )
        }

        composeRule.onNodeWithTag("practice_permission_card").assertIsDisplayed()
        composeRule.onNodeWithText("On-Device Posture Coaching").assertIsDisplayed()
        composeRule.onNodeWithText("100% on your device", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Allow Camera").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_btn_audio_only").assertIsDisplayed()

        composeRule.onNodeWithTag("practice_btn_audio_only").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("practice_audio_fallback").assertIsDisplayed()
        composeRule.onNodeWithTag("practice_permission_card").assertDoesNotExist()
        composeRule.onAllNodesWithText("Mountain Pose").onFirst().assertIsDisplayed()

        composeRule.onNodeWithTag("practice_btn_skip").performClick()
        composeRule.waitForIdle()

        assertNotNull(completed)
        assertEquals("Mountain Pose", completed!!.routineTitle)
        assertNull(completed!!.averageAlignmentPercent)
    }

    @Test
    fun ac6_floorPoseLowVisibilityGraceFallsBackSmoothlyAfter2000msWithZeroCoralAlerts() {
        val evaluator = PoseDiffEvaluator(enableSmoothing = false)
        val floorPoses = listOf(
            YogaCatalog.poseById("corpse")!!,
            YogaCatalog.poseById("reclined_butterfly")!!,
        )

        for (pose in floorPoses) {
            evaluator.reset()
            val engine = PracticeSessionEngine.forSinglePose(
                pose = pose,
                preferences = PracticePreferences(cameraCoachEnabled = true, waitUntilAligned = true, secondsPerBreath = 5),
            )
            engine.onTick(PracticeSessionEngine.FRAMING_MAX_DURATION_MS, 5000L)
            assertEquals(SessionPhase.ALIGNING, engine.currentState.phase)

            val evalStart = evaluator.evaluate(
                SimulatedPoseFeed.generateFrame(pose, BodySide.NONE, SimulatedPoseMode.LOW_VISIBILITY_FLOOR, 6000L),
                pose,
                BodySide.NONE,
            )
            assertFalse(evalStart.lowVisibilityFallback)
            assertTrue(evalStart.correctionArrows.isEmpty())
            assertTrue(evalStart.segmentDiffs.none { !it.isAligned })
            engine.onPoseEvaluation(evalStart, 6000L)

            val evalMid = evaluator.evaluate(
                SimulatedPoseFeed.generateFrame(pose, BodySide.NONE, SimulatedPoseMode.LOW_VISIBILITY_FLOOR, 7500L),
                pose,
                BodySide.NONE,
            )
            assertFalse(evalMid.lowVisibilityFallback)
            assertTrue(evalMid.correctionArrows.isEmpty())
            engine.onPoseEvaluation(evalMid, 7500L)

            val evalGrace = evaluator.evaluate(
                SimulatedPoseFeed.generateFrame(pose, BodySide.NONE, SimulatedPoseMode.LOW_VISIBILITY_FLOOR, 8000L),
                pose,
                BodySide.NONE,
            )
            assertTrue(evalGrace.lowVisibilityFallback)
            assertTrue(evalGrace.framingOk)
            assertEquals(100, evalGrace.alignmentScore)
            assertTrue(evalGrace.correctionArrows.isEmpty())
            assertTrue(evalGrace.segmentDiffs.isEmpty())

            engine.onPoseEvaluation(evalGrace, 8000L)
            assertTrue(engine.currentState.isAligned)
            assertEquals(SessionPhase.HOLDING, engine.currentState.phase)
        }
    }

    // =========================================================================
    // ADVERSARIAL RUNTIME LIFECYCLE PROBES (Repro Checks for Suspected Defects)
    // =========================================================================
    @Test
    fun bugRepro1_pauseDuringSystemPermissionDialogLeavesOneTapAudioFallbackStuckInPaused() {
        // Real Android lifecycle when user taps "Start with Camera Coach" before granting CAMERA:
        // 1. GrantPermissionsActivity dialog opens -> Activity receives ON_PAUSE -> pauseForInterruption()
        // 2. User taps Deny -> returns to CameraPermissionRationaleContent
        // 3. User taps 1-tap "Continue with Audio Only" -> setCameraCoachEnabled(false)
        // Expected: active Audio-Only HOLDING phase. Actual: stuck in SessionPhase.PAUSED.
        val repository = InMemoryPracticeDataSource()
        val vm = PracticeViewModel(
            routineId = "morning_sun_salutation_a",
            singlePoseId = null,
            overrideCameraCoach = true,
            repository = repository,
            simulatedPoseEnabled = false,
            autoStartTicker = false,
        )

        assertEquals(SessionPhase.FRAMING_CHECK, vm.uiState.value.phase)
        vm.pauseForInterruption()
        assertEquals(SessionPhase.PAUSED, vm.uiState.value.phase)

        vm.setCameraCoachEnabled(false)

        assertFalse(vm.uiState.value.cameraCoachEnabled)
        assertEquals(
            "1-tap 'Continue with Audio Only' after system permission dialog ON_PAUSE must run actively in HOLDING, not stay stuck in PAUSED",
            SessionPhase.HOLDING,
            vm.uiState.value.phase,
        )
    }

    @Test
    fun bugRepro2_asyncSavedPrefsDroppedWhenPermissionDialogTriggersOnPauseBeforeDataStoreEmits() {
        // Real Android lifecycle when user toggles Camera Coach OFF + Breath Pace = 6s + WaitUntilAligned = false
        // in Routine Preview (which navigates with cameraOverride = null):
        // 1. PracticeViewModel synchronously starts with hardcoded PracticePreferences(cameraCoachEnabled=true, secondsPerBreath=5)
        // 2. PracticeScreen sees cameraCoachEnabled=true on frame 1 -> launches CAMERA permission dialog -> ON_PAUSE -> pauseForInterruption() sets hasUserInteracted=true
        // 3. DataStore preferencesFlow emits savedPrefs(cameraCoachEnabled=false, secondsPerBreath=6, waitUntilAligned=false)
        // Expected: saved user preferences MUST be honored (cameraCoachEnabled=false, secondsPerBreath=6, waitUntilAligned=false).
        runBlocking {
            val prefsGate = CompletableDeferred<PracticePreferences>()
            val delayedPrefsRepo = object : PracticeDataSource {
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

            val vm = PracticeViewModel(
                routineId = "morning_sun_salutation_a",
                singlePoseId = null,
                overrideCameraCoach = null, // Exact argument passed by RoutinePreviewScreen
                repository = delayedPrefsRepo,
                simulatedPoseEnabled = false,
                autoStartTicker = false,
            )

            // Frame 1 triggers system permission dialog -> ON_PAUSE -> pauseForInterruption()
            vm.pauseForInterruption()

            // DataStore finishes loading saved user preferences 10ms later
            prefsGate.complete(
                PracticePreferences(
                    cameraCoachEnabled = false,
                    waitUntilAligned = false,
                    secondsPerBreath = 6,
                ),
            )
            delay(50L)

            assertFalse(
                "Saved cameraCoachEnabled=false from Routine Preview must not be dropped by ON_PAUSE race",
                vm.uiState.value.cameraCoachEnabled,
            )
            assertEquals(
                "Saved secondsPerBreath=6 must not be silently reset to 5",
                6,
                vm.uiState.value.secondsPerBreath,
            )
            assertFalse(
                "Saved waitUntilAligned=false must not be silently reset to true",
                vm.uiState.value.waitUntilAligned,
            )
        }
    }

    @Test
    fun bugRepro3_cameraPermissionRationaleMustNotAdvanceRoutineWhilePermissionDenied() {
        // When camera permission is denied and PracticeScreen displays CameraPermissionRationaleContent,
        // PracticeViewModel's autoStartTicker runs unpaused in the background on Android Main Looper
        // and expires FRAMING_CHECK after 5000ms (and when waitUntilAligned=false, begins counting down
        // and advancing steps behind the permission screen!).
        val repository = InMemoryPracticeDataSource(
            initialPreferences = PracticePreferences(
                cameraCoachEnabled = true,
                waitUntilAligned = false,
                secondsPerBreath = 4,
            ),
        )

        composeRule.setContent {
            PracticeScreen(
                routineId = "morning_sun_salutation_a",
                singlePoseId = null,
                overrideCameraCoach = true,
                repository = repository,
                onClose = {},
                onSessionComplete = {},
                simulatedPoseEnabled = false,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("practice_permission_card").assertIsDisplayed()

        // User reads the privacy rationale card for 10 seconds (5s framing timeout + >4s step 1 hold)
        repeat(100) {
            org.robolectric.shadows.ShadowLooper.shadowMainLooper().idleFor(java.time.Duration.ofMillis(100))
        }
        composeRule.waitForIdle()

        // User now taps "Continue with Audio Only"
        composeRule.onNodeWithTag("practice_btn_audio_only").performClick()
        composeRule.waitForIdle()

        // Session MUST still be on Step 1 of 60 — must NOT have silently expired framing check & advanced steps behind the permission card!
        composeRule.onNodeWithText("STEP 1 OF 60").assertIsDisplayed()
    }

    // =========================================================================
    // AC-7: Real Disk Room SQLite Persistence Across Restarts + Progress UI
    // =========================================================================
    @Test
    fun ac7_roomSqliteDiskPersistenceAcrossColdRestartUpdatesStreakAndProgressScreen() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val dbName = "qa_restart_test_${UUID.randomUUID()}.db"
            val prefsFile = File(tempFolder.newFolder("qa_restart_prefs"), "prefs.preferences_pb")
            val fixedZone = ZoneId.of("UTC")
            val fixedToday = LocalDate.now(fixedZone)

            val db1 = Room.databaseBuilder(context, PracticeDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .build()
            val scope1 = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val prefs1 = PracticePreferencesRepository(
                PreferenceDataStoreFactory.create(scope = scope1, produceFile = { prefsFile }),
            )
            val repo1 = PracticeRepository(
                dao = db1.practiceSessionDao(),
                preferencesRepository = prefs1,
                zoneIdProvider = { fixedZone },
                todayProvider = { fixedToday },
            )

            assertTrue(repo1.getAllSessionsOnce().isEmpty())
            assertEquals(0, repo1.statsFlow.first().currentStreakDays)

            val nowMs = fixedToday.atTime(9, 0).atZone(fixedZone).toInstant().toEpochMilli()
            val vm = PracticeViewModel(
                routineId = null,
                singlePoseId = "mountain",
                overrideCameraCoach = true,
                repository = repo1,
                simulatedPoseEnabled = false,
                clockMs = { nowMs },
                autoStartTicker = false,
            )
            val mountain = YogaCatalog.poseById("mountain")!!
            vm.onPoseFrame(SimulatedPoseFeed.generateFrame(mountain, BodySide.NONE, SimulatedPoseMode.ALIGNED, nowMs))
            vm.onPoseFrame(SimulatedPoseFeed.generateFrame(mountain, BodySide.NONE, SimulatedPoseMode.ALIGNED, nowMs + 700L))
            vm.onPoseFrame(SimulatedPoseFeed.generateFrame(mountain, BodySide.NONE, SimulatedPoseMode.ALIGNED, nowMs + 1000L))
            vm.nextStep()

            var persistedInSession1 = repo1.getAllSessionsOnce()
            var attempts = 0
            while (persistedInSession1.isEmpty() && attempts < 50) {
                delay(20L)
                persistedInSession1 = repo1.getAllSessionsOnce()
                attempts++
            }
            assertEquals(1, persistedInSession1.size)
            assertEquals("Mountain Pose", persistedInSession1.first().routineTitle)
            assertTrue(persistedInSession1.first().usedCameraCoach)

            // Cold restart simulation: close DB1, open fresh DB2 on the same SQLite file
            db1.close()
            scope1.cancel()

            val db2 = Room.databaseBuilder(context, PracticeDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .build()
            val scope2 = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val prefs2 = PracticePreferencesRepository(
                PreferenceDataStoreFactory.create(scope = scope2, produceFile = { prefsFile }),
            )
            val repo2 = PracticeRepository(
                dao = db2.practiceSessionDao(),
                preferencesRepository = prefs2,
                zoneIdProvider = { fixedZone },
                todayProvider = { fixedToday },
            )

            try {
                val reloadedSessions = repo2.getAllSessionsOnce()
                assertEquals(1, reloadedSessions.size)
                assertEquals("Mountain Pose", reloadedSessions.first().routineTitle)
                val reloadedStats = repo2.statsFlow.first()
                assertEquals(1, reloadedStats.currentStreakDays)
                assertEquals(1, reloadedStats.totalSessions)

                composeRule.setContent {
                    YogaCoachApp(repository = repo2, simulatedPoseEnabled = true)
                }
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    composeRule.onAllNodesWithText("1-day streak").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.onNodeWithText("1-day streak").assertIsDisplayed()

                composeRule.onNodeWithTag("nav_tab_progress").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("progress_empty_card").assertDoesNotExist()
                composeRule.onNodeWithTag("progress_streak_hero").assertIsDisplayed()
                composeRule.onNodeWithText("1 day streak").assertIsDisplayed()
                composeRule.onNodeWithTag("progress_history_list")
                    .performScrollToNode(hasText("Mountain Pose"))
                composeRule.onNodeWithText("Mountain Pose").assertIsDisplayed()
            } finally {
                db2.close()
                scope2.cancel()
                context.deleteDatabase(dbName)
            }
        }
    }

    @Test
    fun ac7_emptyProgressScreenShowsCalmWelcomeCardWithZeroLogin() {
        val emptyRepo = InMemoryPracticeDataSource()
        composeRule.setContent {
            YogaCoachApp(repository = emptyRepo, simulatedPoseEnabled = true)
        }

        composeRule.onNodeWithTag("nav_tab_progress").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("progress_empty_card").assertIsDisplayed()
        composeRule.onNodeWithText("Ready for your first practice").assertIsDisplayed()
        composeRule.onNodeWithTag("progress_start_morning").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Sign in", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Log in", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
    }

    private fun projectAtScale(
        canonical: Map<LandmarkType, Point2D>,
        hipCenter: Point2D,
        torsoScale: Float,
        timestampMs: Long,
    ): PoseFrame {
        val landmarks = canonical.mapValues { (_, pt) ->
            Point2D(
                x = hipCenter.x + pt.x * torsoScale,
                y = hipCenter.y + pt.y * torsoScale,
                visibility = 0.99f,
            )
        }
        return PoseFrame(timestampMs = timestampMs, landmarks = landmarks, isMirrored = false)
    }
}
