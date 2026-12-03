package com.revlo.app.ui.screens.missions

import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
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
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Counts push-ups live from body pose (ML Kit, on-device — no internet, no AI cost).
 *
 * One rep = arms straight (UP) → elbows bent (DOWN) → arms straight again. Reps
 * only count while the body is in a plank: the torso must be closer to horizontal
 * than vertical, measured against real gravity so it works however the phone is
 * propped. Sitting or standing and bending the arms does not count.
 */
/** Counts reps of one exercise from a stream of body poses. */
interface PoseRepCounter {
    val reps: Int
    fun update(pose: Pose, gx: Float, gy: Float, now: Long = System.currentTimeMillis()): PushupCounter.Reading
}

class PushupCounter : PoseRepCounter {
    /** NOT_PLANK = body seen, but not in this exercise's starting position. */
    enum class Status { NO_BODY, NOT_PLANK, UP, DOWN }

    data class Reading(val status: Status, val reps: Int)

    override var reps = 0
        private set

    /** 0 = waiting for arms straight, 1 = up seen, 2 = went down (next up completes a rep). */
    private var phase = 0
    private var smoothedAngle: Double? = null
    private var lastSeenAt = 0L
    private var lastRepAt = 0L

    /**
     * @param gx,gy accelerometer x/y (m/s²) — tells which way is "down" in the image.
     */
    override fun update(pose: Pose, gx: Float, gy: Float, now: Long): Reading {
        val arm = bestArm(pose)
        if (arm == null) {
            // Lost the body for a while → a half-finished rep must not complete later.
            if (now - lastSeenAt > LOST_RESET_MS) { phase = 0; smoothedAngle = null }
            return Reading(Status.NO_BODY, reps)
        }
        lastSeenAt = now
        val (shoulder, elbow, wrist, hip) = arm

        if (hip != null && !isPlank(shoulder, hip, gx, gy)) {
            phase = 0
            smoothedAngle = null
            return Reading(Status.NOT_PLANK, reps)
        }

        val raw = angle(shoulder, elbow, wrist)
        // Light smoothing so one jittery frame can't fake a rep.
        val a = smoothedAngle?.let { it + SMOOTHING * (raw - it) } ?: raw
        smoothedAngle = a

        when {
            a >= UP_ANGLE -> {
                if (phase == 2 && now - lastRepAt >= MIN_REP_MS) {
                    reps++
                    lastRepAt = now
                    Log.i(TAG, "rep $reps")
                }
                phase = 1
            }
            a <= DOWN_ANGLE -> if (phase == 1) phase = 2
        }
        return Reading(if (phase == 2 || a <= DOWN_ANGLE) Status.DOWN else Status.UP, reps)
    }

    private data class Arm(val shoulder: PoseLandmark, val elbow: PoseLandmark, val wrist: PoseLandmark, val hip: PoseLandmark?)

    /** The side the camera sees better (push-ups are filmed side-on). */
    private fun bestArm(pose: Pose): Arm? {
        fun side(s: Int, e: Int, w: Int, h: Int): Pair<Arm, Float>? {
            val sh = pose.getPoseLandmark(s) ?: return null
            val el = pose.getPoseLandmark(e) ?: return null
            val wr = pose.getPoseLandmark(w) ?: return null
            val min = minOf(sh.inFrameLikelihood, el.inFrameLikelihood, wr.inFrameLikelihood)
            if (min < ARM_LIKELIHOOD) return null
            val hip = pose.getPoseLandmark(h)?.takeIf { it.inFrameLikelihood >= HIP_LIKELIHOOD }
            return Arm(sh, el, wr, hip) to min
        }
        val left = side(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST, PoseLandmark.LEFT_HIP)
        val right = side(PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST, PoseLandmark.RIGHT_HIP)
        return listOfNotNull(left, right).maxByOrNull { it.second }?.first
    }

    /** Torso (shoulder→hip) is more than 45° away from the direction of gravity. */
    private fun isPlank(shoulder: PoseLandmark, hip: PoseLandmark, gx: Float, gy: Float): Boolean {
        val g = sqrt(gx * gx + gy * gy)
        // Phone lying flat (camera pointing up/down): "down" is not in the image
        // plane, so posture can't be judged — don't block the count.
        if (g < FLAT_GRAVITY) return true
        val tx = hip.position.x - shoulder.position.x
        val ty = hip.position.y - shoulder.position.y
        val t = sqrt(tx * tx + ty * ty)
        if (t < 1f) return true
        // Image "down" = (-gx, gy) in upright image coordinates. The absolute value
        // makes the test immune to the front camera's mirroring.
        val along = abs((tx * -gx + ty * gy) / (t * g))
        return along < PLANK_MAX_COS
    }

    private fun angle(a: PoseLandmark, b: PoseLandmark, c: PoseLandmark): Double {
        val d = Math.toDegrees(
            (atan2(c.position.y - b.position.y, c.position.x - b.position.x) -
                atan2(a.position.y - b.position.y, a.position.x - b.position.x)).toDouble(),
        )
        val r = abs(d)
        return if (r > 180) 360 - r else r
    }

    companion object {
        private const val TAG = "RevloPushup"
        /** Elbow angle above this = arms straight. */
        private const val UP_ANGLE = 150.0
        /** Elbow angle below this = properly lowered. */
        private const val DOWN_ANGLE = 105.0
        private const val SMOOTHING = 0.5
        private const val MIN_REP_MS = 500L
        private const val LOST_RESET_MS = 2000L
        private const val ARM_LIKELIHOOD = 0.5f
        private const val HIP_LIKELIHOOD = 0.4f
        /** cos(45°): torso must be at least 45° off vertical. */
        private const val PLANK_MAX_COS = 0.71f
        private const val FLAT_GRAVITY = 4f
    }
}

/**
 * Front-camera preview that runs ML Kit pose detection on every frame and hands
 * each [Pose] to [onPose] on the main thread.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun PoseCameraPreview(modifier: Modifier = Modifier, onPose: (Pose) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnPose by rememberUpdatedState(onPose)
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }

    DisposableEffect(lifecycleOwner) {
        val detector = PoseDetection.getClient(
            PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build(),
        )
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        analysis.setAnalyzer(cameraExecutor) { proxy ->
            val media = proxy.image
            if (media == null) {
                proxy.close()
            } else {
                detector.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { latestOnPose(it) }
                    .addOnFailureListener { Log.w("RevloPushup", "pose failed: ${it.message}") }
                    .addOnCompleteListener { proxy.close() }
            }
        }

        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            try {
                provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                provider?.unbindAll()
                provider?.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
            } catch (e: Exception) {
                Log.e("RevloCamera", "pose camera bind failed", e)
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            provider?.unbindAll()
            analysis.clearAnalyzer()
            detector.close()
        }
    }
    AndroidView({ previewView }, modifier)
}
