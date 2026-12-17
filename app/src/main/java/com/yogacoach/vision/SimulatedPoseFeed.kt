package com.yogacoach.vision

import com.yogacoach.model.BodySide
import com.yogacoach.model.JointAngleRule
import com.yogacoach.model.LandmarkType
import com.yogacoach.model.Point2D
import com.yogacoach.model.PoseFrame
import com.yogacoach.model.YogaPose
import com.yogacoach.poseengine.PoseGeometry
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class SimulatedPoseMode {
    MISALIGNED,
    ALIGNED,
    CROPPED_FRAMING,
    LOW_VISIBILITY_FLOOR,
}

/**
 * Deterministic screen-space [PoseFrame] generator for QA, previews, and automated tests.
 * Projects any [YogaPose]'s canonical skeleton into normalized screen coordinates and
 * synthesizes clean aligned, misaligned, cropped-framing, or low-visibility floor frames
 * that drive [com.yogacoach.poseengine.PoseDiffEvaluator] without physical camera hardware.
 */
object SimulatedPoseFeed {

    private const val HIGH_VISIBILITY = 0.98f
    private const val LOW_FLOOR_VISIBILITY = 0.22f
    private const val CROPPED_VISIBILITY = 0.15f

    private val TORSO_AND_UPPER_LANDMARKS = setOf(
        LandmarkType.NOSE,
        LandmarkType.LEFT_SHOULDER,
        LandmarkType.RIGHT_SHOULDER,
        LandmarkType.LEFT_ELBOW,
        LandmarkType.RIGHT_ELBOW,
        LandmarkType.LEFT_WRIST,
        LandmarkType.RIGHT_WRIST,
    )

    private val CORE_TORSO_KEYS = setOf(
        LandmarkType.LEFT_SHOULDER,
        LandmarkType.RIGHT_SHOULDER,
        LandmarkType.LEFT_HIP,
        LandmarkType.RIGHT_HIP,
    )

    fun generateFrame(
        pose: YogaPose,
        side: BodySide = BodySide.NONE,
        mode: SimulatedPoseMode,
        timestampMs: Long,
    ): PoseFrame {
        val shouldMirror = pose.isBilateral && side == BodySide.LEFT
        val canonical = if (shouldMirror) {
            PoseGeometry.mirrorCanonicalSkeleton(pose.canonicalSkeleton)
        } else {
            pose.canonicalSkeleton
        }

        val alignedScreen = projectCanonicalToScreen(canonical, visibility = HIGH_VISIBILITY)

        val finalLandmarks: Map<LandmarkType, Point2D> = when (mode) {
            SimulatedPoseMode.ALIGNED -> alignedScreen

            SimulatedPoseMode.MISALIGNED -> applyDeterministicMisalignment(
                screenLandmarks = alignedScreen,
                pose = pose,
                shouldMirror = shouldMirror,
            )

            SimulatedPoseMode.CROPPED_FRAMING -> alignedScreen.mapValues { (type, pt) ->
                when (type) {
                    LandmarkType.LEFT_ANKLE,
                    LandmarkType.RIGHT_ANKLE,
                    LandmarkType.LEFT_HEEL,
                    LandmarkType.RIGHT_HEEL,
                    LandmarkType.LEFT_FOOT_INDEX,
                    LandmarkType.RIGHT_FOOT_INDEX -> pt.copy(
                        y = 1.08f,
                        visibility = CROPPED_VISIBILITY,
                    )
                    LandmarkType.LEFT_KNEE,
                    LandmarkType.RIGHT_KNEE -> pt.copy(
                        y = max(pt.y + 0.30f, 1.02f),
                        visibility = CROPPED_VISIBILITY,
                    )
                    else -> pt.copy(y = (pt.y + 0.18f).coerceAtMost(0.95f))
                }
            }

            SimulatedPoseMode.LOW_VISIBILITY_FLOOR -> alignedScreen.mapValues { (_, pt) ->
                pt.copy(visibility = LOW_FLOOR_VISIBILITY)
            }
        }

        return PoseFrame(
            timestampMs = timestampMs,
            landmarks = finalLandmarks,
            isMirrored = false,
        )
    }

