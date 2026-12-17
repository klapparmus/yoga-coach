package com.yogacoach.poseengine

import com.yogacoach.model.JointAngleRule
import com.yogacoach.model.LandmarkType
import com.yogacoach.model.Point2D
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.hypot

/**
 * Pure-Kotlin 2D pose geometry helpers for biomechanical angle evaluation and skeleton mirroring.
 */
object PoseGeometry {
    private const val EPSILON = 1e-6

    /**
     * Standard skeleton line connections for rendering target ghost and user pose overlays:
     * torso box, upper/lower arms, upper/lower legs, and neck-nose frame.
     */
    val standardSkeletonConnections: List<Pair<LandmarkType, LandmarkType>> = listOf(
        // Torso box
        LandmarkType.LEFT_SHOULDER to LandmarkType.RIGHT_SHOULDER,
        LandmarkType.LEFT_SHOULDER to LandmarkType.LEFT_HIP,
        LandmarkType.RIGHT_SHOULDER to LandmarkType.RIGHT_HIP,
        LandmarkType.LEFT_HIP to LandmarkType.RIGHT_HIP,
        // Upper & lower arms
        LandmarkType.LEFT_SHOULDER to LandmarkType.LEFT_ELBOW,
        LandmarkType.LEFT_ELBOW to LandmarkType.LEFT_WRIST,
        LandmarkType.RIGHT_SHOULDER to LandmarkType.RIGHT_ELBOW,
        LandmarkType.RIGHT_ELBOW to LandmarkType.RIGHT_WRIST,
        // Upper & lower legs
        LandmarkType.LEFT_HIP to LandmarkType.LEFT_KNEE,
        LandmarkType.LEFT_KNEE to LandmarkType.LEFT_ANKLE,
        LandmarkType.RIGHT_HIP to LandmarkType.RIGHT_KNEE,
        LandmarkType.RIGHT_KNEE to LandmarkType.RIGHT_ANKLE,
        // Neck-nose frame
        LandmarkType.NOSE to LandmarkType.LEFT_SHOULDER,
        LandmarkType.NOSE to LandmarkType.RIGHT_SHOULDER,
    )

    /**
     * Returns the interior angle (in degrees, 0..180) formed at [vertex] between rays
     * (vertex -> [a]) and (vertex -> [b]). Returns 0f safely for degenerate zero-length vectors.
     */
    fun angleDegrees(a: Point2D, vertex: Point2D, b: Point2D): Float {
        val v1x = (a.x - vertex.x).toDouble()
        val v1y = (a.y - vertex.y).toDouble()
        val v2x = (b.x - vertex.x).toDouble()
        val v2y = (b.y - vertex.y).toDouble()

        val mag1 = hypot(v1x, v1y)
        val mag2 = hypot(v2x, v2y)
        if (mag1 < EPSILON || mag2 < EPSILON || !mag1.isFinite() || !mag2.isFinite()) {
            return 0f
        }

        val dot = v1x * v2x + v1y * v2y
        val cosTheta = (dot / (mag1 * mag2)).coerceIn(-1.0, 1.0)
        return (acos(cosTheta) * (180.0 / PI)).toFloat()
    }

    /**
     * Returns the angle (in degrees, 0..180) between vector ([vertex] -> [top]) and
     * screen-upward vertical (0, -1), where +Y points downward. Returns 0f for degenerate vectors.
     */
    fun verticalTiltDegrees(vertex: Point2D, top: Point2D): Float {
        val vx = (top.x - vertex.x).toDouble()
        val vy = (top.y - vertex.y).toDouble()
        val mag = hypot(vx, vy)
        if (mag < EPSILON || !mag.isFinite()) {
            return 0f
        }

        // Dot product with upward unit vector (0, -1) equals -vy.
        val cosTheta = (-vy / mag).coerceIn(-1.0, 1.0)
        return (acos(cosTheta) * (180.0 / PI)).toFloat()
    }

