package com.revlo.app.data

import androidx.annotation.RawRes
import com.revlo.app.R

/** The dismissal mission. `key` matches the strings the Expo app stored/synced. */
enum class Mission(val key: String, val label: String, val copy: String) {
    PUSHUP("pushup", "Push-ups", "Camera counts each rep live. Works offline."),
    SQUAT("squat", "Squats", "Camera counts each squat live. Works offline."),
    WALK("walk", "Walk", "Take steps to dismiss."),
    SCAN("scan", "Object scan", "Photograph something to dismiss."),
    SEARCH("search", "Item search", "Look something up to dismiss."),
    MATH("math", "Math", "Solve sums to dismiss. No camera, works offline.");

    companion object {
        fun from(key: String?): Mission = entries.firstOrNull { it.key == key } ?: PUSHUP
    }
}

/** How hard the mission is — sets the rep/step goal. */
enum class Difficulty(
    val key: String,
    val label: String,
    val pushups: Int,
    val steps: Int,
    val squats: Int,
    /** Math problems to solve. */
    val sums: Int,
) {
    EASY("easy", "Easy", 5, 20, 10, 3),
    MEDIUM("medium", "Medium", 10, 40, 15, 4),
    HARD("hard", "Hard", 20, 80, 25, 5);

    companion object {
        fun from(key: String?): Difficulty = entries.firstOrNull { it.key == key } ?: MEDIUM
    }
}

/** Bundled alarm tones (res/raw). */
enum class AlarmSound(val key: String, val label: String, val group: String, @RawRes val res: Int) {
    DEFAULT("default", "Default", "Default", R.raw.alarm),
    BIRDS("birds", "Birds", "Peaceful", R.raw.birds),
    PEACEFUL("peaceful", "Peaceful", "Peaceful", R.raw.peaceful),
    PIANO("piano", "Piano", "Peaceful", R.raw.piano);

    companion object {
        fun from(key: String?): AlarmSound = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * One alarm. `days` uses 0 = Sunday … 6 = Saturday (same as the Expo app);
 * empty means a one-time alarm.
 */
data class Alarm(
    val id: String,
    val hour: Int,
    val minute: Int,
    val days: Set<Int>,
    val enabled: Boolean,
    val label: String,
    val mission: Mission,
    val difficulty: Difficulty,
    val sound: AlarmSound,
    /** Minutes; 0 disables snoozing. Kept for data compatibility. */
    val snoozeMinutes: Int,
    val vibrate: Boolean,
    val createdAt: Long,
)

/** The editable part of an alarm (what the edit screen works on). */
data class AlarmDraft(
    val hour: Int = 6,
    val minute: Int = 0,
    val days: Set<Int> = setOf(1, 2, 3, 4, 5),
    val enabled: Boolean = true,
    val label: String = "Wake up",
    val mission: Mission = Mission.PUSHUP,
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val sound: AlarmSound = AlarmSound.DEFAULT,
    val snoozeMinutes: Int = 5,
    val vibrate: Boolean = true,
)

fun Alarm.toDraft() = AlarmDraft(hour, minute, days, enabled, label, mission, difficulty, sound, snoozeMinutes, vibrate)

data class Fact(val label: String, val value: String)

data class PushupSession(val id: Long, val date: Long, val reps: Int, val durationSec: Int, val formScore: Int?)
data class WalkSession(val id: Long, val date: Long, val steps: Int, val distanceKm: Double, val durationSec: Int, val calories: Int)
data class ScanResult(val id: Long, val date: Long, val imageUri: String?, val title: String, val detail: String, val facts: List<Fact>)
data class SearchResult(val id: Long, val date: Long, val query: String, val title: String, val detail: String, val facts: List<Fact>)

data class DismissRecord(
    val alarmId: String,
    val date: Long,
    val mission: String,
    /** Reps, steps, or 1 for the single-shot missions. */
    val score: Int,
    /** Seconds from the mission opening to it being completed. */
    val secondsToDismiss: Int,
)
