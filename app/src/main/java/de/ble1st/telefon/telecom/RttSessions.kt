package de.ble1st.telefon.telecom

import android.telecom.Call
import de.ble1st.telefon.log.TLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/**
 * RTT (Text in Echtzeit, `Call.RttCall`) – Minimalumsetzung: empfangener Text läuft Zeichen für
 * Zeichen ein, eigener Text wird zeilenweise gesendet. Pro Anruf liest ein eigener Thread, weil
 * `RttCall.read()` blockiert. Der Text ist Gesprächsinhalt: ins Log gehen nur Längen, nie Zeichen.
 */
object RttSessions {
    private const val TAG = "Rtt"
    /** Obergrenze des Verlaufs je Anruf – ältere Zeilen fallen weg. */
    private const val MAX_TRANSCRIPT_CHARS = 20_000
    const val MAX_SEND_CHARS = 500

    data class Line(val fromMe: Boolean, val text: String)

    data class Session(
        val active: Boolean = false,
        val lines: List<Line> = emptyList(),
        /** Gegenseite bittet um RTT; id für `respondToRttRequest`. */
        val pendingRequestId: Int? = null,
        val failed: Boolean = false,
    )

    private val _sessions = MutableStateFlow<Map<String, Session>>(emptyMap())
    val sessions: StateFlow<Map<String, Session>> = _sessions.asStateFlow()

    private val readers = ConcurrentHashMap<String, Thread>()
    private val rttCalls = ConcurrentHashMap<String, Call.RttCall>()

    fun start(id: String, rtt: Call.RttCall) {
        if (rttCalls[id] === rtt && readers[id]?.isAlive == true) return
        stopReader(id)
        rttCalls[id] = rtt
        edit(id) { it.copy(active = true, failed = false, pendingRequestId = null) }
        val reader = Thread({ readLoop(id, rtt) }, "rtt-$id").apply { isDaemon = true }
        readers[id] = reader
        reader.start()
        TLog.i(TAG, "id=$id RTT aktiv, Modus=${rtt.rttAudioMode}")
    }

    fun stop(id: String) {
        stopReader(id)
        edit(id) { it.copy(active = false) }
        TLog.i(TAG, "id=$id RTT beendet")
    }

    fun request(id: String, requestId: Int) {
        edit(id) { it.copy(pendingRequestId = requestId) }
        TLog.i(TAG, "id=$id Gegenseite bittet um RTT (Anfrage $requestId)")
    }

    fun clearRequest(id: String) = edit(id) { it.copy(pendingRequestId = null) }

    fun failed(id: String, reason: Int) {
        edit(id) { it.copy(failed = true) }
        TLog.w(TAG, "id=$id RTT-Aufbau fehlgeschlagen, Grund=$reason")
    }

    fun remove(id: String) {
        stopReader(id)
        _sessions.update { it - id }
    }

    /** Zeile senden (auf eigenem Thread – `write` schreibt in eine Pipe und kann blockieren). */
    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun send(id: String, text: String) {
        val clean = text.filter { !it.isISOControl() }.take(MAX_SEND_CHARS)
        if (clean.isBlank()) return
        val rtt = rttCalls[id] ?: return TLog.w(TAG, "id=$id Senden ohne RTT-Sitzung ignoriert")
        appendLine(id, Line(fromMe = true, text = clean))
        Thread({
            try {
                rtt.write(clean + "\n")
                TLog.d(TAG, "id=$id ${clean.length} Zeichen gesendet")
            } catch (t: Throwable) {
                TLog.e(TAG, "id=$id Senden fehlgeschlagen", t)
            }
        }, "rtt-send-$id").start()
    }

    private fun readLoop(id: String, rtt: Call.RttCall) {
        var received = 0
        try {
            while (!Thread.currentThread().isInterrupted) {
                val chunk = rtt.read() ?: break
                received += chunk.length
                appendRemote(id, chunk)
            }
        } catch (_: InterruptedException) {
            // beendet über stop()
        } catch (t: Throwable) {
            TLog.w(TAG, "id=$id RTT-Lesen beendet: ${t.javaClass.simpleName}")
        }
        TLog.d(TAG, "id=$id RTT-Leser beendet, $received Zeichen empfangen")
    }

    /** Empfangene Zeichen: Zeilenumbruch beginnt eine neue Zeile, Rückschritt löscht, Steuerzeichen fallen weg. */
    private fun appendRemote(id: String, chunk: String) = edit(id) { s ->
        val lines = s.lines.toMutableList()
        var current = if (lines.lastOrNull()?.fromMe == false) StringBuilder(lines.removeAt(lines.lastIndex).text) else null
        for (c in chunk) {
            when {
                c == '\n' || c == '\r' -> {
                    current?.let { lines += Line(false, it.toString()) }
                    current = StringBuilder()
                }
                c == '\b' -> current?.let { if (it.isNotEmpty()) it.setLength(it.length - 1) }
                c.isISOControl() || Character.getType(c) == Character.FORMAT.toInt() -> Unit
                else -> (current ?: StringBuilder().also { current = it }).append(c)
            }
        }
        current?.let { lines += Line(false, it.toString()) }
        s.copy(lines = trim(lines))
    }

    private fun appendLine(id: String, line: Line) = edit(id) { it.copy(lines = trim(it.lines + line)) }

    private fun trim(lines: List<Line>): List<Line> {
        var total = lines.sumOf { it.text.length }
        if (total <= MAX_TRANSCRIPT_CHARS) return lines
        val out = ArrayDeque(lines)
        while (total > MAX_TRANSCRIPT_CHARS && out.size > 1) total -= out.removeFirst().text.length
        return out.toList()
    }

    private fun stopReader(id: String) {
        rttCalls.remove(id)
        readers.remove(id)?.interrupt()
    }

    private inline fun edit(id: String, crossinline f: (Session) -> Session) =
        _sessions.update { map -> map + (id to f(map[id] ?: Session())) }
}
