package de.ble1st.telefon.log

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import de.ble1st.telefon.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Richtet das Logging für den Prozess ein: Session-Datei, Absturz-Mitschnitt, Kopf, logcat, Aufräumen. */
object LogSystem {
    private const val TAG = "LogSystem"
    private const val PREFS = "logging"
    private const val KEY_LEVEL = "level"

    /** Alte Sitzungen werden gelöscht, sobald das Log-Verzeichnis größer wird (ohne die aktuelle). */
    const val MAX_DIR_BYTES = 64L * 1024 * 1024

    lateinit var logDir: File
        private set
    lateinit var sessionId: String
        private set
    private lateinit var prefs: SharedPreferences

    @Volatile
    var initialized = false
        private set

    fun init(app: Application) {
        logDir = File(app.filesDir, "logs").apply { mkdirs() }
        sessionId = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        TLog.minLevel = LogLevel.fromCode(prefs.getInt(KEY_LEVEL, LogLevel.TRACE.code))
        TLog.mirrorToLogcat = BuildConfig.DEBUG

        pruneOldSessions(keepSession = sessionId)
        TLog.writer = LogWriter(logDir, sessionId)
        initialized = true

        installUncaughtExceptionHandler()
        SessionHeader.log(app)
        ExitReasonReporter.report(app, logDir, prefs)
        LogcatCapture.start(logDir, sessionId)
    }

    private fun installUncaughtExceptionHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                TLog.e(TAG, "UNCAUGHT EXCEPTION in Thread '${thread.name}' – App stürzt ab", error)
                flush()
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
        TLog.d(TAG, "Uncaught-Exception-Handler installiert (vorheriger: ${previous?.javaClass?.name})")
    }

    /**
     * Löscht die ältesten Dateien (Sessions, logcat-Mitschnitte, Traces), bis das Verzeichnis unter
     * [MAX_DIR_BYTES] liegt. Die Logs enthalten zwar keine Klartext-Nummern, aber Anrufzeiten –
     * sie sollen nicht unbegrenzt liegen bleiben.
     */
    private fun pruneOldSessions(keepSession: String) {
        val files = logDir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }.orEmpty()
        var total = files.sumOf { it.length() }
        val deleted = mutableListOf<String>()
        for (file in files) {
            if (total <= MAX_DIR_BYTES) break
            if (keepSession in file.name) continue
            val size = file.length()
            if (file.delete()) {
                total -= size
                deleted += file.name
            }
        }
        // Noch vor dem Writer: die Zeile landet nur in logcat, die Liste steht deshalb auch im Kopf.
        lastPruned = deleted
    }

    @Volatile
    var lastPruned: List<String> = emptyList()
        private set

    fun currentLogFile(): File? = TLog.writer?.currentFile

    fun level(): LogLevel = TLog.minLevel

    fun setLevel(level: LogLevel) {
        prefs.edit { putInt(KEY_LEVEL, level.code) }
        TLog.minLevel = level
        TLog.w(TAG, "Aufzeichnungs-Level auf $level gesetzt")
    }

    fun flush() {
        TLog.writer?.flush()
    }

    fun mark(text: String) {
        // Marker-Text kommt von dir, läuft aber trotzdem durch die Schwärzung in TLog.
        TLog.w("user", "===== USER MARK: ${text.ifBlank { "(ohne Text)" }} =====")
        flush()
    }
}
