package com.yogacoach.vision

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Size
import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yogacoach.model.PoseFrame
import java.util.concurrent.Executors

private val ANALYSIS_TARGET_SIZE = Size(640, 480)

/**
 * Full-bleed CameraX 1.4 preview + RGBA_8888 [ImageAnalysis] stream feeding
 * [MediaPipePoseDetector] completely on-device.
 */
@Composable
fun CameraPosePreview(
    useFrontCamera: Boolean,
    onPoseFrame: (PoseFrame) -> Unit,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnPoseFrame by rememberUpdatedState(onPoseFrame)
    val currentOnCameraError by rememberUpdatedState(onCameraError)

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val detector = remember(context) {
        MediaPipePoseDetector(
            context = context,
            onPoseFrame = { frame -> currentOnPoseFrame(frame) },
            onError = { message -> currentOnCameraError(message) },
        )
    }

    val previewView = remember(context) {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            detector.close()
            analysisExecutor.shutdown()
        }
    }

    DisposableEffect(lifecycleOwner, useFrontCamera, previewView) {
        var disposed = false
        var boundProvider: ProcessCameraProvider? = null
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)

        cameraProviderFuture.addListener(
            {
                if (disposed) return@addListener
                try {
                    val cameraProvider = cameraProviderFuture.get()
                    boundProvider = cameraProvider

                    val preferredSelector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    val resolvedSelector = when {
                        cameraProvider.hasCamera(preferredSelector) -> preferredSelector
                        cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> {
                            CameraSelector.DEFAULT_BACK_CAMERA
                        }
                        cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> {
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        }
                        else -> {
                            currentOnCameraError("No available camera found on this device.")
                            return@addListener
                        }
                    }

                    val preview = Preview.Builder()
                        .build()
                        .also { it.setSurfaceProvider(previewView.surfaceProvider) }

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                ANALYSIS_TARGET_SIZE,
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build()

                    val imageAnalysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build()

                    val isFrontSelected = resolvedSelector == CameraSelector.DEFAULT_FRONT_CAMERA
                    imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        try {
                            val uprightBitmap = imageProxyToUprightBitmap(imageProxy)
                            detector.detectAsync(
                                bitmap = uprightBitmap,
                                timestampMs = SystemClock.uptimeMillis(),
                                isMirrored = isFrontSelected,
                            )
                        } catch (t: Throwable) {
                            currentOnCameraError(t.message ?: "Camera frame analysis error")
                        } finally {
                            imageProxy.close()
                        }
                    }

                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        resolvedSelector,
                        preview,
                        imageAnalysis,
                    )
                } catch (t: Throwable) {
                    currentOnCameraError(t.message ?: "Unable to start camera preview")
                }
            },
            mainExecutor,
        )

        onDispose {
            disposed = true
            runCatching { boundProvider?.unbindAll() }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier,
    )
}

private fun imageProxyToUprightBitmap(imageProxy: ImageProxy): Bitmap {
    val rawBitmap = imageProxy.toBitmap()
    val rotationDegrees = imageProxy.imageInfo.rotationDegrees
    if (rotationDegrees == 0) {
        return rawBitmap
    }
    val matrix = Matrix().apply {
        postRotate(rotationDegrees.toFloat())
    }
    val rotated = Bitmap.createBitmap(
        rawBitmap,
        0,
        0,
        rawBitmap.width,
        rawBitmap.height,
        matrix,
        true,
    )
    if (rotated !== rawBitmap) {
        rawBitmap.recycle()
    }
    return rotated
}
