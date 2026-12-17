package de.ble1st.telefon.log

import android.os.Process
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

/**
 * Schneidet das logcat des eigenen Prozesses nach `logcat-<session>.log` mit: Framework-Meldungen
 * (android.telecom im App-Prozess, ART, Compose) und alles vor dem Start des [LogWriter]. Eigene
 * `Tel.*`-Zeilen stehen schon in der Session-Datei und werden übersprungen. Jede Zeile läuft durch
 * [Redact.freeText] – auch das Framework darf keine Klartext-Nummer in unsere Logs tragen.
 */
object LogcatCapture {
    private const val TAG = "logcat"
    private const val PART_MAX_BYTES = 8L * 1024 * 1024
    private const val MAX_PARTS = 4

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun start(logDir: File, sessionId: String) {
        thread(name = "logcat-capture", isDaemon = true) {
            val pid = Process.myPid()
            try {
                val process = ProcessBuilder("logcat", "-v", "threadtime", "-v", "year", "--pid=$pid")
                    .redirectErrorStream(true)
                    .start()
                var part = 1
                var file = partFile(logDir, sessionId, part)
                var out = FileOutputStream(file, true)
                var written = 0L
                var skipped = 0L
                TLog.i(TAG, "logcat-Mitschnitt gestartet (pid $pid) → ${file.name}")

                process.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (isOwnLine(line)) {
                            skipped++
                            continue
                        }
                        val bytes = (redactLine(line) + "\n").toByteArray()
                        if (written + bytes.size > PART_MAX_BYTES) {
                            out.close()
                            if (part == MAX_PARTS) {
                                TLog.w(TAG, "logcat-Mitschnitt beendet: Limit von $MAX_PARTS × ${PART_MAX_BYTES / 1_048_576} MiB erreicht ($skipped eigene Zeilen übersprungen)")
                                process.destroy()
                                return@thread
                            }
                            part++
                            file = partFile(logDir, sessionId, part)
                            out = FileOutputStream(file, true)
                            written = 0
                            TLog.i(TAG, "logcat-Mitschnitt fortgesetzt in ${file.name}")
                        }
                        out.write(bytes)
                        written += bytes.size
                    }
                }
                TLog.w(TAG, "logcat-Prozess hat sich beendet (exit=${process.waitFor()})")
            } catch (t: Throwable) {
                TLog.e(TAG, "logcat-Mitschnitt fehlgeschlagen", t)
            }
        }
    }

    private fun partFile(dir: File, session: String, part: Int) =
        File(dir, if (part == 1) "logcat-$session.log" else "logcat-$session-part$part.log")

    /** threadtime: `date time pid tid level tag: message` – das Tag ist das sechste Feld (mit -v year). */
    private fun isOwnLine(line: String): Boolean =
        line.split(' ').filter { it.isNotEmpty() }.getOrNull(5)?.startsWith(TLog.LOGCAT_PREFIX) == true

    /** Nur den Nachrichtenteil schwärzen – Datum, PID und TID im Kopf sähen sonst wie Nummern aus. */
    internal fun redactLine(line: String): String {
        val colon = line.indexOf(": ")
        if (colon < 0) return Redact.freeText(line)
        return line.substring(0, colon + 2) + Redact.freeText(line.substring(colon + 2))
    }
}
