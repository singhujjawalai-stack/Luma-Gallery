package com.ujjaw.lumagallery.util

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps the last crash on disk so a bug can be reported without a PC.
 *
 * Only the stack trace and the time are written, never a photo, a name or a
 * file path list. The file stays in the app's private folder and the user may
 * share it from Settings.
 */
object CrashLog {

    fun file(context: Context): File = File(context.filesDir, "last-crash.txt")

    fun hasCrash(context: Context): Boolean = file(context).exists()

    fun read(context: Context): String = runCatching { file(context).readText() }.getOrDefault("")

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }

    /** Call once from the Application so later crashes are recorded. */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val text = buildString {
                    appendLine("Luma Gallery crash")
                    appendLine(stamp)
                    appendLine("Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                    appendLine(thread.name)
                    appendLine(error.stackTraceToString())
                }
                // Keep one crash only; the newest is the useful one.
                file(app).writeText(text.take(64_000))
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
