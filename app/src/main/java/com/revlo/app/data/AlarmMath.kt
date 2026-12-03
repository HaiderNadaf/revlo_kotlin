package com.revlo.app.data

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

data class WeekdayInfo(val value: Int, val short: String, val label: String)

/** 0 = Sunday … 6 = Saturday. */
val WEEKDAYS = listOf(
    WeekdayInfo(0, "S", "Sunday"),
    WeekdayInfo(1, "M", "Monday"),
    WeekdayInfo(2, "T", "Tuesday"),
    WeekdayInfo(3, "W", "Wednesday"),
    WeekdayInfo(4, "T", "Thursday"),
    WeekdayInfo(5, "F", "Friday"),
    WeekdayInfo(6, "S", "Saturday"),
)

/** java.time MONDAY=1 … SUNDAY=7 → our 0 = Sunday … 6 = Saturday. */
fun DayOfWeek.toIndex(): Int = value % 7

fun todayIndex(): Int = LocalDate.now().dayOfWeek.toIndex()

/** The goal the user must hit to dismiss. Search and scan are single-shot. */
fun missionGoal(mission: Mission, difficulty: Difficulty): Int = when (mission) {
    Mission.PUSHUP -> difficulty.pushups
    Mission.SQUAT -> difficulty.squats
    Mission.WALK -> difficulty.steps
    Mission.MATH -> difficulty.sums
    else -> 1
}

fun Alarm.goal(): Int = missionGoal(mission, difficulty)

fun goalLabel(mission: Mission, difficulty: Difficulty): String = when (mission) {
    Mission.PUSHUP -> "${difficulty.pushups} reps"
    Mission.SQUAT -> "${difficulty.squats} squats"
    Mission.WALK -> "${difficulty.steps} steps"
    Mission.MATH -> "${difficulty.sums} sums"
    else -> "one result"
}

data class ClockText(val time: String, val period: String)

fun formatTime(hour: Int, minute: Int): ClockText {
    val period = if (hour < 12) "AM" else "PM"
    val h = if (hour % 12 == 0) 12 else hour % 12
    return ClockText("$h:${minute.toString().padStart(2, '0')}", period)
}

/** "Every day" / "Weekdays" / "Weekends" / "Mon, Wed, Fri" / "Once". */
fun describeDays(days: Set<Int>): String {
    if (days.isEmpty()) return "Once"
    if (days.size == 7) return "Every day"
    val sorted = days.sorted()
    if (sorted == listOf(1, 2, 3, 4, 5)) return "Weekdays"
    if (sorted == listOf(0, 6)) return "Weekends"
    val names = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    return sorted.joinToString(", ") { names[it] }
}

/** Next time this alarm fires, or null when it is off. */
fun Alarm.nextOccurrence(from: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
    if (!enabled) return null
    val base = from.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
    if (days.isEmpty()) return if (base.isAfter(from)) base else base.plusDays(1)
    for (offset in 0..7) {
        val d = base.plusDays(offset.toLong())
        if (d.dayOfWeek.toIndex() in days && d.isAfter(from)) return d
    }
    return null
}

fun LocalDateTime.toEpochMillis(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** "in 8h 20m", "Tomorrow", "Off". */
fun describeUntil(next: LocalDateTime?, from: LocalDateTime = LocalDateTime.now()): String {
    if (next == null) return "Off"
    val minutes = (Duration.between(from, next).seconds / 60.0).roundToInt()
    if (minutes < 1) return "Now"
    if (minutes < 60) return "in ${minutes}m"
    val hours = minutes / 60
    val rem = minutes % 60
    if (hours < 24) return if (rem != 0) "in ${hours}h ${rem}m" else "in ${hours}h"
    val days = (hours / 24.0).roundToInt()
    return if (days == 1) "Tomorrow" else "in $days days"
}

/** Consecutive days ending today (or yesterday) with a completed dismissal. */
fun wakeStreak(dismissals: List<DismissRecord>): Int {
    if (dismissals.isEmpty()) return 0
    val zone = ZoneId.systemDefault()
    val days = dismissals.map { java.time.Instant.ofEpochMilli(it.date).atZone(zone).toLocalDate() }.toSet()
    var cursor = LocalDate.now()
    // Today not being done yet shouldn't break a streak earned yesterday.
    if (cursor !in days) cursor = cursor.minusDays(1)
    var streak = 0
    while (cursor in days) {
        streak++
        cursor = cursor.minusDays(1)
    }
    return streak
}

/** Seconds → "1m 05s" / "48s". */
fun fmtDuration(sec: Int): String {
    if (sec <= 0) return "—"
    val m = sec / 60
    val s = sec % 60
    return if (m > 0) "${m}m ${s.toString().padStart(2, '0')}s" else "${s}s"
}
