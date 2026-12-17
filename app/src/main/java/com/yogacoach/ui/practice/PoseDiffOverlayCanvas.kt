package com.yogacoach.ui.practice

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yogacoach.model.CorrectionArrow
import com.yogacoach.model.LandmarkType
import com.yogacoach.model.Point2D
import com.yogacoach.model.PoseEvaluationResult
import com.yogacoach.poseengine.PoseGeometry
import com.yogacoach.ui.theme.AlignedEmerald
import com.yogacoach.ui.theme.HudDarkGlass
import com.yogacoach.ui.theme.MisalignedCoral
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private val PILL_LABEL_STYLE = TextStyle(
    color = Color.White,
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.SemiBold,
    fontSize = 12.sp,
    lineHeight = 14.sp,
)

/**
 * Real-time visual posture diff overlay rendered on top of the camera preview:
 * 1. Optional dashed rounded mat-framing guide rectangle.
 * 2. Translucent dashed white ideal target ghost skeleton.
 * 3. Live user skeleton diff segments colored emerald (aligned) or coral (misaligned)
 *    with glowing joint dots.
 * 4. Up to 2 coral directional correction arrows with arrowheads and high-contrast
 *    floating pill badges.
 */
@Composable
fun PoseDiffOverlayCanvas(
    evaluation: PoseEvaluationResult?,
    showDiffOverlay: Boolean,
    showFramingGuide: Boolean,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()

    Canvas(modifier = modifier) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas

        if (showFramingGuide) {
            drawMatFramingGuide()
        }

        if (!showDiffOverlay || evaluation == null) return@Canvas

        val ghost = evaluation.targetGhostLandmarks
        if (ghost.isNotEmpty()) {
            drawTargetGhostSkeleton(ghost)
        }

        val user = evaluation.userScreenLandmarks
        if (user.isNotEmpty()) {
            drawUserSkeletonAndDiffs(evaluation)
        }

        val arrows = evaluation.correctionArrows.take(2)
        for (arrow in arrows) {
            drawCorrectionArrowWithBadge(
                arrow = arrow,
                textMeasurer = textMeasurer,
            )
        }
    }
}

private fun DrawScope.drawMatFramingGuide() {
    val insetX = size.width * 0.06f
    val insetY = size.height * 0.14f
    val rectWidth = (size.width - insetX * 2f).coerceAtLeast(1f)
    val rectHeight = (size.height - insetY * 2f).coerceAtLeast(1f)
    val cornerRadius = 24.dp.toPx()

    drawRoundRect(
        color = Color.White.copy(alpha = 0.65f),
        topLeft = Offset(insetX, insetY),
        size = Size(rectWidth, rectHeight),
        cornerRadius = CornerRadius(cornerRadius, cornerRadius),
        style = Stroke(
            width = 2.5.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(
                intervals = floatArrayOf(18.dp.toPx(), 12.dp.toPx()),
                phase = 0f,
            ),
        ),
    )
}

private fun DrawScope.drawTargetGhostSkeleton(
    ghostLandmarks: Map<LandmarkType, Point2D>,
) {
    val dashEffect = PathEffect.dashPathEffect(
        intervals = floatArrayOf(10.dp.toPx(), 7.dp.toPx()),
        phase = 0f,
    )
    val ghostStroke = 3.dp.toPx()
    val ghostColor = Color.White.copy(alpha = 0.58f)

    for ((startType, endType) in PoseGeometry.standardSkeletonConnections) {
        val start = ghostLandmarks[startType]?.toCanvasOffset(size) ?: continue
        val end = ghostLandmarks[endType]?.toCanvasOffset(size) ?: continue
        drawLine(
            color = ghostColor,
            start = start,
            end = end,
            strokeWidth = ghostStroke,
            cap = StrokeCap.Round,
            pathEffect = dashEffect,
        )
    }

    val jointRadius = 3.5.dp.toPx()
    val jointStroke = 1.5.dp.toPx()
    for (pt in ghostLandmarks.values) {
        drawCircle(
            color = Color.White.copy(alpha = 0.50f),
            radius = jointRadius,
            center = pt.toCanvasOffset(size),
            style = Stroke(width = jointStroke),
        )
    }
}

private fun DrawScope.drawUserSkeletonAndDiffs(
    evaluation: PoseEvaluationResult,
) {
    val user = evaluation.userScreenLandmarks
    val baseColor = if (evaluation.alignmentScore >= 80 && !evaluation.hasSafetyViolation) {
        AlignedEmerald.copy(alpha = 0.55f)
    } else {
        Color.White.copy(alpha = 0.36f)
    }
    val baseStroke = 3.dp.toPx()

    // Baseline connected posture so un-ruled limbs still read clearly
    for ((startType, endType) in PoseGeometry.standardSkeletonConnections) {
        val p1 = user[startType] ?: continue
        val p2 = user[endType] ?: continue
        if (p1.visibility < 0.35f || p2.visibility < 0.35f) continue
        drawLine(
            color = baseColor,
            start = p1.toCanvasOffset(size),
            end = p2.toCanvasOffset(size),
            strokeWidth = baseStroke,
            cap = StrokeCap.Round,
        )
    }

    // Track misaligned joints so joint dots reflect segment status cleanly
    val misalignedJoints = mutableSetOf<LandmarkType>()
    val haloStroke = 10.dp.toPx()
    val boneStroke = 4.8.dp.toPx()

    for (diff in evaluation.segmentDiffs) {
        val p1 = user[diff.start] ?: continue
        val p2 = user[diff.end] ?: continue
        val start = p1.toCanvasOffset(size)
        val end = p2.toCanvasOffset(size)
        val segmentColor = if (diff.isAligned) AlignedEmerald else MisalignedCoral
        if (!diff.isAligned) {
            misalignedJoints.add(diff.start)
            misalignedJoints.add(diff.end)
        }

        drawLine(
            color = segmentColor.copy(alpha = 0.28f),
            start = start,
            end = end,
            strokeWidth = haloStroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = segmentColor,
            start = start,
            end = end,
            strokeWidth = boneStroke,
            cap = StrokeCap.Round,
        )
    }

    // Glowing circular joint dots
    val glowRadius = 8.dp.toPx()
    val coreRadius = 4.5.dp.toPx()
    val centerRadius = 2.dp.toPx()

    for ((type, pt) in user) {
        if (pt.visibility < 0.35f) continue
        val center = pt.toCanvasOffset(size)
        val dotColor = if (type in misalignedJoints) MisalignedCoral else AlignedEmerald

        drawCircle(
            color = dotColor.copy(alpha = 0.32f),
            radius = glowRadius,
            center = center,
        )
        drawCircle(
            color = dotColor,
            radius = coreRadius,
            center = center,
        )
        drawCircle(
            color = Color.White,
            radius = centerRadius,
            center = center,
        )
    }
}

