package com.yogacoach.catalog

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.yogacoach.model.LandmarkType
import com.yogacoach.model.Point2D
import com.yogacoach.model.YogaPose
import com.yogacoach.ui.theme.SilhouetteNavy
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Editorial minimalist vector silhouette renderer built directly from a pose's
 * normalized canonical skeleton. Automatically scales and centers cleanly inside
 * any Canvas aspect ratio without clipping or distortion.
 */
@Composable
fun PoseSilhouette(
    pose: YogaPose,
    modifier: Modifier = Modifier,
    tint: Color = SilhouetteNavy,
    mirrorHorizontal: Boolean = false,
    contentDescription: String? = "${pose.englishName} pose silhouette",
) {
    val semanticsModifier = if (contentDescription != null) {
        val description = contentDescription
        modifier.semantics { this.contentDescription = description }
    } else {
        modifier
    }

    Canvas(modifier = semanticsModifier) {
        drawPoseSilhouette(
            skeleton = pose.canonicalSkeleton,
            tint = tint,
            mirrorHorizontal = mirrorHorizontal,
        )
    }
}

/**
 * Convenience composable rendering a pose silhouette by catalog ID.
 * Falls back gracefully to Mountain Pose if an unknown ID is provided.
 */
@Composable
fun PoseSilhouetteById(
    poseId: String,
    modifier: Modifier = Modifier,
    tint: Color = SilhouetteNavy,
    mirrorHorizontal: Boolean = false,
    contentDescription: String? = null,
) {
    val pose = YogaCatalog.poseById(poseId) ?: YogaCatalog.allPoses.first()
    PoseSilhouette(
        pose = pose,
        modifier = modifier,
        tint = tint,
        mirrorHorizontal = mirrorHorizontal,
        contentDescription = contentDescription ?: "${pose.englishName} pose silhouette",
    )
}

internal data class SilhouetteBounds(
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val torsoLength: Float,
) {
    val width: Float get() = (maxX - minX).coerceAtLeast(0.1f)
    val height: Float get() = (maxY - minY).coerceAtLeast(0.1f)
}

internal fun computeSilhouetteBounds(
    landmarks: Map<LandmarkType, Point2D>,
    mirrorHorizontal: Boolean = false,
): SilhouetteBounds? {
    if (landmarks.isEmpty()) return null

    val transformed = if (mirrorHorizontal) {
        landmarks.mapValues { (_, pt) -> pt.copy(x = -pt.x) }
    } else {
        landmarks
    }

    val lSh = transformed[LandmarkType.LEFT_SHOULDER]
    val rSh = transformed[LandmarkType.RIGHT_SHOULDER]
    val lHip = transformed[LandmarkType.LEFT_HIP]
    val rHip = transformed[LandmarkType.RIGHT_HIP]

    val torsoLen = if (lSh != null && rSh != null && lHip != null && rHip != null) {
        val shMidX = (lSh.x + rSh.x) * 0.5f
        val shMidY = (lSh.y + rSh.y) * 0.5f
        val hipMidX = (lHip.x + rHip.x) * 0.5f
        val hipMidY = (lHip.y + rHip.y) * 0.5f
        hypot((shMidX - hipMidX).toDouble(), (shMidY - hipMidY).toDouble())
            .toFloat()
            .coerceAtLeast(0.25f)
    } else {
        1f
    }

    val headMargin = 0.20f * torsoLen
    val limbMargin = 0.16f * torsoLen

    var minX = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY

    for ((type, pt) in transformed) {
        val pad = if (type == LandmarkType.NOSE) headMargin else limbMargin
        minX = min(minX, pt.x - pad)
        maxX = max(maxX, pt.x + pad)
        minY = min(minY, pt.y - pad)
        maxY = max(maxY, pt.y + pad)
    }

    return SilhouetteBounds(
        minX = minX,
        maxX = maxX,
        minY = minY,
        maxY = maxY,
        torsoLength = torsoLen,
    )
}