    /**
     * Euclidean distance between two 2D points.
     */
    fun distance(a: Point2D, b: Point2D): Float {
        return hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toFloat()
    }

    /**
     * Midpoint between [a] and [b], taking the conservative minimum visibility of both endpoints.
     */
    fun midpoint(a: Point2D, b: Point2D): Point2D {
        return Point2D(
            x = (a.x + b.x) * 0.5f,
            y = (a.y + b.y) * 0.5f,
            visibility = minOf(a.visibility, b.visibility),
        )
    }

    /**
     * Reflects [point] horizontally across vertical axis x = [axisX].
     */
    fun mirrorX(point: Point2D, axisX: Float = 0.5f): Point2D {
        return point.copy(x = 2f * axisX - point.x)
    }

    /**
     * Swaps LEFT_* and RIGHT_* landmark identifiers while keeping midline landmarks unchanged.
     */
    fun mirrorLandmarkType(landmark: LandmarkType): LandmarkType = when (landmark) {
        LandmarkType.NOSE -> LandmarkType.NOSE
        LandmarkType.LEFT_SHOULDER -> LandmarkType.RIGHT_SHOULDER
        LandmarkType.RIGHT_SHOULDER -> LandmarkType.LEFT_SHOULDER
        LandmarkType.LEFT_ELBOW -> LandmarkType.RIGHT_ELBOW
        LandmarkType.RIGHT_ELBOW -> LandmarkType.LEFT_ELBOW
        LandmarkType.LEFT_WRIST -> LandmarkType.RIGHT_WRIST
        LandmarkType.RIGHT_WRIST -> LandmarkType.LEFT_WRIST
        LandmarkType.LEFT_HIP -> LandmarkType.RIGHT_HIP
        LandmarkType.RIGHT_HIP -> LandmarkType.LEFT_HIP
        LandmarkType.LEFT_KNEE -> LandmarkType.RIGHT_KNEE
        LandmarkType.RIGHT_KNEE -> LandmarkType.LEFT_KNEE
        LandmarkType.LEFT_ANKLE -> LandmarkType.RIGHT_ANKLE
        LandmarkType.RIGHT_ANKLE -> LandmarkType.LEFT_ANKLE
        LandmarkType.LEFT_HEEL -> LandmarkType.RIGHT_HEEL
        LandmarkType.RIGHT_HEEL -> LandmarkType.LEFT_HEEL
        LandmarkType.LEFT_FOOT_INDEX -> LandmarkType.RIGHT_FOOT_INDEX
        LandmarkType.RIGHT_FOOT_INDEX -> LandmarkType.LEFT_FOOT_INDEX
    }

    /**
     * Mirrors a canonical skeleton (hip-midpoint centered at 0, 0) across X = 0f and swaps
     * LEFT_* <-> RIGHT_* landmark keys for bilateral Left-side pose evaluation.
     */
    fun mirrorCanonicalSkeleton(
        skeleton: Map<LandmarkType, Point2D>,
    ): Map<LandmarkType, Point2D> {
        val mirrored = LinkedHashMap<LandmarkType, Point2D>(skeleton.size)
        for ((landmark, point) in skeleton) {
            mirrored[mirrorLandmarkType(landmark)] = mirrorX(point, axisX = 0f)
        }
        return mirrored
    }

    /**
     * Mirrors all anatomical landmark references inside a [JointAngleRule] for Left-side evaluation.
     */
    fun mirrorRule(rule: JointAngleRule): JointAngleRule = rule.copy(
        jointA = mirrorLandmarkType(rule.jointA),
        vertex = mirrorLandmarkType(rule.vertex),
        jointB = mirrorLandmarkType(rule.jointB),
        arrowJoint = mirrorLandmarkType(rule.arrowJoint),
        segmentStart = mirrorLandmarkType(rule.segmentStart),
        segmentEnd = mirrorLandmarkType(rule.segmentEnd),
    )
}