    private fun projectCanonicalToScreen(
        canonical: Map<LandmarkType, Point2D>,
        visibility: Float,
    ): Map<LandmarkType, Point2D> {
        if (canonical.isEmpty()) return emptyMap()

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (pt in canonical.values) {
            minX = min(minX, pt.x)
            maxX = max(maxX, pt.x)
            minY = min(minY, pt.y)
            maxY = max(maxY, pt.y)
        }

        val spanX = (maxX - minX).coerceAtLeast(0.5f)
        val spanY = (maxY - minY).coerceAtLeast(0.5f)
        // Uniform positive scale preserves 100% of joint angles and vertical tilt angles.
        val scale = min(0.58f / spanX, 0.62f / spanY).coerceIn(0.10f, 0.22f)
        val midX = (minX + maxX) * 0.5f
        val midY = (minY + maxY) * 0.5f

        return canonical.mapValues { (_, pt) ->
            Point2D(
                x = 0.50f + (pt.x - midX) * scale,
                y = 0.50f + (pt.y - midY) * scale,
                visibility = visibility,
            )
        }
    }

    private fun applyDeterministicMisalignment(
        screenLandmarks: Map<LandmarkType, Point2D>,
        pose: YogaPose,
        shouldMirror: Boolean,
    ): Map<LandmarkType, Point2D> {
        val mutable = screenLandmarks.toMutableMap()
        val effectiveRules = pose.angleRules
            .map { if (shouldMirror) PoseGeometry.mirrorRule(it) else it }
            .sortedBy { it.priority }

        var perturbedCount = 0
        val modifiedLandmarks = mutableSetOf<LandmarkType>()

        for (rule in effectiveRules) {
            if (perturbedCount >= 2) break
            val applied = perturbForRule(mutable, rule, modifiedLandmarks)
            if (applied) {
                perturbedCount += 1
            }
        }

        return mutable
    }

    private fun perturbForRule(
        landmarks: MutableMap<LandmarkType, Point2D>,
        rule: JointAngleRule,
        modifiedLandmarks: MutableSet<LandmarkType>,
    ): Boolean {
        val vertex = landmarks[rule.vertex] ?: return false

        if (rule.verticalReference) {
            // Tilt the upper segment cleanly out of vertical tolerance while keeping core in frame.
            val currentTilt = PoseGeometry.verticalTiltDegrees(
                vertex = vertex,
                top = landmarks[rule.jointA] ?: return false,
            )
            val deltaDeg = if (rule.maxDegrees < 90f) 52f else -52f
            val hipMid = midpointOrNull(landmarks, LandmarkType.LEFT_HIP, LandmarkType.RIGHT_HIP) ?: vertex
            if (rule.jointA in TORSO_AND_UPPER_LANDMARKS) {
                for (lm in TORSO_AND_UPPER_LANDMARKS) {
                    val pt = landmarks[lm] ?: continue
                    landmarks[lm] = rotateAndClamp(pt, hipMid, deltaDeg)
                    modifiedLandmarks.add(lm)
                }
            } else {
                val pt = landmarks[rule.jointA] ?: return false
                landmarks[rule.jointA] = rotateAndClamp(pt, vertex, deltaDeg)
                modifiedLandmarks.add(rule.jointA)
            }
            val newTilt = PoseGeometry.verticalTiltDegrees(
                vertex = landmarks[rule.vertex] ?: vertex,
                top = landmarks[rule.jointA] ?: return false,
            )
            return newTilt < rule.minDegrees - 10f || newTilt > rule.maxDegrees + 10f ||
                kotlin.math.abs(newTilt - currentTilt) > 20f
        }

        // Choose a non-core endpoint to rotate around vertex so torso projection stays stable.
        val movableJoint = when {
            rule.jointB !in CORE_TORSO_KEYS && rule.jointB !in modifiedLandmarks -> rule.jointB
            rule.jointA !in CORE_TORSO_KEYS && rule.jointA !in modifiedLandmarks -> rule.jointA
            else -> return false
        }
        val fixedJoint = if (movableJoint == rule.jointB) rule.jointA else rule.jointB
        val fixedPt = landmarks[fixedJoint] ?: return false
        val movablePt = landmarks[movableJoint] ?: return false

        // Try rotating +/- 60..95 degrees and pick the direction that causes the cleanest violation
        // while staying comfortably inside the camera frame.
        val candidates = listOf(70f, -70f, 95f, -95f, 55f, -55f)
        var bestPoint: Point2D? = null
        var bestSeverity = 0f

        for (delta in candidates) {
            val rotated = rotateAndClamp(movablePt, vertex, delta)
            val measured = PoseGeometry.angleDegrees(fixedPt, vertex, rotated)
            val severity = when {
                measured < rule.minDegrees -> rule.minDegrees - measured
                measured > rule.maxDegrees -> measured - rule.maxDegrees
                else -> 0f
            }
            if (severity > bestSeverity) {
                bestSeverity = severity
                bestPoint = rotated
            }
        }

        if (bestPoint != null && bestSeverity >= 15f) {
            landmarks[movableJoint] = bestPoint
            modifiedLandmarks.add(movableJoint)
            // Keep distal foot/hand points roughly attached when ankle/wrist moves.
            propagateDistalLimb(landmarks, movableJoint, movablePt, bestPoint)
            return true
        }
        return false
    }

