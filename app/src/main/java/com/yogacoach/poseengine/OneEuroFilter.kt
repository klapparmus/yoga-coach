package com.yogacoach.poseengine

import com.yogacoach.model.LandmarkType
import com.yogacoach.model.Point2D
import com.yogacoach.model.PoseFrame
import kotlin.math.PI
import kotlin.math.abs

/**
 * Adaptive 1D low-pass One-Euro filter (Casiez et al., CHI 2012).
 *
 * Reduces jitter during static holds while remaining responsive during fast pose transitions.
 */
class OneEuroFilter(
    private val minCutoff: Float = 1.2f,
    private val beta: Float = 0.08f,
    private val dCutoff: Float = 1.0f,
) {
    init {
        require(minCutoff > 0f) { "minCutoff must be > 0f, was $minCutoff" }
        require(beta >= 0f) { "beta must be >= 0f, was $beta" }
        require(dCutoff > 0f) { "dCutoff must be > 0f, was $dCutoff" }
    }

    private var lastTimestampMs: Long? = null
    private var xPrev: Float = 0f
    private var dxPrev: Float = 0f

    fun filter(value: Float, timestampMs: Long): Float {
        if (!value.isFinite()) {
            return xPrev
        }

        val prevTimestamp = lastTimestampMs
        if (prevTimestamp == null || timestampMs < prevTimestamp) {
            lastTimestampMs = timestampMs
            xPrev = value
            dxPrev = 0f
            return value
        }

        val dtMs = timestampMs - prevTimestamp
        if (dtMs == 0L) {
            return xPrev
        }

        val dtSeconds = dtMs / 1000.0
        val dx = ((value - xPrev) / dtSeconds).toFloat()
        val alphaD = smoothingFactor(dtSeconds, dCutoff.toDouble())
        val dxHat = exponentialSmoothing(alphaD, dx, dxPrev)

        val cutoff = minCutoff.toDouble() + beta.toDouble() * abs(dxHat.toDouble())
        val alpha = smoothingFactor(dtSeconds, cutoff)
        val xHat = exponentialSmoothing(alpha, value, xPrev)

        lastTimestampMs = timestampMs
        xPrev = xHat
        dxPrev = dxHat
        return xHat
    }

    fun reset() {
        lastTimestampMs = null
        xPrev = 0f
        dxPrev = 0f
    }

    private fun smoothingFactor(dtSeconds: Double, cutoffHz: Double): Float {
        val r = 2.0 * PI * cutoffHz * dtSeconds
        return (r / (r + 1.0)).toFloat()
    }

    private fun exponentialSmoothing(alpha: Float, current: Float, previous: Float): Float {
        return alpha * current + (1f - alpha) * previous
    }
}

/**
 * Manages independent X and Y [OneEuroFilter] instances for each tracked [LandmarkType].
 */
class PoseLandmarkSmoother(
    private val minCutoff: Float = 1.2f,
    private val beta: Float = 0.08f,
    private val dCutoff: Float = 1.0f,
) {
    private val xFilters = mutableMapOf<LandmarkType, OneEuroFilter>()
    private val yFilters = mutableMapOf<LandmarkType, OneEuroFilter>()

    fun smooth(frame: PoseFrame): PoseFrame {
        if (frame.landmarks.isEmpty()) {
            return frame
        }

        val smoothedLandmarks = LinkedHashMap<LandmarkType, Point2D>(frame.landmarks.size)
        for ((landmark, point) in frame.landmarks) {
            val xFilter = xFilters.getOrPut(landmark) { OneEuroFilter(minCutoff, beta, dCutoff) }
            val yFilter = yFilters.getOrPut(landmark) { OneEuroFilter(minCutoff, beta, dCutoff) }
            smoothedLandmarks[landmark] = Point2D(
                x = xFilter.filter(point.x, frame.timestampMs),
                y = yFilter.filter(point.y, frame.timestampMs),
                visibility = point.visibility,
            )
        }
        return frame.copy(landmarks = smoothedLandmarks)
    }

    fun reset() {
        xFilters.clear()
        yFilters.clear()
    }
}
