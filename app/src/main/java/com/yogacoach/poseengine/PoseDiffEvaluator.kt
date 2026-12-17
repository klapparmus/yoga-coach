package com.yogacoach.poseengine

import com.yogacoach.model.BodySide
import com.yogacoach.model.CorrectionArrow
import com.yogacoach.model.JointAngleRule
import com.yogacoach.model.LandmarkType
import com.yogacoach.model.Point2D
import com.yogacoach.model.PoseEvaluationResult
import com.yogacoach.model.PoseFrame
import com.yogacoach.model.SegmentDiff
import com.yogacoach.model.YogaPose
import kotlin.math.roundToInt

/**
 * Pure-Kotlin pose alignment evaluator comparing live pose landmarks against a [YogaPose]
 * canonical skeleton and biomechanical [JointAngleRule] rubric.
 */
class PoseDiffEvaluator(
    private val smoother: PoseLandmarkSmoother = PoseLandmarkSmoother(),
    private val enableSmoothing: Boolean = true,
) {
    companion object {
        const val MIN_TORSO_LENGTH = 0.04f
        const val STANDING_VISIBILITY_THRESHOLD = 0.5f
        const val FLOOR_VISIBILITY_THRESHOLD = 0.35f
        const val FLOOR_LOW_VISIBILITY_CUTOFF = 0.5f
        const val FLOOR_LOW_VISIBILITY_GRACE_MS = 2000L
        const val MAX_CORRECTION_ARROWS = 2
        const val DEGREES_FOR_ZERO_RULE_SCORE = 40f
        const val FRAMING_HINT_STEP_BACK = "Step back slightly so your full mat is visible"

        private const val FRAME_MIN_X = 0.03f
        private const val FRAME_MAX_X = 0.97f
        private const val FRAME_MIN_Y = 0.02f
        private const val FRAME_MAX_Y = 0.98f

        private val CORE_TORSO_LANDMARKS = listOf(
            LandmarkType.LEFT_SHOULDER,
            LandmarkType.RIGHT_SHOULDER,
            LandmarkType.LEFT_HIP,
            LandmarkType.RIGHT_HIP,
        )

        private val STANDING_LOWER_LANDMARKS = listOf(
            LandmarkType.LEFT_KNEE,
            LandmarkType.RIGHT_KNEE,
            LandmarkType.LEFT_ANKLE,
            LandmarkType.RIGHT_ANKLE,
        )
    }

    private var lastPoseId: String? = null
    private var lastSide: BodySide? = null
    private var lastMirrored: Boolean? = null
    private var lowVisibilityStartMs: Long? = null

    fun reset() {
        smoother.reset()
        lastPoseId = null
        lastSide = null
        lastMirrored = null
        lowVisibilityStartMs = null
    }

    fun evaluate(
        frame: PoseFrame,
        pose: YogaPose,
        side: BodySide = BodySide.NONE,
    ): PoseEvaluationResult {
        if (pose.id != lastPoseId || side != lastSide || frame.isMirrored != lastMirrored) {
            smoother.reset()
            lowVisibilityStartMs = null
            lastPoseId = pose.id
            lastSide = side
            lastMirrored = frame.isMirrored
        }

        val orientedLandmarks = if (frame.isMirrored) {
            frame.landmarks.mapValues { (_, point) -> PoseGeometry.mirrorX(point, axisX = 0.5f) }
        } else {
            frame.landmarks
        }
        val orientedFrame = frame.copy(landmarks = orientedLandmarks)
        val processedFrame = if (enableSmoothing) smoother.smooth(orientedFrame) else orientedFrame
        val landmarks = processedFrame.landmarks

        val shouldMirrorForSide = pose.isBilateral && side == BodySide.LEFT

        val leftShoulder = landmarks[LandmarkType.LEFT_SHOULDER]
        val rightShoulder = landmarks[LandmarkType.RIGHT_SHOULDER]
        val leftHip = landmarks[LandmarkType.LEFT_HIP]
        val rightHip = landmarks[LandmarkType.RIGHT_HIP]

        val midShoulder = if (leftShoulder != null && rightShoulder != null) {
            PoseGeometry.midpoint(leftShoulder, rightShoulder)
        } else {
            null
        }
        val midHip = if (leftHip != null && rightHip != null) {
            PoseGeometry.midpoint(leftHip, rightHip)
        } else {
            null
        }
        val torsoLength = if (midShoulder != null && midHip != null) {
            PoseGeometry.distance(midShoulder, midHip)
        } else {
            0f
        }

        val targetGhostLandmarks = if (midHip != null && torsoLength >= MIN_TORSO_LENGTH) {
            projectTargetGhost(
                canonicalSkeleton = pose.canonicalSkeleton,
                shouldMirrorForSide = shouldMirrorForSide,
                hipMidpoint = midHip,
                torsoLength = torsoLength,
            )
        } else {
            emptyMap()
        }

        // Floor-pose low-visibility automatic graceful fallback after continuous >= 2000ms.
        if (pose.floorLowVisibility) {
            val coreLowVisibility = isCoreBelowFloorThreshold(landmarks)
            if (coreLowVisibility) {
                val startMs = lowVisibilityStartMs
                if (startMs == null || frame.timestampMs < startMs) {
                    lowVisibilityStartMs = frame.timestampMs
                } else if (frame.timestampMs - startMs >= FLOOR_LOW_VISIBILITY_GRACE_MS) {
                    return PoseEvaluationResult(
                        alignmentScore = 100,
                        hasSafetyViolation = false,
                        framingOk = true,
                        framingHint = null,
                        lowVisibilityFallback = true,
                        userScreenLandmarks = landmarks,
                        targetGhostLandmarks = targetGhostLandmarks,
                        segmentDiffs = emptyList(),
                        correctionArrows = emptyList(),
                        topSpokenCue = null,
                        topCueRuleId = null,
                    )
                }
            } else {
                lowVisibilityStartMs = null
            }
        } else {
            lowVisibilityStartMs = null
        }

        // Guard against missing or tiny torso before scoring.
        if (midHip == null || midShoulder == null || torsoLength < MIN_TORSO_LENGTH) {
            return PoseEvaluationResult(
                alignmentScore = 0,
                hasSafetyViolation = false,
                framingOk = false,
                framingHint = FRAMING_HINT_STEP_BACK,
                lowVisibilityFallback = false,
                userScreenLandmarks = landmarks,
                targetGhostLandmarks = emptyMap(),
                segmentDiffs = emptyList(),
                correctionArrows = emptyList(),
                topSpokenCue = null,
                topCueRuleId = null,
            )
        }

        val minVisibility = if (pose.floorLowVisibility) {
            FLOOR_VISIBILITY_THRESHOLD
        } else {
            STANDING_VISIBILITY_THRESHOLD
        }

        val framingOk = checkFraming(landmarks, pose, minVisibility)
        if (!framingOk) {
            return PoseEvaluationResult(
                alignmentScore = 0,
                hasSafetyViolation = false,
                framingOk = false,
                framingHint = FRAMING_HINT_STEP_BACK,
                lowVisibilityFallback = false,
                userScreenLandmarks = landmarks,
                targetGhostLandmarks = targetGhostLandmarks,
                segmentDiffs = emptyList(),
                correctionArrows = emptyList(),
                topSpokenCue = null,
                topCueRuleId = null,
            )
        }

        // Evaluate biomechanical joint-angle rules.
        var weightedScoreSum = 0.0
        var totalWeight = 0.0
        var hasSafetyViolation = false

        val segmentStates = LinkedHashMap<Pair<LandmarkType, LandmarkType>, SegmentEntry>()
        val violations = mutableListOf<RuleViolation>()

        for (rawRule in pose.angleRules) {
            val rule = if (shouldMirrorForSide) PoseGeometry.mirrorRule(rawRule) else rawRule
            val measured = measureRuleAngle(rule, landmarks, minVisibility) ?: continue

            val isTooSmall = measured < rule.minDegrees
            val isTooLarge = measured > rule.maxDegrees
            val severity = when {
                isTooSmall -> rule.minDegrees - measured
                isTooLarge -> measured - rule.maxDegrees
                else -> 0f
            }
            val isCompliant = severity <= 0f

            val weight = ruleWeight(rule)
            val ruleScore = if (isCompliant) {
                100.0
            } else {
                (100.0 - (severity / DEGREES_FOR_ZERO_RULE_SCORE) * 100.0).coerceIn(0.0, 100.0)
            }
            weightedScoreSum += ruleScore * weight
            totalWeight += weight

            if (!isCompliant && rule.isSafetyCritical) {
                hasSafetyViolation = true
            }

            val normalizedKey = normalizeSegmentKey(rule.segmentStart, rule.segmentEnd)
            val existing = segmentStates[normalizedKey]
            if (existing == null) {
                segmentStates[normalizedKey] = SegmentEntry(
                    start = rule.segmentStart,
                    end = rule.segmentEnd,
                    isAligned = isCompliant,
                )
            } else if (!isCompliant) {
                segmentStates[normalizedKey] = existing.copy(isAligned = false)
            }

            if (!isCompliant) {
                violations.add(
                    RuleViolation(
                        rule = rule,
                        severity = severity,
                        isTooSmall = isTooSmall,
                    )
                )
            }
        }

        val alignmentScore = if (totalWeight > 0.0) {
            (weightedScoreSum / totalWeight).roundToInt().coerceIn(0, 100)
        } else {
            100
        }

        val segmentDiffs = segmentStates.values.map { entry ->
            SegmentDiff(
                start = entry.start,
                end = entry.end,
                isAligned = entry.isAligned,
            )
        }

        val sortedViolations = violations.sortedWith(
            compareBy<RuleViolation>({ it.rule.priority }, { -it.severity })
        )

        val correctionArrows = sortedViolations
            .take(MAX_CORRECTION_ARROWS)
            .mapNotNull { violation ->
                val rule = violation.rule
                val fromScreen = landmarks[rule.arrowJoint] ?: landmarks[rule.vertex] ?: return@mapNotNull null
                val toScreen = targetGhostLandmarks[rule.arrowJoint]
                    ?: targetGhostLandmarks[rule.vertex]
                    ?: fromScreen
                val shortLabel = if (violation.isTooSmall) rule.tooSmallLabel else rule.tooLargeLabel
                val spokenCue = if (violation.isTooSmall) rule.tooSmallCue else rule.tooLargeCue
                CorrectionArrow(
                    ruleId = rule.id,
                    joint = rule.arrowJoint,
                    fromScreen = fromScreen,
                    toScreen = toScreen,
                    shortLabel = shortLabel,
                    spokenCue = spokenCue,
                    priority = rule.priority,
                    severity = violation.severity,
                )
            }

        val topViolation = sortedViolations.firstOrNull()
        val topSpokenCue = topViolation?.let {
            if (it.isTooSmall) it.rule.tooSmallCue else it.rule.tooLargeCue
        }
        val topCueRuleId = topViolation?.rule?.id

        return PoseEvaluationResult(
            alignmentScore = alignmentScore,
            hasSafetyViolation = hasSafetyViolation,
            framingOk = true,
            framingHint = null,
            lowVisibilityFallback = false,
            userScreenLandmarks = landmarks,
            targetGhostLandmarks = targetGhostLandmarks,
            segmentDiffs = segmentDiffs,
            correctionArrows = correctionArrows,
            topSpokenCue = topSpokenCue,
            topCueRuleId = topCueRuleId,
        )
    }

    private fun projectTargetGhost(
        canonicalSkeleton: Map<LandmarkType, Point2D>,
        shouldMirrorForSide: Boolean,
        hipMidpoint: Point2D,
        torsoLength: Float,
    ): Map<LandmarkType, Point2D> {
        val canonical = if (shouldMirrorForSide) {
            PoseGeometry.mirrorCanonicalSkeleton(canonicalSkeleton)
        } else {
            canonicalSkeleton
        }

        val projected = LinkedHashMap<LandmarkType, Point2D>(canonical.size)
        for ((landmark, point) in canonical) {
            projected[landmark] = Point2D(
                x = (hipMidpoint.x + point.x * torsoLength).coerceIn(0f, 1f),
                y = (hipMidpoint.y + point.y * torsoLength).coerceIn(0f, 1f),
                visibility = point.visibility,
            )
        }
        return projected
    }

    private fun isCoreBelowFloorThreshold(landmarks: Map<LandmarkType, Point2D>): Boolean {
        val shouldersVisible = (landmarks[LandmarkType.LEFT_SHOULDER]?.visibility ?: 0f) >= FLOOR_LOW_VISIBILITY_CUTOFF ||
            (landmarks[LandmarkType.RIGHT_SHOULDER]?.visibility ?: 0f) >= FLOOR_LOW_VISIBILITY_CUTOFF
        val hipsVisible = (landmarks[LandmarkType.LEFT_HIP]?.visibility ?: 0f) >= FLOOR_LOW_VISIBILITY_CUTOFF ||
            (landmarks[LandmarkType.RIGHT_HIP]?.visibility ?: 0f) >= FLOOR_LOW_VISIBILITY_CUTOFF
        val avgCoreVisibility = CORE_TORSO_LANDMARKS
            .map { landmarks[it]?.visibility ?: 0f }
            .average()
        return !shouldersVisible || !hipsVisible || avgCoreVisibility < FLOOR_LOW_VISIBILITY_CUTOFF
    }

    private fun checkFraming(
        landmarks: Map<LandmarkType, Point2D>,
        pose: YogaPose,
        minVisibility: Float,
    ): Boolean {
        for (joint in CORE_TORSO_LANDMARKS) {
            val pt = landmarks[joint] ?: return false
            if (pt.visibility < minVisibility || !pt.isComfortablyInFrame()) {
                return false
            }
        }

        if (!pose.floorLowVisibility) {
            val nose = landmarks[LandmarkType.NOSE]
            if (nose != null && (nose.visibility < minVisibility || !nose.isComfortablyInFrame())) {
                return false
            }
            for (joint in STANDING_LOWER_LANDMARKS) {
                val pt = landmarks[joint] ?: return false
                if (pt.visibility < minVisibility || !pt.isComfortablyInFrame()) {
                    return false
                }
            }
        }

        return true
    }

    private fun Point2D.isComfortablyInFrame(): Boolean {
        return x in FRAME_MIN_X..FRAME_MAX_X && y in FRAME_MIN_Y..FRAME_MAX_Y
    }

    private fun measureRuleAngle(
        rule: JointAngleRule,
        landmarks: Map<LandmarkType, Point2D>,
        minVisibility: Float,
    ): Float? {
        val pointA = landmarks[rule.jointA] ?: return null
        val vertex = landmarks[rule.vertex] ?: return null
        if (pointA.visibility < minVisibility || vertex.visibility < minVisibility) {
            return null
        }

        return if (rule.verticalReference) {
            PoseGeometry.verticalTiltDegrees(vertex = vertex, top = pointA)
        } else {
            val pointB = landmarks[rule.jointB] ?: return null
            if (pointB.visibility < minVisibility) {
                return null
            }
            PoseGeometry.angleDegrees(a = pointA, vertex = vertex, b = pointB)
        }
    }

    private fun ruleWeight(rule: JointAngleRule): Double = when {
        rule.isSafetyCritical || rule.priority <= 1 -> 3.0
        rule.priority == 2 -> 2.0
        else -> 1.0
    }

    private fun normalizeSegmentKey(
        start: LandmarkType,
        end: LandmarkType,
    ): Pair<LandmarkType, LandmarkType> {
        return if (start.ordinal <= end.ordinal) start to end else end to start
    }

    private data class SegmentEntry(
        val start: LandmarkType,
        val end: LandmarkType,
        val isAligned: Boolean,
    )

    private data class RuleViolation(
        val rule: JointAngleRule,
        val severity: Float,
        val isTooSmall: Boolean,
    )
}