private fun DrawScope.drawCorrectionArrowWithBadge(
    arrow: CorrectionArrow,
    textMeasurer: TextMeasurer,
) {
    val from = arrow.fromScreen.toCanvasOffset(size)
    val rawTo = arrow.toScreen.toCanvasOffset(size)
    val dx = rawTo.x - from.x
    val dy = rawTo.y - from.y
    val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()

    val minArrowLen = 40.dp.toPx()
    val to = if (dist < minArrowLen) {
        val dirX = if (dist > 1f) dx / dist else 0f
        val dirY = if (dist > 1f) dy / dist else -1f
        Offset(
            x = (from.x + dirX * minArrowLen).coerceIn(16.dp.toPx(), size.width - 16.dp.toPx()),
            y = (from.y + dirY * minArrowLen).coerceIn(16.dp.toPx(), size.height - 16.dp.toPx()),
        )
    } else {
        rawTo
    }

    val angle = atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble())
    val headLength = 13.dp.toPx()
    val shaftEnd = Offset(
        x = to.x - (cos(angle) * headLength * 0.72).toFloat(),
        y = to.y - (sin(angle) * headLength * 0.72).toFloat(),
    )

    // Subtle dark casing underneath coral arrow for contrast over bright rooms
    drawLine(
        color = Color(0xBB141E2B),
        start = from,
        end = shaftEnd,
        strokeWidth = 6.5.dp.toPx(),
        cap = StrokeCap.Round,
    )
    drawLine(
        color = MisalignedCoral,
        start = from,
        end = shaftEnd,
        strokeWidth = 3.8.dp.toPx(),
        cap = StrokeCap.Round,
    )

    // Filled triangular arrowhead
    val wingSpread = PI / 6.0
    val wingLeft = Offset(
        x = to.x - (cos(angle - wingSpread) * headLength).toFloat(),
        y = to.y - (sin(angle - wingSpread) * headLength).toFloat(),
    )
    val wingRight = Offset(
        x = to.x - (cos(angle + wingSpread) * headLength).toFloat(),
        y = to.y - (sin(angle + wingSpread) * headLength).toFloat(),
    )

    val headPath = Path().apply {
        moveTo(to.x, to.y)
        lineTo(wingLeft.x, wingLeft.y)
        lineTo(wingRight.x, wingRight.y)
        close()
    }
    drawPath(path = headPath, color = MisalignedCoral)

    // High-contrast floating dark pill badge near arrow midpoint/tip
    val label = arrow.shortLabel.trim()
    if (label.isNotEmpty()) {
        val textResult = textMeasurer.measure(
            text = label,
            style = PILL_LABEL_STYLE,
        )
        val padH = 10.dp.toPx()
        val padV = 5.dp.toPx()
        val pillWidth = textResult.size.width + padH * 2f
        val pillHeight = textResult.size.height + padV * 2f
        val edgeMargin = 10.dp.toPx()

        val anchorX = (from.x + to.x) * 0.5f - pillWidth * 0.5f
        val anchorY = minOf(from.y, to.y) - pillHeight - 10.dp.toPx()
        val clampedX = anchorX.coerceIn(edgeMargin, (size.width - pillWidth - edgeMargin).coerceAtLeast(edgeMargin))
        val clampedY = anchorY.coerceIn(edgeMargin, (size.height - pillHeight - edgeMargin).coerceAtLeast(edgeMargin))

        val pillTopLeft = Offset(clampedX, clampedY)
        val pillSize = Size(pillWidth, pillHeight)
        val pillRadius = CornerRadius(pillHeight * 0.5f, pillHeight * 0.5f)

        drawRoundRect(
            color = HudDarkGlass,
            topLeft = pillTopLeft,
            size = pillSize,
            cornerRadius = pillRadius,
        )
        drawRoundRect(
            color = MisalignedCoral,
            topLeft = pillTopLeft,
            size = pillSize,
            cornerRadius = pillRadius,
            style = Stroke(width = 1.25.dp.toPx()),
        )
        drawText(
            textLayoutResult = textResult,
            topLeft = Offset(clampedX + padH, clampedY + padV),
        )
    }
}

private fun Point2D.toCanvasOffset(canvasSize: Size): Offset = Offset(
    x = x * canvasSize.width,
    y = y * canvasSize.height,
)
