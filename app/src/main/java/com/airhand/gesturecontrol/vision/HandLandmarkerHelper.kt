package com.airhand.gesturecontrol.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import com.airhand.gesturecontrol.model.HandLandmarkPoint
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult

/**
 * Wraps MediaPipe HandLandmarker (21 3D hand keypoints) in LIVE_STREAM mode
 * using the bundled offline `assets/hand_landmarker.task` model.
 */
class HandLandmarkerHelper(
    private val context: Context,
    private val onResult: (List<HandLandmarkPoint>?, Long) -> Unit,
    private val onError: (String) -> Unit
) {
    private var landmarker: HandLandmarker? = null

    fun setup() {
        close()
        try {
            val baseOptions = BaseOptions.builder()
                .setDelegate(Delegate.CPU)
                .setModelAssetPath(MODEL_ASSET_NAME)
                .build()

            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setMinHandDetectionConfidence(0.55f)
                .setMinHandPresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .setResultListener { result: HandLandmarkerResult, _ ->
                    val firstHand = result.landmarks().firstOrNull()
                    val points = firstHand?.map { lm ->
                        HandLandmarkPoint(lm.x(), lm.y(), lm.z())
                    }
                    onResult(points, result.timestampMs())
                }
                .setErrorListener { error ->
                    onError(error.message ?: "Hand tracking error")
                }
                .build()

            landmarker = HandLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            onError("Failed to initialize MediaPipe Hand Landmarker: ${e.message}")
        }
    }

    fun detectAsync(bitmap: Bitmap, rotationDegrees: Int) {
        val activeLandmarker = landmarker ?: return
        val frameTimeMs = SystemClock.uptimeMillis()

        val rotatedBitmap = if (rotationDegrees != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, false)
        } else {
            bitmap
        }

        try {
            val mpImage = BitmapImageBuilder(rotatedBitmap).build()
            activeLandmarker.detectAsync(mpImage, frameTimeMs)
        } catch (e: Exception) {
            onError("Frame detection failed: ${e.message}")
        }
    }

    fun close() {
        runCatching { landmarker?.close() }
        landmarker = null
    }

    companion object {
        const val MODEL_ASSET_NAME = "hand_landmarker.task"
    }
}