private fun DrawScope.drawPoseSilhouette(
    skeleton: Map<LandmarkType, Point2D>,
    tint: Color,
    mirrorHorizontal: Boolean,
) {
    if (skeleton.isEmpty() || size.width <= 1f || size.height <= 1f) return

    val transformed = if (mirrorHorizontal) {
        skeleton.mapValues { (_, pt) -> pt.copy(x = -pt.x) }
    } else {
        skeleton
    }

    val bounds = computeSilhouetteBounds(transformed, mirrorHorizontal = false) ?: return
    val margin = min(size.width, size.height) * 0.06f
    val availWidth = (size.width - margin * 2f).coerceAtLeast(1f)
    val availHeight = (size.height - margin * 2f).coerceAtLeast(1f)
    val scale = min(availWidth / bounds.width, availHeight / bounds.height)

    val centerX = size.width * 0.5f - (bounds.minX + bounds.maxX) * 0.5f * scale
    val centerY = size.height * 0.5f - (bounds.minY + bounds.maxY) * 0.5f * scale
    val unit = bounds.torsoLength * scale

    fun pt(type: LandmarkType): Offset? = transformed[type]?.let {
        Offset(centerX + it.x * scale, centerY + it.y * scale)
    }

    val nose = pt(LandmarkType.NOSE)
    val lSh = pt(LandmarkType.LEFT_SHOULDER)
    val rSh = pt(LandmarkType.RIGHT_SHOULDER)
    val lElb = pt(LandmarkType.LEFT_ELBOW)
    val rElb = pt(LandmarkType.RIGHT_ELBOW)
    val lWri = pt(LandmarkType.LEFT_WRIST)
    val rWri = pt(LandmarkType.RIGHT_WRIST)
    val lHip = pt(LandmarkType.LEFT_HIP)
    val rHip = pt(LandmarkType.RIGHT_HIP)
    val lKne = pt(LandmarkType.LEFT_KNEE)
    val rKne = pt(LandmarkType.RIGHT_KNEE)
    val lAnk = pt(LandmarkType.LEFT_ANKLE)
    val rAnk = pt(LandmarkType.RIGHT_ANKLE)
    val lHeel = pt(LandmarkType.LEFT_HEEL)
    val rHeel = pt(LandmarkType.RIGHT_HEEL)
    val lFoot = pt(LandmarkType.LEFT_FOOT_INDEX)
    val rFoot = pt(LandmarkType.RIGHT_FOOT_INDEX)

    // 1. Legs & feet
    drawLeg(
        hip = lHip,
        knee = lKne,
        ankle = lAnk,
        heel = lHeel,
        footIndex = lFoot,
        unit = unit,
        color = tint,
    )
    drawLeg(
        hip = rHip,
        knee = rKne,
        ankle = rAnk,
        heel = rHeel,
        footIndex = rFoot,
        unit = unit,
        color = tint,
    )

    // 2. Smooth tapered editorial torso
    if (lSh != null && rSh != null && lHip != null && rHip != null) {
        drawSculptedTorso(
            leftShoulder = lSh,
            rightShoulder = rSh,
            leftHip = lHip,
            rightHip = rHip,
            unit = unit,
            color = tint,
        )
    }

    // 3. Neck and rounded head
    if (nose != null && lSh != null && rSh != null) {
        val shMid = Offset((lSh.x + rSh.x) * 0.5f, (lSh.y + rSh.y) * 0.5f)
        drawTaperedLimb(
            start = shMid,
            end = nose,
            startRadius = 0.082f * unit,
            endRadius = 0.056f * unit,
            color = tint,
        )
        drawCircle(
            color = tint,
            radius = 0.162f * unit,
            center = nose,
        )
    }

    // 4. Arms & graceful tapered hands
    drawArm(
        shoulder = lSh,
        elbow = lElb,
        wrist = lWri,
        unit = unit,
        color = tint,
    )
    drawArm(
        shoulder = rSh,
        elbow = rElb,
        wrist = rWri,
        unit = unit,
        color = tint,
    )
}

private fun DrawScope.drawSculptedTorso(
    leftShoulder: Offset,
    rightShoulder: Offset,
    leftHip: Offset,
    rightHip: Offset,
    unit: Float,
    color: Color,
) {
    val shMid = Offset((leftShoulder.x + rightShoulder.x) * 0.5f, (leftShoulder.y + rightShoulder.y) * 0.5f)
    val hipMid = Offset((leftHip.x + rightHip.x) * 0.5f, (leftHip.y + rightHip.y) * 0.5f)

    val axisDx = hipMid.x - shMid.x
    val axisDy = hipMid.y - shMid.y
    val axisLen = hypot(axisDx.toDouble(), axisDy.toDouble()).toFloat().coerceAtLeast(1f)
    val ux = axisDx / axisLen
    val uy = axisDy / axisLen
    val px = -uy
    val py = ux

    val shSpread = hypot(
        (rightShoulder.x - leftShoulder.x).toDouble(),
        (rightShoulder.y - leftShoulder.y).toDouble(),
    ).toFloat() * 0.5f
    val hipSpread = hypot(
        (rightHip.x - leftHip.x).toDouble(),
        (rightHip.y - leftHip.y).toDouble(),
    ).toFloat() * 0.5f

    // Guarantee realistic anatomical volume in both front-facing and side-profile views
    val topHalfW = max(shSpread + 0.055f * unit, 0.145f * unit)
    val botHalfW = max(hipSpread + 0.048f * unit, 0.135f * unit)
    val waistHalfW = max(min(topHalfW, botHalfW) * 0.78f, 0.105f * unit)

    val topLeft = Offset(shMid.x - px * topHalfW, shMid.y - py * topHalfW)
    val topRight = Offset(shMid.x + px * topHalfW, shMid.y + py * topHalfW)
    val waistMid = Offset(shMid.x + axisDx * 0.56f, shMid.y + axisDy * 0.56f)
    val waistLeft = Offset(waistMid.x - px * waistHalfW, waistMid.y - py * waistHalfW)
    val waistRight = Offset(waistMid.x + px * waistHalfW, waistMid.y + py * waistHalfW)
    val botLeft = Offset(hipMid.x - px * botHalfW, hipMid.y - py * botHalfW)
    val botRight = Offset(hipMid.x + px * botHalfW, hipMid.y + py * botHalfW)

    val topCrown = Offset(shMid.x - ux * 0.06f * unit, shMid.y - uy * 0.06f * unit)
    val botPelvis = Offset(hipMid.x + ux * 0.09f * unit, hipMid.y + uy * 0.09f * unit)

    val torsoPath = Path().apply {
        moveTo(topLeft.x, topLeft.y)
        quadraticTo(topCrown.x, topCrown.y, topRight.x, topRight.y)
        quadraticTo(waistRight.x, waistRight.y, botRight.x, botRight.y)
        quadraticTo(botPelvis.x, botPelvis.y, botLeft.x, botLeft.y)
        quadraticTo(waistLeft.x, waistLeft.y, topLeft.x, topLeft.y)
        close()
    }
    drawPath(path = torsoPath, color = color)

    // Soft shoulder deltoid & hip caps to blend limbs cleanly into torso
    drawCircle(color = color, radius = 0.076f * unit, center = leftShoulder)
    drawCircle(color = color, radius = 0.076f * unit, center = rightShoulder)
    drawCircle(color = color, radius = 0.104f * unit, center = leftHip)
    drawCircle(color = color, radius = 0.104f * unit, center = rightHip)
}

