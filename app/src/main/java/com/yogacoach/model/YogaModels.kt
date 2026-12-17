package com.yogacoach.model

enum class Chapter(
    val displayName: String,
    val tagline: String,
) {
    MORNING("Morning", "Awaken & Energize"),
    AFTERNOON("Afternoon", "Reset & Focus"),
    EVENING("Evening", "Ground & Unwind"),
    DETOX("Detox", "Twist & Refresh"),
    RESTORE("Restore", "Soften & Recover"),
}

enum class BodySide {
    NONE,
    RIGHT,
    LEFT,
}

/**
 * Subset of MediaPipe 33 Pose Landmarks used for yoga alignment evaluation and rendering.
 * Raw MediaPipe indices match https://ai.google.dev/edge/mediapipe/solutions/vision/pose_landmarker
 */
enum class LandmarkType(val mediaPipeIndex: Int) {
    NOSE(0),
    LEFT_SHOULDER(11),
    RIGHT_SHOULDER(12),
    LEFT_ELBOW(13),
    RIGHT_ELBOW(14),
    LEFT_WRIST(15),
    RIGHT_WRIST(16),
    LEFT_HIP(23),
    RIGHT_HIP(24),
    LEFT_KNEE(25),
    RIGHT_KNEE(26),
    LEFT_ANKLE(27),
    RIGHT_ANKLE(28),
    LEFT_HEEL(29),
    RIGHT_HEEL(30),
    LEFT_FOOT_INDEX(31),
    RIGHT_FOOT_INDEX(32),
}

data class Point2D(
    val x: Float,
    val y: Float,
    val visibility: Float = 1f,
)

data class PoseFrame(
    val timestampMs: Long,
    val landmarks: Map<LandmarkType, Point2D>,
    val isMirrored: Boolean = false,
)

/**
 * Biomechanical joint-angle rubric rule evaluated in pure Kotlin.
 * When [verticalReference] is true, computes the acute angle between vector (vertex -> jointA)
 * and screen vertical upward (0, -1), useful for checking torso/spine uprightness.
 */
data class JointAngleRule(
    val id: String,
    val jointA: LandmarkType,
    val vertex: LandmarkType,
    val jointB: LandmarkType,
    val minDegrees: Float,
    val maxDegrees: Float,
    val priority: Int, // 1 = Safety/Knee/Spine, 2 = Hips/Stance, 3 = Arms/Reach
    val tooSmallCue: String,
    val tooLargeCue: String,
    val tooSmallLabel: String,
    val tooLargeLabel: String,
    val arrowJoint: LandmarkType,
    val segmentStart: LandmarkType,
    val segmentEnd: LandmarkType,
    val isSafetyCritical: Boolean = false,
    val verticalReference: Boolean = false,
)

data class PoseStepInstruction(
    val stepNumber: Int,
    val instruction: String,
    val silhouettePoseKey: String,
)

data class YogaPose(
    val id: String,
    val englishName: String,
    val sanskritName: String,
    val chapter: Chapter,
    val defaultBreaths: Int,
    val holdDurationLabel: String,
    val isBilateral: Boolean = false,
    val floorLowVisibility: Boolean = false,
    val steps: List<PoseStepInstruction>,
    val alignmentTips: List<String>,
    /**
     * Canonical 2D skeleton normalized around hip midpoint (0, 0) with torso length = 1.0
     * and +Y pointing downward (matching Android screen coordinates).
     */
    val canonicalSkeleton: Map<LandmarkType, Point2D>,
    val angleRules: List<JointAngleRule>,
)

data class RoutineStep(
    val stepNumber: Int,
    val poseId: String,
    val breaths: Int,
    val holdSecondsOverride: Int? = null,
    val bilateralOverride: Boolean? = null,
    val transitionCue: String,
    val subRounds: Int = 1,
)

data class YogaRoutine(
    val id: String,
    val chapter: Chapter,
    val title: String,
    val subtitle: String,
    val estimatedMinutes: Int,
    val rounds: Int = 1,
    val steps: List<RoutineStep>,
)

data class SegmentDiff(
    val start: LandmarkType,
    val end: LandmarkType,
    val isAligned: Boolean,
)

data class CorrectionArrow(
    val ruleId: String,
    val joint: LandmarkType,
    val fromScreen: Point2D,
    val toScreen: Point2D,
    val shortLabel: String,
    val spokenCue: String,
    val priority: Int,
    val severity: Float,
)

data class PoseEvaluationResult(
    val alignmentScore: Int,
    val hasSafetyViolation: Boolean,
    val framingOk: Boolean,
    val framingHint: String? = null,
    val lowVisibilityFallback: Boolean = false,
    val userScreenLandmarks: Map<LandmarkType, Point2D> = emptyMap(),
    val targetGhostLandmarks: Map<LandmarkType, Point2D> = emptyMap(),
    val segmentDiffs: List<SegmentDiff> = emptyList(),
    val correctionArrows: List<CorrectionArrow> = emptyList(),
    val topSpokenCue: String? = null,
    val topCueRuleId: String? = null,
)

data class PracticePreferences(
    val cameraCoachEnabled: Boolean = true,
    val waitUntilAligned: Boolean = true,
    val secondsPerBreath: Int = 5,
    val voiceEnabled: Boolean = true,
    val showDiffOverlay: Boolean = true,
)

data class PracticeSessionRecord(
    val id: Long = 0,
    val routineId: String,
    val routineTitle: String,
    val chapter: Chapter,
    val completedAtEpochMs: Long,
    val durationSeconds: Int,
    val averageAlignmentPercent: Int?,
    val usedCameraCoach: Boolean,
)
