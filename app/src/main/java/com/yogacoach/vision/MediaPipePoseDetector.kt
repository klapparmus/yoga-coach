package com.yogacoach.vision

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import com.yogacoach.model.LandmarkType
import com.yogacoach.model.Point2D
import com.yogacoach.model.PoseFrame

/**
 * On-device MediaPipe Pose Landmarker wrapper running in [RunningMode.LIVE_STREAM]
 * using the bundled `pose_landmarker_lite.task` asset.
 *
 * Attempts GPU acceleration first and falls back transparently to CPU so older
 * hardware and Android emulators remain stable without crashing.
 */
class MediaPipePoseDetector(
    context: Context,
    private val onPoseFrame: (PoseFrame) -> Unit,
    private val onError: (String) -> Unit = {},
) : AutoCloseable {

    private val lock = Any()

    @Volatile
    private var lastIsMirrored: Boolean = false

    @Volatile
    private var isClosed: Boolean = false

    private var lastTimestampMs: Long = -1L
    private var poseLandmarker: PoseLandmarker? = null

    val activeDelegate: Delegate?
        get() = initializedDelegate

    @Volatile
    private var initializedDelegate: Delegate? = null

    init {
        val appContext = context.applicationContext
        val gpuLandmarker = runCatching {
            createLandmarker(appContext, Delegate.GPU)
        }.getOrNull()

        if (gpuLandmarker != null) {
            poseLandmarker = gpuLandmarker
            initializedDelegate = Delegate.GPU
        } else {
            val cpuResult = runCatching {
                createLandmarker(appContext, Delegate.CPU)
            }
            poseLandmarker = cpuResult.getOrNull()
            if (poseLandmarker != null) {
                initializedDelegate = Delegate.CPU
            } else {
                val message = cpuResult.exceptionOrNull()?.message
                    ?: "On-device pose model could not initialize"
                onError(message)
            }
        }
    }

    private fun createLandmarker(
        appContext: Context,
        delegate: Delegate,
    ): PoseLandmarker {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath(MODEL_ASSET_PATH)
            .setDelegate(delegate)
            .build()

        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setMinPoseDetectionConfidence(MIN_POSE_DETECTION_CONFIDENCE)
            .setMinPosePresenceConfidence(MIN_POSE_PRESENCE_CONFIDENCE)
            .setMinTrackingConfidence(MIN_TRACKING_CONFIDENCE)
            .setNumPoses(NUM_POSES)
            .setResultListener { result, _ ->
                if (isClosed) return@setResultListener
                val frame = toPoseFrame(result = result, isMirrored = lastIsMirrored)
                if (frame != null) {
                    onPoseFrame(frame)
                }
            }
            .setErrorListener { runtimeException ->
                if (!isClosed) {
                    onError(runtimeException.message ?: "Pose detection error")
                }
            }
            .build()

        return PoseLandmarker.createFromOptions(appContext, options)
    }

    /**
     * Submits a bitmap frame asynchronously to MediaPipe LIVE_STREAM inference.
     * Guarantees strictly monotonically increasing timestamps as required by MediaPipe.
     */
    fun detectAsync(
        bitmap: Bitmap,
        timestampMs: Long,
        isMirrored: Boolean,
    ) {
        val landmarker: PoseLandmarker
        val monotonicTimestampMs: Long
        synchronized(lock) {
            if (isClosed) return
            landmarker = poseLandmarker ?: return
            lastIsMirrored = isMirrored
            monotonicTimestampMs = if (timestampMs <= lastTimestampMs) {
                lastTimestampMs + 1L
            } else {
                timestampMs
            }
            lastTimestampMs = monotonicTimestampMs
        }

        try {
            val mpImage = BitmapImageBuilder(bitmap).build()
            landmarker.detectAsync(mpImage, monotonicTimestampMs)
        } catch (t: Throwable) {
            if (!isClosed) {
                onError(t.message ?: "Pose frame inference failed")
            }
        }
    }

    override fun close() {
        val toClose: PoseLandmarker?
        synchronized(lock) {
            if (isClosed) return
            isClosed = true
            toClose = poseLandmarker
            poseLandmarker = null
        }
        runCatching { toClose?.close() }
    }

    companion object {
        const val MODEL_ASSET_PATH = "pose_landmarker_lite.task"
        const val MIN_POSE_DETECTION_CONFIDENCE = 0.5f
        const val MIN_POSE_PRESENCE_CONFIDENCE = 0.5f
        const val MIN_TRACKING_CONFIDENCE = 0.5f
        const val NUM_POSES = 1

        internal fun toPoseFrame(
            result: PoseLandmarkerResult,
            isMirrored: Boolean,
        ): PoseFrame? {
            val firstPose = result.landmarks().firstOrNull() ?: return null
            if (firstPose.isEmpty()) return null

            val mapped = LinkedHashMap<LandmarkType, Point2D>(LandmarkType.entries.size)
            for (landmarkType in LandmarkType.entries) {
                val index = landmarkType.mediaPipeIndex
                if (index in firstPose.indices) {
                    val lm = firstPose[index]
                    mapped[landmarkType] = Point2D(
                        x = lm.x(),
                        y = lm.y(),
                        visibility = lm.visibility().orElse(1f),
                    )
                }
            }

            if (mapped.isEmpty()) return null
            return PoseFrame(
                timestampMs = result.timestampMs(),
                landmarks = mapped,
                isMirrored = isMirrored,
            )
        }
    }
}
