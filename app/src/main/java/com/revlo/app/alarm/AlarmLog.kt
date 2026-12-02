package com.revlo.app.alarm

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small on-device log of alarm events (scheduled / received / ringing / lost).
 *
 * Some OEMs (Vivo) drop everything below error level from logcat, so this file
 * is the only reliable record of what happened to an alarm. Kept tiny: the last
 * ~300 lines in the app's private files dir (`files/alarm_log.txt`).
 */
object AlarmLog {
    private const val FILE = "alarm_log.txt"
    private const val MAX_BYTES = 40_000L
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun add(context: Context, message: String) {
        Log.i("RevloAlarmLog", message)
        runCatching {
            val file = File(context.filesDir, FILE)
            if (file.length() > MAX_BYTES) {
                // Keep the newer half.
                val lines = file.readLines()
                file.writeText(lines.drop(lines.size / 2).joinToString("\n", postfix = "\n"))
            }
            file.appendText("${stamp.format(Date())}  $message\n")
        }
    }

    fun read(context: Context, lastLines: Int = 60): List<String> = runCatching {
        File(context.filesDir, FILE).readLines().takeLast(lastLines)
    }.getOrDefault(emptyList())
}