private fun DrawScope.drawArm(
    shoulder: Offset?,
    elbow: Offset?,
    wrist: Offset?,
    unit: Float,
    color: Color,
) {
    if (shoulder != null && elbow != null) {
        drawTaperedLimb(
            start = shoulder,
            end = elbow,
            startRadius = 0.072f * unit,
            endRadius = 0.054f * unit,
            color = color,
        )
    }
    if (elbow != null && wrist != null) {
        drawTaperedLimb(
            start = elbow,
            end = wrist,
            startRadius = 0.052f * unit,
            endRadius = 0.036f * unit,
            color = color,
        )
        // Subtle hand extension along forearm trajectory
        val dx = wrist.x - elbow.x
        val dy = wrist.y - elbow.y
        val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len > 1f) {
            val handTip = Offset(
                x = wrist.x + (dx / len) * (0.095f * unit),
                y = wrist.y + (dy / len) * (0.095f * unit),
            )
            drawTaperedLimb(
                start = wrist,
                end = handTip,
                startRadius = 0.035f * unit,
                endRadius = 0.022f * unit,
                color = color,
            )
        }
    }
}

private fun DrawScope.drawLeg(
    hip: Offset?,
    knee: Offset?,
    ankle: Offset?,
    heel: Offset?,
    footIndex: Offset?,
    unit: Float,
    color: Color,
) {
    if (hip != null && knee != null) {
        drawTaperedLimb(
            start = hip,
            end = knee,
            startRadius = 0.105f * unit,
            endRadius = 0.072f * unit,
            color = color,
        )
    }
    if (knee != null && ankle != null) {
        drawTaperedLimb(
            start = knee,
            end = ankle,
            startRadius = 0.070f * unit,
            endRadius = 0.044f * unit,
            color = color,
        )
    }
    if (ankle != null && footIndex != null) {
        if (heel != null) {
            drawTaperedLimb(
                start = ankle,
                end = heel,
                startRadius = 0.042f * unit,
                endRadius = 0.036f * unit,
                color = color,
            )
            drawTaperedLimb(
                start = heel,
                end = footIndex,
                startRadius = 0.038f * unit,
                endRadius = 0.024f * unit,
                color = color,
            )
        }
        drawTaperedLimb(
            start = ankle,
            end = footIndex,
            startRadius = 0.040f * unit,
            endRadius = 0.024f * unit,
            color = color,
        )
    }
}

private fun DrawScope.drawTaperedLimb(
    start: Offset,
    end: Offset,
    startRadius: Float,
    endRadius: Float,
    color: Color,
) {
    drawCircle(color = color, radius = startRadius, center = start)
    drawCircle(color = color, radius = endRadius, center = end)

    val dx = end.x - start.x
    val dy = end.y - start.y
    val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
    if (dist <= 0.5f) return

    val nx = -dy / dist
    val ny = dx / dist

    val path = Path().apply {
        moveTo(start.x + nx * startRadius, start.y + ny * startRadius)
        lineTo(end.x + nx * endRadius, end.y + ny * endRadius)
        lineTo(end.x - nx * endRadius, end.y - ny * endRadius)
        lineTo(start.x - nx * startRadius, start.y - ny * startRadius)
        close()
    }
    drawPath(path = path, color = color)
}