    private fun propagateDistalLimb(
        landmarks: MutableMap<LandmarkType, Point2D>,
        movedJoint: LandmarkType,
        oldPt: Point2D,
        newPt: Point2D,
    ) {
        val dx = newPt.x - oldPt.x
        val dy = newPt.y - oldPt.y
        val children = when (movedJoint) {
            LandmarkType.LEFT_ANKLE -> listOf(LandmarkType.LEFT_HEEL, LandmarkType.LEFT_FOOT_INDEX)
            LandmarkType.RIGHT_ANKLE -> listOf(LandmarkType.RIGHT_HEEL, LandmarkType.RIGHT_FOOT_INDEX)
            LandmarkType.LEFT_ELBOW -> listOf(LandmarkType.LEFT_WRIST)
            LandmarkType.RIGHT_ELBOW -> listOf(LandmarkType.RIGHT_WRIST)
            else -> emptyList()
        }
        for (child in children) {
            val pt = landmarks[child] ?: continue
            landmarks[child] = pt.copy(
                x = (pt.x + dx).coerceIn(0.08f, 0.92f),
                y = (pt.y + dy).coerceIn(0.08f, 0.92f),
            )
        }
    }

    private fun rotateAndClamp(
        point: Point2D,
        pivot: Point2D,
        degrees: Float,
    ): Point2D {
        val radians = degrees * (PI / 180.0)
        val cosA = cos(radians)
        val sinA = sin(radians)
        val dx = (point.x - pivot.x).toDouble()
        val dy = (point.y - pivot.y).toDouble()
        val nx = (pivot.x + dx * cosA - dy * sinA).toFloat().coerceIn(0.08f, 0.92f)
        val ny = (pivot.y + dx * sinA + dy * cosA).toFloat().coerceIn(0.08f, 0.92f)
        return point.copy(x = nx, y = ny)
    }

    private fun midpointOrNull(
        landmarks: Map<LandmarkType, Point2D>,
        a: LandmarkType,
        b: LandmarkType,
    ): Point2D? {
        val pa = landmarks[a] ?: return null
        val pb = landmarks[b] ?: return null
        return PoseGeometry.midpoint(pa, pb)
    }
}
