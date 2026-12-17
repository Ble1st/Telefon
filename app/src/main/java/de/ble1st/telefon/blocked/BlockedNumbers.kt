package de.ble1st.telefon.blocked

import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.BlockedNumberContract
import de.ble1st.telefon.log.Redact
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Sperrliste des Systems (`BlockedNumberContract`). Nur die Standard-Telefon-App (und die
 * SMS-App) darf sie lesen und schreiben; gesperrte Anrufe weist Telecom selbst ab, bevor unser
 * Filter gefragt wird. Notrufnummern lassen sich nicht sperren – das prüfen wir zusätzlich vorab,
 * und nach einem Notruf hebt das System die Sperre ohnehin vorübergehend auf.
 * Alle Aufrufe blockieren – nur auf IO. Ins Log gehen nur geschwärzte Nummern.
 */
object BlockedNumbers {
    private const val TAG = "Blocked"

    data class Entry(val id: Long, val number: String, val e164: String?)

    /** Darf dieser Nutzer/diese App überhaupt sperren (Standard-Dialer, Hauptnutzer)? */
    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun canBlock(context: Context): Boolean = try {
        BlockedNumberContract.canCurrentUserBlockNumbers(context)
    } catch (t: Throwable) {
        TLog.w(TAG, "canCurrentUserBlockNumbers fehlgeschlagen", t)
        false
    }

    fun list(context: Context): List<Entry> {
        if (!canBlock(context)) return emptyList()
        return try {
            context.contentResolver.query(
                BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                arrayOf(
                    BlockedNumberContract.BlockedNumbers.COLUMN_ID,
                    BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER,
                    BlockedNumberContract.BlockedNumbers.COLUMN_E164_NUMBER,
                ),
                null, null, BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER,
            )?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val number = CallerTextSanitizer.sanitizeNumber(c.getString(1))
                        if (number.isNotEmpty()) add(Entry(c.getLong(0), number, c.getString(2)?.ifEmpty { null }))
                    }
                }
            }.orEmpty().also { TLog.d(TAG, "${it.size} gesperrte Nummer(n) geladen") }
        } catch (t: Throwable) {
            TLog.e(TAG, "Sperrliste nicht lesbar", t)
            emptyList()
        }
    }

    enum class AddResult { ADDED, ALREADY, INVALID, EMERGENCY, FAILED }

    fun add(context: Context, rawNumber: String): AddResult {
        val number = CallerTextSanitizer.sanitizeNumber(rawNumber)
        if (!BlocklistFile.isBlockable(number)) return AddResult.INVALID
        if (de.ble1st.telefon.dial.EmergencyGuard.isEmergency(context, number)) {
            TLog.w(TAG, "Notrufnummer wird nicht gesperrt")
            return AddResult.EMERGENCY
        }
        if (isBlocked(context, number)) return AddResult.ALREADY
        return try {
            val values = ContentValues().apply { put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) }
            val uri = context.contentResolver.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, values)
            if (uri != null) {
                TLog.i(TAG, "Gesperrt: ${Redact.number(number)}")
                AddResult.ADDED
            } else {
                TLog.w(TAG, "Sperren ohne Ergebnis: ${Redact.number(number)}")
                AddResult.FAILED
            }
        } catch (t: Throwable) {
            TLog.e(TAG, "Sperren fehlgeschlagen: ${Redact.number(number)}", t)
            AddResult.FAILED
        }
    }

    /** Entsperrt alle Einträge, die das System für [number] als passend ansieht (auch andere Schreibweisen). */
    fun remove(context: Context, number: String): Boolean = try {
        val n = BlockedNumberContract.unblock(context, number)
        TLog.i(TAG, "Entsperrt: ${Redact.number(number)} ($n Eintrag/Einträge)")
        n > 0
    } catch (t: Throwable) {
        TLog.e(TAG, "Entsperren fehlgeschlagen: ${Redact.number(number)}", t)
        false
    }

    fun isBlocked(context: Context, number: String): Boolean {
        if (number.isEmpty()) return false
        return try {
            BlockedNumberContract.isBlocked(context, number)
        } catch (t: Throwable) {
            TLog.w(TAG, "isBlocked fehlgeschlagen", t)
            false
        }
    }

    /** Import: fügt alle gültigen Nummern hinzu. Liefert (neu, übersprungen). */
    fun addAll(context: Context, numbers: List<String>): Pair<Int, Int> {
        var added = 0
        var skipped = 0
        for (n in numbers) if (add(context, n) == AddResult.ADDED) added++ else skipped++
        TLog.i(TAG, "Import: $added neu, $skipped übersprungen")
        return added to skipped
    }

    /** Änderungen der Sperrliste als Flow; sendet sofort einmal. */
    fun changes(context: Context): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        trySend(Unit)
        runCatching { context.contentResolver.registerContentObserver(BlockedNumberContract.AUTHORITY_URI, true, observer) }
            .onFailure { TLog.w(TAG, "ContentObserver nicht registrierbar", it) }
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }
}
