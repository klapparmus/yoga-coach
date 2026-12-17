package com.yogacoach.poseengine

import com.yogacoach.model.BodySide
import com.yogacoach.model.Chapter
import com.yogacoach.model.JointAngleRule
import com.yogacoach.model.LandmarkType
import com.yogacoach.model.Point2D
import com.yogacoach.model.PoseFrame
import com.yogacoach.model.PoseStepInstruction
import com.yogacoach.model.YogaPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PoseDiffEvaluatorTest {

    // -------------------------------------------------------------------------
    // Geometry math tests
    // -------------------------------------------------------------------------

    @Test
    fun angleDegrees_computesStandardAndDegenerateAnglesSafely() {
        val origin = Point2D(0f, 0f)
        val up = Point2D(0f, -1f)
        val right = Point2D(1f, 0f)
        val down = Point2D(0f, 1f)
        val diagUpRight = Point2D(1f, -1f)

        assertEquals(90f, PoseGeometry.angleDegrees(up, origin, right), 0.01f)
        assertEquals(180f, PoseGeometry.angleDegrees(up, origin, down), 0.01f)
        assertEquals(0f, PoseGeometry.angleDegrees(up, origin, up), 0.01f)
        assertEquals(45f, PoseGeometry.angleDegrees(up, origin, diagUpRight), 0.01f)

        // Degenerate zero-length vectors must never return NaN.
        val degenerate1 = PoseGeometry.angleDegrees(origin, origin, right)
        val degenerate2 = PoseGeometry.angleDegrees(up, origin, origin)
        val degenerate3 = PoseGeometry.angleDegrees(origin, origin, origin)
        assertFalse(degenerate1.isNaN())
        assertFalse(degenerate2.isNaN())
        assertFalse(degenerate3.isNaN())
        assertEquals(0f, degenerate1, 0.001f)
        assertEquals(0f, degenerate2, 0.001f)
        assertEquals(0f, degenerate3, 0.001f)
    }

    @Test
    fun verticalTiltDegrees_measuresAngleFromUpwardScreenVertical() {
        val hip = Point2D(0.5f, 0.7f)

        // Straight up (-Y in screen space) = 0 degrees.
        assertEquals(0f, PoseGeometry.verticalTiltDegrees(hip, Point2D(0.5f, 0.3f)), 0.01f)
        // Horizontal right and left = 90 degrees.
        assertEquals(90f, PoseGeometry.verticalTiltDegrees(hip, Point2D(0.9f, 0.7f)), 0.01f)
        assertEquals(90f, PoseGeometry.verticalTiltDegrees(hip, Point2D(0.1f, 0.7f)), 0.01f)
        // 45-degree lean right or left = 45 degrees.
        assertEquals(45f, PoseGeometry.verticalTiltDegrees(hip, Point2D(0.7f, 0.5f)), 0.01f)
        assertEquals(45f, PoseGeometry.verticalTiltDegrees(hip, Point2D(0.3f, 0.5f)), 0.01f)
        // Straight down (+Y in screen space) = 180 degrees.
        assertEquals(180f, PoseGeometry.verticalTiltDegrees(hip, Point2D(0.5f, 0.9f)), 0.01f)
        // Degenerate zero-length vector = 0 degrees safely.
        assertEquals(0f, PoseGeometry.verticalTiltDegrees(hip, hip), 0.001f)
    }

    @Test
    fun mirrorX_andMirrorCanonicalSkeleton_swapSidesAndReflectAcrossZero() {
        val mirroredScreen = PoseGeometry.mirrorX(Point2D(0.2f, 0.4f, 0.9f), axisX = 0.5f)
        assertEquals(0.8f, mirroredScreen.x, 0.0001f)
        assertEquals(0.4f, mirroredScreen.y, 0.0001f)
        assertEquals(0.9f, mirroredScreen.visibility, 0.0001f)

        val canonical = warriorTwoPose().canonicalSkeleton
        val mirroredCanonical = PoseGeometry.mirrorCanonicalSkeleton(canonical)

        // Right knee (+0.72, 0.0) becomes Left knee (-0.72, 0.0).
        val origRightKnee = canonical.getValue(LandmarkType.RIGHT_KNEE)
        val mirroredLeftKnee = mirroredCanonical.getValue(LandmarkType.LEFT_KNEE)
        assertEquals(-origRightKnee.x, mirroredLeftKnee.x, 0.0001f)
        assertEquals(origRightKnee.y, mirroredLeftKnee.y, 0.0001f)

        // Left ankle (-0.98, 0.96) becomes Right ankle (+0.98, 0.96).
        val origLeftAnkle = canonical.getValue(LandmarkType.LEFT_ANKLE)
        val mirroredRightAnkle = mirroredCanonical.getValue(LandmarkType.RIGHT_ANKLE)
        assertEquals(-origLeftAnkle.x, mirroredRightAnkle.x, 0.0001f)
        assertEquals(origLeftAnkle.y, mirroredRightAnkle.y, 0.0001f)

        // Midline NOSE stays NOSE with reflected X.
        val origNose = canonical.getValue(LandmarkType.NOSE)
        val mirroredNose = mirroredCanonical.getValue(LandmarkType.NOSE)
        assertEquals(-origNose.x, mirroredNose.x, 0.0001f)
        assertEquals(origNose.y, mirroredNose.y, 0.0001f)

        // Standard connections cover torso, arms, legs, and neck-nose.
        assertTrue(PoseGeometry.standardSkeletonConnections.size >= 12)
    }

    // -------------------------------------------------------------------------
    // One-Euro filter smoothing tests
    // -------------------------------------------------------------------------

    @Test
    fun oneEuroFilter_attenuatesHighFrequencyJitterAndConvergesOnStepChange() {
        val filter = OneEuroFilter(minCutoff = 1.2f, beta = 0.08f, dCutoff = 1.0f)

        // Feed alternating high-frequency jitter around 0.50f at 30 FPS (33ms step).
        val center = 0.50f
        val jitterAmplitude = 0.04f
        var maxFilteredErrorAfterWarmup = 0f
        for (i in 0 until 60) {
            val raw = center + if (i % 2 == 0) jitterAmplitude else -jitterAmplitude
            val smoothed = filter.filter(raw, timestampMs = i * 33L)
            if (i >= 15) {
                maxFilteredErrorAfterWarmup = maxOf(maxFilteredErrorAfterWarmup, abs(smoothed - center))
            }
        }
        assertTrue(
            "Expected jitter amplitude $jitterAmplitude to be attenuated below 0.015f, was $maxFilteredErrorAfterWarmup",
            maxFilteredErrorAfterWarmup < 0.015f
        )

        // Step change to 0.80f should converge smoothly within 1 second (30 frames).
        var latest = 0f
        for (i in 60 until 90) {
            latest = filter.filter(0.80f, timestampMs = i * 33L)
        }
        assertEquals(0.80f, latest, 0.02f)

        // Duplicate timestamp does not produce NaN.
        val dup = filter.filter(0.85f, timestampMs = 89 * 33L)
        assertFalse(dup.isNaN())
    }

    @Test
    fun poseLandmarkSmoother_resetsHistoryCleanly() {
        val smoother = PoseLandmarkSmoother()
        val f1 = PoseFrame(
            timestampMs = 0L,
            landmarks = mapOf(LandmarkType.RIGHT_WRIST to Point2D(0.2f, 0.3f, 0.95f)),
        )
        val f2 = PoseFrame(
            timestampMs = 33L,
            landmarks = mapOf(LandmarkType.RIGHT_WRIST to Point2D(0.8f, 0.7f, 0.95f)),
        )

        val s1 = smoother.smooth(f1)
        assertEquals(0.2f, s1.landmarks.getValue(LandmarkType.RIGHT_WRIST).x, 0.0001f)

        val s2 = smoother.smooth(f2)
        // Smoothed value lags behind raw jump from 0.2 -> 0.8.
        assertTrue(s2.landmarks.getValue(LandmarkType.RIGHT_WRIST).x < 0.7f)

        smoother.reset()
        val sAfterReset = smoother.smooth(f2.copy(timestampMs = 66L))
        // First sample after reset snaps directly to raw value.
        assertEquals(0.8f, sAfterReset.landmarks.getValue(LandmarkType.RIGHT_WRIST).x, 0.0001f)
        assertEquals(0.7f, sAfterReset.landmarks.getValue(LandmarkType.RIGHT_WRIST).y, 0.0001f)
    }

    // -------------------------------------------------------------------------
    // Scale invariance & bilateral Left-side mirroring tests
    // -------------------------------------------------------------------------

    @Test
    fun evaluator_isScaleAndPositionInvariantWithAccurateTargetGhostProjection() {
        val pose = warriorTwoPose()

        // User A closer to camera (larger torso) vs User B farther from camera (smaller torso).
        val hipA = Point2D(0.50f, 0.56f)
        val torsoA = 0.24f
        val frameA = frameFromCanonical(pose.canonicalSkeleton, hipA, torsoA, timestampMs = 100L)

        val hipB = Point2D(0.45f, 0.52f)
        val torsoB = 0.14f
        val frameB = frameFromCanonical(pose.canonicalSkeleton, hipB, torsoB, timestampMs = 100L)

        val resultA = PoseDiffEvaluator().evaluate(frameA, pose, BodySide.RIGHT)
        val resultB = PoseDiffEvaluator().evaluate(frameB, pose, BodySide.RIGHT)

        assertTrue(resultA.framingOk)
        assertTrue(resultB.framingOk)
        assertEquals(100, resultA.alignmentScore)
        assertEquals(resultA.alignmentScore, resultB.alignmentScore)
        assertTrue(resultA.correctionArrows.isEmpty())
        assertTrue(resultB.correctionArrows.isEmpty())

        // Verify ghost landmarks scale proportionally with each user's live torso length and hip midpoint.
        for ((landmark, canonicalPt) in pose.canonicalSkeleton) {
            val ghostA = resultA.targetGhostLandmarks.getValue(landmark)
            val ghostB = resultB.targetGhostLandmarks.getValue(landmark)
            assertEquals(hipA.x + canonicalPt.x * torsoA, ghostA.x, 0.001f)
            assertEquals(hipA.y + canonicalPt.y * torsoA, ghostA.y, 0.001f)
            assertEquals(hipB.x + canonicalPt.x * torsoB, ghostB.x, 0.001f)
            assertEquals(hipB.y + canonicalPt.y * torsoB, ghostB.y, 0.001f)
        }
    }

    @Test
    fun evaluator_handlesBilateralLeftSideAndFrontCameraMirroring() {
        val pose = warriorTwoPose()
        val leftCanonical = PoseGeometry.mirrorCanonicalSkeleton(pose.canonicalSkeleton)
        val hip = Point2D(0.50f, 0.56f)
        val torso = 0.22f

        val leftFrame = frameFromCanonical(leftCanonical, hip, torso, timestampMs = 100L)
        val leftResult = PoseDiffEvaluator().evaluate(leftFrame, pose, BodySide.LEFT)

        assertTrue(leftResult.framingOk)
        assertTrue("Expected Left Warrior II score > 85, was ${leftResult.alignmentScore}", leftResult.alignmentScore > 85)
        assertFalse(leftResult.hasSafetyViolation)
        assertTrue(leftResult.correctionArrows.isEmpty())

        // Verify Left-side target ghost has LEFT_KNEE to the left of hip midpoint.
        val ghostLeftKnee = leftResult.targetGhostLandmarks.getValue(LandmarkType.LEFT_KNEE)
        assertTrue(ghostLeftKnee.x < hip.x)

        // Front-camera mirrored frame mirrors userScreenLandmarks around 0.5f while keeping score invariant.
        val unmirroredInputLandmarks = leftFrame.landmarks.mapValues { (_, pt) ->
            PoseGeometry.mirrorX(pt, axisX = 0.5f)
        }
        val mirroredFrame = PoseFrame(
            timestampMs = 100L,
            landmarks = unmirroredInputLandmarks,
            isMirrored = true,
        )
        val mirroredResult = PoseDiffEvaluator().evaluate(mirroredFrame, pose, BodySide.LEFT)
        assertEquals(leftResult.alignmentScore, mirroredResult.alignmentScore)
        assertEquals(
            leftFrame.landmarks.getValue(LandmarkType.LEFT_KNEE).x,
            mirroredResult.userScreenLandmarks.getValue(LandmarkType.LEFT_KNEE).x,
            0.001f
        )
    }

    // -------------------------------------------------------------------------
    // Warrior 2 aligned vs misaligned (priority ordering, <=2 arrows, segments)
    // -------------------------------------------------------------------------

    @Test
    fun warriorTwo_alignedHasHighScoreZeroArrowsAndAllEmeraldSegments() {
        val pose = warriorTwoPose()
        val frame = frameFromCanonical(pose.canonicalSkeleton, Point2D(0.50f, 0.56f), 0.22f, timestampMs = 0L)

        val result = PoseDiffEvaluator().evaluate(frame, pose, BodySide.RIGHT)

        assertTrue(result.framingOk)
        assertNull(result.framingHint)
        assertTrue("Expected score > 85, was ${result.alignmentScore}", result.alignmentScore > 85)
        assertFalse(result.hasSafetyViolation)
        assertTrue(result.correctionArrows.isEmpty())
        assertNull(result.topSpokenCue)
        assertNull(result.topCueRuleId)
        assertTrue(result.segmentDiffs.isNotEmpty())
        assertTrue(result.segmentDiffs.all { it.isAligned })
    }

    @Test
    fun warriorTwo_misalignedKneeAndDroopingArmsProducesAtMostTwoSafetyPrioritizedArrowsAndCoralSegments() {
        val pose = warriorTwoPose()
        val misalignedCanonical = pose.canonicalSkeleton.toMutableMap()

        // Violate 3 rules simultaneously:
        // 1. Priority 1 (safety-critical) front knee straight (~160 deg, well above max 115 deg)
        misalignedCanonical[LandmarkType.RIGHT_KNEE] = Point2D(0.50f, 0.45f)
        // 2. Priority 3 front arm drooping (~38 deg, below min 75 deg)
        misalignedCanonical[LandmarkType.RIGHT_ELBOW] = Point2D(0.48f, -0.60f)
        misalignedCanonical[LandmarkType.RIGHT_WRIST] = Point2D(0.68f, -0.22f)
        // 3. Priority 3 back arm drooping (~38 deg, below min 75 deg)
        misalignedCanonical[LandmarkType.LEFT_ELBOW] = Point2D(-0.48f, -0.60f)
        misalignedCanonical[LandmarkType.LEFT_WRIST] = Point2D(-0.68f, -0.22f)

        val frame = frameFromCanonical(misalignedCanonical, Point2D(0.50f, 0.56f), 0.22f, timestampMs = 0L)
        val result = PoseDiffEvaluator().evaluate(frame, pose, BodySide.RIGHT)

        assertTrue(result.framingOk)
        assertTrue(result.hasSafetyViolation)
        assertTrue("Expected misaligned score < 80, was ${result.alignmentScore}", result.alignmentScore < 80)

        // At most 2 correction arrows even though 3 rules failed.
        assertEquals(2, result.correctionArrows.size)

        // Safety-critical priority 1 knee rule MUST be ranked #1 ahead of priority 3 arm rules.
        val firstArrow = result.correctionArrows[0]
        val secondArrow = result.correctionArrows[1]
        assertEquals("w2_front_knee", firstArrow.ruleId)
        assertEquals(1, firstArrow.priority)
        assertEquals(LandmarkType.RIGHT_KNEE, firstArrow.joint)
        assertEquals(3, secondArrow.priority)

        // Top cue matches rank #1 violation.
        assertEquals("w2_front_knee", result.topCueRuleId)
        assertEquals("Bend your front knee deeper over your ankle", result.topSpokenCue)

        // Arrow endpoints match user joint -> projected target ghost joint.
        val userKnee = result.userScreenLandmarks.getValue(LandmarkType.RIGHT_KNEE)
        val ghostKnee = result.targetGhostLandmarks.getValue(LandmarkType.RIGHT_KNEE)
        assertEquals(userKnee.x, firstArrow.fromScreen.x, 0.001f)
        assertEquals(userKnee.y, firstArrow.fromScreen.y, 0.001f)
        assertEquals(ghostKnee.x, firstArrow.toScreen.x, 0.001f)
        assertEquals(ghostKnee.y, firstArrow.toScreen.y, 0.001f)

        // Violated segments are flagged coral (isAligned = false) and compliant segments stay emerald.
        val kneeSegment = result.segmentDiffs.firstOrNull {
            it.start == LandmarkType.RIGHT_HIP && it.end == LandmarkType.RIGHT_KNEE
        }
        val torsoSegment = result.segmentDiffs.firstOrNull {
            it.start == LandmarkType.RIGHT_HIP && it.end == LandmarkType.RIGHT_SHOULDER
        }
        assertNotNull(kneeSegment)
        assertFalse(kneeSegment!!.isAligned)
        assertNotNull(torsoSegment)
        assertTrue(torsoSegment!!.isAligned)
    }

    // -------------------------------------------------------------------------
    // Framing check & Floor-pose low-visibility grace tests
    // -------------------------------------------------------------------------

    @Test
    fun standingPose_croppedOutOfFrameReturnsFramingHintAndNoFalseCorrections() {
        val pose = warriorTwoPose()
        val landmarks = frameFromCanonical(pose.canonicalSkeleton, Point2D(0.50f, 0.56f), 0.22f, timestampMs = 0L)
            .landmarks
            .toMutableMap()

        // Crop ankle outside comfortable bottom margin (y > 0.98f).
        landmarks[LandmarkType.RIGHT_ANKLE] = Point2D(0.66f, 0.995f, 0.95f)

        val result = PoseDiffEvaluator().evaluate(
            PoseFrame(timestampMs = 0L, landmarks = landmarks),
            pose,
            BodySide.RIGHT,
        )

        assertFalse(result.framingOk)
        assertEquals(PoseDiffEvaluator.FRAMING_HINT_STEP_BACK, result.framingHint)
        assertTrue(result.correctionArrows.isEmpty())
        assertFalse(result.hasSafetyViolation)
    }

    @Test
    fun standingPose_tinyTorsoGuardsSafelyWithoutCrash() {
        val pose = warriorTwoPose()
        val frame = frameFromCanonical(pose.canonicalSkeleton, Point2D(0.50f, 0.50f), torsoLength = 0.02f, timestampMs = 0L)

        val result = PoseDiffEvaluator().evaluate(frame, pose, BodySide.RIGHT)

        assertFalse(result.framingOk)
        assertEquals(PoseDiffEvaluator.FRAMING_HINT_STEP_BACK, result.framingHint)
        assertEquals(0, result.alignmentScore)
        assertTrue(result.targetGhostLandmarks.isEmpty())
    }

    @Test
    fun floorPose_lowVisibilityTriggersGracefulFallbackAfter2000msWithZeroFalseCoralAlerts() {
        val floorPose = childsPoseFloor()
        val evaluator = PoseDiffEvaluator()

        fun lowVisFrame(tsMs: Long, visibility: Float): PoseFrame {
            val pts = floorPose.canonicalSkeleton.mapValues { (_, pt) ->
                Point2D(
                    x = 0.50f + pt.x * 0.20f,
                    y = 0.60f + pt.y * 0.20f,
                    visibility = visibility,
                )
            }
            return PoseFrame(timestampMs = tsMs, landmarks = pts)
        }

        // Before 2000ms elapsed, fallback has not activated yet.
        val t0 = evaluator.evaluate(lowVisFrame(0L, 0.25f), floorPose)
        assertFalse(t0.lowVisibilityFallback)

        val t1500 = evaluator.evaluate(lowVisFrame(1500L, 0.25f), floorPose)
        assertFalse(t1500.lowVisibilityFallback)

        // At >= 2000ms continuous low visibility, automatic graceful fallback engages.
        val t2000 = evaluator.evaluate(lowVisFrame(2000L, 0.25f), floorPose)
        assertTrue(t2000.lowVisibilityFallback)
        assertTrue(t2000.framingOk)
        assertNull(t2000.framingHint)
        assertEquals(100, t2000.alignmentScore)
        assertFalse(t2000.hasSafetyViolation)
        assertTrue(t2000.correctionArrows.isEmpty())
        assertTrue(t2000.segmentDiffs.none { !it.isAligned })

        // Visibility recovering to >= 0.5f clears fallback and resets the 2000ms timer.
        val recovered = evaluator.evaluate(lowVisFrame(2500L, 0.85f), floorPose)
        assertFalse(recovered.lowVisibilityFallback)
        assertTrue(recovered.framingOk)

        // Dropping again requires another full 2000ms continuous period.
        val dropAgain = evaluator.evaluate(lowVisFrame(3000L, 0.20f), floorPose)
        assertFalse(dropAgain.lowVisibilityFallback)
        val drop1500 = evaluator.evaluate(lowVisFrame(4500L, 0.20f), floorPose)
        assertFalse(drop1500.lowVisibilityFallback)
        val drop2000 = evaluator.evaluate(lowVisFrame(5000L, 0.20f), floorPose)
        assertTrue(drop2000.lowVisibilityFallback)
    }

    // -------------------------------------------------------------------------
    // Test fixtures
    // -------------------------------------------------------------------------

    private fun frameFromCanonical(
        canonical: Map<LandmarkType, Point2D>,
        hipMidpoint: Point2D,
        torsoLength: Float,
        timestampMs: Long,
        visibility: Float = 0.95f,
    ): PoseFrame {
        val screenPoints = canonical.mapValues { (_, pt) ->
            Point2D(
                x = hipMidpoint.x + pt.x * torsoLength,
                y = hipMidpoint.y + pt.y * torsoLength,
                visibility = visibility,
            )
        }
        return PoseFrame(timestampMs = timestampMs, landmarks = screenPoints, isMirrored = false)
    }

    private fun warriorTwoPose(): YogaPose {
        val canonical = mapOf(
            LandmarkType.NOSE to Point2D(0.0f, -1.32f),
            LandmarkType.LEFT_SHOULDER to Point2D(-0.22f, -1.0f),
            LandmarkType.RIGHT_SHOULDER to Point2D(0.22f, -1.0f),
            LandmarkType.LEFT_ELBOW to Point2D(-0.72f, -1.0f),
            LandmarkType.RIGHT_ELBOW to Point2D(0.72f, -1.0f),
            LandmarkType.LEFT_WRIST to Point2D(-1.18f, -1.0f),
            LandmarkType.RIGHT_WRIST to Point2D(1.18f, -1.0f),
            LandmarkType.LEFT_HIP to Point2D(-0.18f, 0.0f),
            LandmarkType.RIGHT_HIP to Point2D(0.18f, 0.0f),
            LandmarkType.LEFT_KNEE to Point2D(-0.58f, 0.48f),
            LandmarkType.RIGHT_KNEE to Point2D(0.72f, 0.0f),
            LandmarkType.LEFT_ANKLE to Point2D(-0.98f, 0.96f),
            LandmarkType.RIGHT_ANKLE to Point2D(0.72f, 0.95f),
        )

        val rules = listOf(
            JointAngleRule(
                id = "w2_front_knee",
                jointA = LandmarkType.RIGHT_HIP,
                vertex = LandmarkType.RIGHT_KNEE,
                jointB = LandmarkType.RIGHT_ANKLE,
                minDegrees = 80f,
                maxDegrees = 115f,
                priority = 1,
                tooSmallCue = "Ease back slightly so your knee stays above your ankle",
                tooLargeCue = "Bend your front knee deeper over your ankle",
                tooSmallLabel = "Ease knee back",
                tooLargeLabel = "Bend front knee",
                arrowJoint = LandmarkType.RIGHT_KNEE,
                segmentStart = LandmarkType.RIGHT_HIP,
                segmentEnd = LandmarkType.RIGHT_KNEE,
                isSafetyCritical = true,
            ),
            JointAngleRule(
                id = "w2_torso_upright",
                jointA = LandmarkType.RIGHT_SHOULDER,
                vertex = LandmarkType.RIGHT_HIP,
                jointB = LandmarkType.RIGHT_SHOULDER,
                minDegrees = 0f,
                maxDegrees = 15f,
                priority = 1,
                tooSmallCue = "Keep your spine tall",
                tooLargeCue = "Stack your shoulders over your hips",
                tooSmallLabel = "Tall spine",
                tooLargeLabel = "Lift torso upright",
                arrowJoint = LandmarkType.RIGHT_SHOULDER,
                segmentStart = LandmarkType.RIGHT_HIP,
                segmentEnd = LandmarkType.RIGHT_SHOULDER,
                isSafetyCritical = false,
                verticalReference = true,
            ),
            JointAngleRule(
                id = "w2_back_leg",
                jointA = LandmarkType.LEFT_HIP,
                vertex = LandmarkType.LEFT_KNEE,
                jointB = LandmarkType.LEFT_ANKLE,
                minDegrees = 160f,
                maxDegrees = 180f,
                priority = 2,
                tooSmallCue = "Press straight through your back leg",
                tooLargeCue = "Keep a gentle micro-softness in your back knee",
                tooSmallLabel = "Straighten back leg",
                tooLargeLabel = "Soften back knee",
                arrowJoint = LandmarkType.LEFT_KNEE,
                segmentStart = LandmarkType.LEFT_HIP,
                segmentEnd = LandmarkType.LEFT_ANKLE,
            ),
            JointAngleRule(
                id = "w2_front_arm",
                jointA = LandmarkType.RIGHT_HIP,
                vertex = LandmarkType.RIGHT_SHOULDER,
                jointB = LandmarkType.RIGHT_WRIST,
                minDegrees = 75f,
                maxDegrees = 110f,
                priority = 3,
                tooSmallCue = "Lift your front arm to shoulder height",
                tooLargeCue = "Relax your front arm to shoulder height",
                tooSmallLabel = "Lift front arm",
                tooLargeLabel = "Lower front arm",
                arrowJoint = LandmarkType.RIGHT_WRIST,
                segmentStart = LandmarkType.RIGHT_SHOULDER,
                segmentEnd = LandmarkType.RIGHT_WRIST,
            ),
            JointAngleRule(
                id = "w2_back_arm",
                jointA = LandmarkType.LEFT_HIP,
                vertex = LandmarkType.LEFT_SHOULDER,
                jointB = LandmarkType.LEFT_WRIST,
                minDegrees = 75f,
                maxDegrees = 110f,
                priority = 3,
                tooSmallCue = "Lift your back arm to shoulder height",
                tooLargeCue = "Relax your back arm to shoulder height",
                tooSmallLabel = "Lift back arm",
                tooLargeLabel = "Lower back arm",
                arrowJoint = LandmarkType.LEFT_WRIST,
                segmentStart = LandmarkType.LEFT_SHOULDER,
                segmentEnd = LandmarkType.LEFT_WRIST,
            ),
        )

        return YogaPose(
            id = "warrior_2",
            englishName = "Warrior II",
            sanskritName = "Virabhadrasana II",
            chapter = Chapter.MORNING,
            defaultBreaths = 5,
            holdDurationLabel = "5 breaths per side",
            isBilateral = true,
            floorLowVisibility = false,
            steps = listOf(PoseStepInstruction(1, "Step wide and bend your front knee.", "warrior_2")),
            alignmentTips = listOf("Stack front knee directly over ankle."),
            canonicalSkeleton = canonical,
            angleRules = rules,
        )
    }

    private fun childsPoseFloor(): YogaPose {
        val canonical = mapOf(
            LandmarkType.NOSE to Point2D(0.90f, 0.35f),
            LandmarkType.LEFT_SHOULDER to Point2D(0.65f, 0.15f),
            LandmarkType.RIGHT_SHOULDER to Point2D(0.65f, 0.25f),
            LandmarkType.LEFT_HIP to Point2D(-0.35f, 0.0f),
            LandmarkType.RIGHT_HIP to Point2D(-0.35f, 0.05f),
            LandmarkType.LEFT_KNEE to Point2D(0.15f, 0.45f),
            LandmarkType.RIGHT_KNEE to Point2D(0.15f, 0.50f),
            LandmarkType.LEFT_ANKLE to Point2D(-0.55f, 0.50f),
            LandmarkType.RIGHT_ANKLE to Point2D(-0.55f, 0.55f),
        )
        return YogaPose(
            id = "childs_pose",
            englishName = "Child's Pose",
            sanskritName = "Balasana",
            chapter = Chapter.RESTORE,
            defaultBreaths = 8,
            holdDurationLabel = "8 breaths",
            isBilateral = false,
            floorLowVisibility = true,
            steps = listOf(PoseStepInstruction(1, "Sink hips back toward heels and rest forehead on mat.", "childs_pose")),
            alignmentTips = listOf("Soften shoulders away from ears."),
            canonicalSkeleton = canonical,
            angleRules = emptyList(),
        )
    }
}
