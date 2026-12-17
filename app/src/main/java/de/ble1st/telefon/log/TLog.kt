package de.ble1st.telefon.log

import android.os.Process

/**
 * App-weiter Logger. Jede Zeile läuft durch [Redact.freeText] (Sicherheitsnetz gegen Rufnummern im
 * Klartext) und landet in der Session-Datei ([LogWriter]). Bis [LogSystem.init] gelaufen ist, gehen
 * Zeilen nur nach logcat.
 *
 * Nach logcat wird zusätzlich nur im Debug-Build gespiegelt ([mirrorToLogcat]): logcat ist zwar
 * nur per adb lesbar, aber es gibt keinen Grund, Anruf-Diagnose im Release dorthin zu schreiben.
 */
object TLog {
    const val LOGCAT_PREFIX = "Tel."

    @Volatile
    internal var minLevel: LogLevel = LogLevel.TRACE

    @Volatile
    internal var writer: LogWriter? = null

    @Volatile
    internal var mirrorToLogcat: Boolean = true

    fun t(tag: String, message: String) = log(LogLevel.TRACE, tag, message)
    fun d(tag: String, message: String) = log(LogLevel.DEBUG, tag, message)
    fun i(tag: String, message: String) = log(LogLevel.INFO, tag, message)
    fun w(tag: String, message: String, error: Throwable? = null) = log(LogLevel.WARN, tag, message, error)
    fun e(tag: String, message: String, error: Throwable? = null) = log(LogLevel.ERROR, tag, message, error)

    fun isEnabled(level: LogLevel): Boolean = level.code >= minLevel.code

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun log(level: LogLevel, tag: String, message: String, error: Throwable? = null) {
        if (!isEnabled(level)) return
        val raw = if (error == null) message else "$message\n${error.stackTraceToString().trimEnd()}"
        val text = try {
            Redact.freeText(raw)
        } catch (t: Throwable) {
            // Lieber eine Zeile verlieren als eine ungeschwärzte schreiben.
            "<Zeile verworfen: Schwärzung fehlgeschlagen (${t.javaClass.simpleName})>"
        }
        val thread = Thread.currentThread().name
        val w = writer
        w?.write(level, tag, thread, Process.myTid(), text)
        if (w == null || mirrorToLogcat) {
            android.util.Log.println(level.logcatPriority, LOGCAT_PREFIX + tag, text)
        }
    }
}
