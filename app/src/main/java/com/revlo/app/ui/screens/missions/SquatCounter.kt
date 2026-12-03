package com.revlo.app.ui.screens.missions

import android.util.Log
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Counts squats live from body pose (ML Kit, on-device).
 *
 * One rep = legs straight (UP) → knees bent, thighs near parallel (DOWN) → legs
 * straight again. Reps only count while the torso is upright — measured against
 * real gravity — so lying down and bending the knees does not count.
 */
class SquatCounter : PoseRepCounter {
    override var reps = 0
        private set

    /** 0 = waiting for legs straight, 1 = up seen, 2 = went down (next up completes a rep). */
    private var phase = 0
    private var smoothedAngle: Double? = null
    private var lastSeenAt = 0L
    private var lastRepAt = 0L

    override fun update(pose: Pose, gx: Float, gy: Float, now: Long): PushupCounter.Reading {
        val leg = bestLeg(pose)
        if (leg == null) {
            if (now - lastSeenAt > LOST_RESET_MS) { phase = 0; smoothedAngle = null }
            return PushupCounter.Reading(PushupCounter.Status.NO_BODY, reps)
        }
        lastSeenAt = now
        val (shoulder, hip, knee, ankle) = leg

        if (shoulder != null && !isUpright(shoulder, hip, gx, gy)) {
            phase = 0
            smoothedAngle = null
            return PushupCounter.Reading(PushupCounter.Status.NOT_PLANK, reps)
        }

        val raw = angle(hip, knee, ankle)
        val a = smoothedAngle?.let { it + SMOOTHING * (raw - it) } ?: raw
        smoothedAngle = a

        when {
            a >= UP_ANGLE -> {
                if (phase == 2 && now - lastRepAt >= MIN_REP_MS) {
                    reps++
                    lastRepAt = now
                    Log.i(TAG, "squat $reps")
                }
                phase = 1
            }
            a <= DOWN_ANGLE -> if (phase == 1) phase = 2
        }
        val status = if (phase == 2 || a <= DOWN_ANGLE) PushupCounter.Status.DOWN else PushupCounter.Status.UP
        return PushupCounter.Reading(status, reps)
    }

    private data class Leg(val shoulder: PoseLandmark?, val hip: PoseLandmark, val knee: PoseLandmark, val ankle: PoseLandmark)

    private fun bestLeg(pose: Pose): Leg? {
        fun side(s: Int, h: Int, k: Int, a: Int): Pair<Leg, Float>? {
            val hip = pose.getPoseLandmark(h) ?: return null
            val knee = pose.getPoseLandmark(k) ?: return null
            val ankle = pose.getPoseLandmark(a) ?: return null
            val min = minOf(hip.inFrameLikelihood, knee.inFrameLikelihood, ankle.inFrameLikelihood)
            if (min < LEG_LIKELIHOOD) return null
            val shoulder = pose.getPoseLandmark(s)?.takeIf { it.inFrameLikelihood >= SHOULDER_LIKELIHOOD }
            return Leg(shoulder, hip, knee, ankle) to min
        }
        val left = side(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE)
        val right = side(PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE)
        return listOfNotNull(left, right).maxByOrNull { it.second }?.first
    }

    /** Torso (shoulder→hip) within 50° of the direction of gravity. */
    private fun isUpright(shoulder: PoseLandmark, hip: PoseLandmark, gx: Float, gy: Float): Boolean {
        val g = sqrt(gx * gx + gy * gy)
        if (g < FLAT_GRAVITY) return true
        val tx = hip.position.x - shoulder.position.x
        val ty = hip.position.y - shoulder.position.y
        val t = sqrt(tx * tx + ty * ty)
        if (t < 1f) return true
        val along = abs((tx * -gx + ty * gy) / (t * g))
        return along > UPRIGHT_MIN_COS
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
        private const val TAG = "RevloSquat"
        /** Knee angle above this = standing. */
        private const val UP_ANGLE = 155.0
        /** Knee angle below this = proper squat depth (thighs near parallel). */
        private const val DOWN_ANGLE = 110.0
        private const val SMOOTHING = 0.5
        private const val MIN_REP_MS = 600L
        private const val LOST_RESET_MS = 2000L
        private const val LEG_LIKELIHOOD = 0.5f
        private const val SHOULDER_LIKELIHOOD = 0.4f
        /** cos(50°): torso must be within 50° of vertical. */
        private const val UPRIGHT_MIN_COS = 0.64f
        private const val FLAT_GRAVITY = 4f
    }
}
