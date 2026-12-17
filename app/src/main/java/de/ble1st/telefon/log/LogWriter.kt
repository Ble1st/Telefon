package de.ble1st.telefon.log

import android.os.SystemClock
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Schreibt die Session-Datei auf einem eigenen Thread. Die Callbacks des InCallService laufen auf
 * dem Main-Thread; synchrones Schreiben dort würde jeden Anruf-Zustandswechsel mit Platten-I/O
 * belasten. Zeilen werden beim Aufruf formatiert (Zeitstempel = Zeitpunkt des Ereignisses) und in
 * eine Queue gestellt; [flush] wartet, bis die Queue leer und die Datei per fsync gesichert ist
 * (Absturz-Handler, onStop, Log-Export).
 *
 * Format pro Zeile (wie Silberling, damit [LogLineParser] und Werkzeuge der Suite passen):
 * `yyyy-MM-dd HH:mm:ss.SSS +sssssss.uuuuuu L    tid thread           tag                  | Text`
 *
 * Rotation: ab [PART_MAX_BYTES] geht es in `session-<ts>-partN.log` weiter.
 */
class LogWriter(private val dir: File, private val sessionId: String) {
    private val startMillis = SystemClock.elapsedRealtime()
    private val clock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val queue = LinkedBlockingQueue<Entry>()
    private val barrierSeq = AtomicLong(0)

    /** Höchste Barriere, bis zu der alles geschrieben und per fsync gesichert ist. */
    private var syncedSeq = 0L
    private val lock = ReentrantLock()
    private val synced = lock.newCondition()

    @Volatile
    var currentFile: File = partFile(1)
        private set
    private var part = 1
    private var out = FileOutputStream(currentFile, true)
    private var bytesInPart = currentFile.length()

    private sealed interface Entry {
        class Line(val bytes: ByteArray, val sync: Boolean) : Entry
        class Barrier(val seq: Long) : Entry
    }

    private val thread = Thread({ loop() }, "log-writer").apply {
        isDaemon = true
        start()
    }

    fun write(level: LogLevel, tag: String, threadName: String, tid: Int, message: String) {
        val mono = (SystemClock.elapsedRealtime() - startMillis) / 1000.0
        val stamp = synchronized(clock) { clock.format(Date()) }
        val prefix = String.format(
            Locale.US, "%s +%013.6f %c %6d %-16s %-20s",
            stamp, mono, level.letter, tid, sanitize(threadName), sanitize(tag),
        )
        val block = message.split('\n').joinToString("") { "$prefix | ${it.trimEnd('\r')}\n" }
        queue.put(Entry.Line(block.toByteArray(Charsets.UTF_8), sync = level >= LogLevel.WARN))
    }

    /** Wartet höchstens [timeoutMs], bis alles bis zu diesem Aufruf Eingereihte auf der Platte ist. */
    fun flush(timeoutMs: Long = 2_000) {
        if (Thread.currentThread() === thread) return
        // Die Queue ist FIFO: Ist die Barriere verarbeitet, sind alle Zeilen davor geschrieben.
        val target = barrierSeq.incrementAndGet()
        queue.put(Entry.Barrier(target))
        var leftNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        lock.withLock {
            while (syncedSeq < target) {
                if (leftNanos <= 0) return
                leftNanos = synced.awaitNanos(leftNanos)
            }
        }
    }

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    private fun loop() {
        while (true) {
            val entry = queue.poll(1, TimeUnit.SECONDS) ?: continue
            try {
                when (entry) {
                    is Entry.Line -> {
                        rotateIfNeeded(entry.bytes.size)
                        out.write(entry.bytes)
                        bytesInPart += entry.bytes.size
                        if (entry.sync) out.fd.sync()
                    }
                    is Entry.Barrier -> {
                        out.fd.sync()
                        markSynced(entry.seq)
                    }
                }
            } catch (t: Throwable) {
                android.util.Log.e(TLog.LOGCAT_PREFIX + "LogWriter", "Schreiben fehlgeschlagen", t)
                // Eine Barriere trotzdem freigeben, sonst hängt flush() bis zum Timeout.
                if (entry is Entry.Barrier) markSynced(entry.seq)
            }
        }
    }

    private fun markSynced(seq: Long) = lock.withLock {
        if (seq > syncedSeq) syncedSeq = seq
        synced.signalAll()
    }

    private fun rotateIfNeeded(incoming: Int) {
        if (bytesInPart + incoming <= PART_MAX_BYTES) return
        out.fd.sync()
        out.close()
        part++
        currentFile = partFile(part)
        out = FileOutputStream(currentFile, true)
        bytesInPart = 0
        val note = "===== Fortsetzung von Teil ${part - 1} (Rotation bei ${PART_MAX_BYTES / 1_048_576} MiB) =====\n"
        out.write(note.toByteArray())
        bytesInPart += note.length
    }

    private fun partFile(n: Int) = File(dir, if (n == 1) "session-$sessionId.log" else "session-$sessionId-part$n.log")

    private fun sanitize(value: String): String =
        if (value.isEmpty()) "-" else value.map { if (it.isWhitespace() || it == '|') '_' else it }.joinToString("")

    companion object {
        const val PART_MAX_BYTES = 8L * 1024 * 1024
    }
}
