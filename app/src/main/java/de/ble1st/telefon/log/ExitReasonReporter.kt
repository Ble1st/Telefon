package de.ble1st.telefon.log

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Berichtet, wie vorherige Prozesse der App endeten (Absturz, ANR, vom System beendet …). Für die
 * Telefon-App besonders wichtig: Telecom bindet den InCallService bei jedem Anruf und löst ihn danach
 * wieder – ein Prozessende mitten im Anruf muss im nächsten Log erkennbar sein. Traces landen neben
 * den Logs und damit in jedem Export.
 */
object ExitReasonReporter {
    private const val TAG = "exit"
    private const val KEY_LAST_REPORTED = "last_exit_timestamp"
    private const val MAX_TEXT_TRACE_LINES = 400

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun report(context: Context, logDir: File, prefs: SharedPreferences) {
        try {
            reportExits(context, logDir, prefs)
        } catch (t: Throwable) {
            TLog.e(TAG, "Auslesen der vorherigen Prozess-Enden fehlgeschlagen", t)
        }
    }

    private fun reportExits(context: Context, logDir: File, prefs: SharedPreferences) {
        val am = context.getSystemService(ActivityManager::class.java)
        val infos = am.getHistoricalProcessExitReasons(context.packageName, 0, 10)
        val lastReported = prefs.getLong(KEY_LAST_REPORTED, 0L)
        val fresh = infos.filter { it.timestamp > lastReported }.sortedBy { it.timestamp }
        TLog.i(TAG, "Vorherige Prozess-Enden: ${infos.size} bekannt, ${fresh.size} neu seit letztem Bericht")

        for (info in fresh) {
            val serious = info.reason in setOf(
                ApplicationExitInfo.REASON_CRASH,
                ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.REASON_ANR,
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
                ApplicationExitInfo.REASON_LOW_MEMORY,
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
            )
            TLog.log(
                if (serious) LogLevel.WARN else LogLevel.INFO, TAG,
                "Prozessende ${date(info.timestamp)}: ${reasonName(info.reason)} (Code ${info.reason}), status=${info.status}, " +
                    "Beschreibung=${info.description}\n" +
                    "pid=${info.pid} prozess=${info.processName} wichtigkeit=${info.importance} pss=${info.pss} kB rss=${info.rss} kB",
            )
            saveTrace(info, logDir)
        }
        fresh.maxOfOrNull { it.timestamp }?.let { prefs.edit { putLong(KEY_LAST_REPORTED, it) } }
    }

    private fun saveTrace(info: ApplicationExitInfo, logDir: File) {
        val stream = try {
            info.traceInputStream
        } catch (t: Throwable) {
            TLog.w(TAG, "Trace für pid ${info.pid} nicht lesbar", t)
            null
        } ?: return
        val native = info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(info.timestamp))
        val file = File(logDir, "exit-${reasonName(info.reason).lowercase()}-$stamp.${if (native) "tombstone.pb" else "txt"}")
        stream.use { input -> file.outputStream().use { input.copyTo(it) } }
        TLog.w(TAG, "Trace des vorherigen Prozesses gesichert: ${file.name} (${file.length()} Bytes)${if (native) " – Protobuf-Tombstone, liegt dem Log-Export bei" else ""}")
        if (!native) {
            val lines = file.readLines()
            TLog.w(TAG, "Trace-Inhalt (${lines.size} Zeilen, max. $MAX_TEXT_TRACE_LINES):\n" + lines.take(MAX_TEXT_TRACE_LINES).joinToString("\n"))
        }
    }

    private fun date(millis: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(millis))

    private fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        ApplicationExitInfo.REASON_FREEZER -> "FREEZER"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "PACKAGE_STATE_CHANGE"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "PACKAGE_UPDATED"
        else -> "UNKNOWN"
    }
}
