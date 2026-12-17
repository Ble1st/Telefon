package de.ble1st.telefon.calllog

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import de.ble1st.telefon.contacts.ContactNameCache
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Zugriff auf die System-Anrufliste (`CallLog.Calls`). Alle Abfragen blockieren – nur auf IO.
 * Ins Log gehen Anzahlen und Laufzeiten, nie Nummern oder Namen.
 */
object CallLogRepository {
    private const val TAG = "CallLog"

    private val PROJECTION = arrayOf(
        CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.NUMBER_PRESENTATION, CallLog.Calls.CACHED_NAME,
        CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE, CallLog.Calls.NEW,
        CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME, CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.FEATURES,
        CallLog.Calls.IS_BUSINESS_CALL, CallLog.Calls.ASSERTED_DISPLAY_NAME,
        CallLog.Calls.CACHED_PHOTO_URI, CallLog.Calls.CACHED_LOOKUP_URI,
    )

    fun canRead(context: Context) = granted(context, Manifest.permission.READ_CALL_LOG)
    fun canWrite(context: Context) = granted(context, Manifest.permission.WRITE_CALL_LOG)

    /** Die neuesten [limit] Einträge, optional nur einer Art; Namen ohne Cache-Eintrag werden nachgeschlagen. */
    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun load(context: Context, limit: Int, onlyType: CallType? = null): List<CallLogEntry> {
        if (!canRead(context)) return emptyList()
        val started = System.nanoTime()
        val uri = CallLog.Calls.CONTENT_URI.buildUpon().appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, limit.toString()).build()
        val (selection, args) = when (onlyType) {
            null -> null to null
            else -> "${CallLog.Calls.TYPE} = ?" to arrayOf(typeValue(onlyType).toString())
        }
        val entries = try {
            context.contentResolver.query(uri, PROJECTION, selection, args, CallLog.Calls.DEFAULT_SORT_ORDER)?.use(::readAll).orEmpty()
        } catch (t: Throwable) {
            TLog.e(TAG, "Anrufliste nicht lesbar", t)
            emptyList()
        }
        val named = ContactNameCache.fill(context, entries)
        TLog.d(TAG, "${named.size} Einträge geladen (Limit $limit, Filter ${onlyType ?: "alle"}) in ${(System.nanoTime() - started) / 1_000_000} ms")
        return named
    }

    /** Neue verpasste Anrufe (noch nicht angesehen) – Grundlage der eigenen Benachrichtigung. */
    fun loadNewMissed(context: Context): List<CallLogEntry> {
        if (!canRead(context)) return emptyList()
        return try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, PROJECTION,
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.NEW} = 1",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
                CallLog.Calls.DEFAULT_SORT_ORDER,
            )?.use(::readAll).orEmpty().let { ContactNameCache.fill(context, it) }
        } catch (t: Throwable) {
            TLog.e(TAG, "Verpasste Anrufe nicht lesbar", t)
            emptyList()
        }
    }

    /** Verpasste Anrufe als gesehen markieren (NEW=0, IS_READ=1) – beim Öffnen der Anrufliste. */
    fun markMissedRead(context: Context) {
        if (!canWrite(context)) {
            TLog.w(TAG, "WRITE_CALL_LOG fehlt – verpasste Anrufe bleiben neu")
            return
        }
        try {
            val values = ContentValues().apply {
                put(CallLog.Calls.NEW, 0)
                put(CallLog.Calls.IS_READ, 1)
            }
            val n = context.contentResolver.update(
                CallLog.Calls.CONTENT_URI, values,
                "${CallLog.Calls.TYPE} = ? AND (${CallLog.Calls.NEW} = 1 OR ${CallLog.Calls.IS_READ} = 0)",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
            )
            if (n > 0) TLog.i(TAG, "$n verpasste(n) Anruf(e) als gesehen markiert")
        } catch (t: Throwable) {
            TLog.e(TAG, "Markieren als gesehen fehlgeschlagen", t)
        }
        cancelSystemMissedNotification(context)
    }

    fun delete(context: Context, ids: List<Long>): Int {
        if (ids.isEmpty() || !canWrite(context)) return 0
        return try {
            val placeholders = ids.joinToString(",") { "?" }
            context.contentResolver.delete(CallLog.Calls.CONTENT_URI, "${CallLog.Calls._ID} IN ($placeholders)", ids.map(Long::toString).toTypedArray())
                .also { TLog.i(TAG, "$it Eintrag/Einträge gelöscht") }
        } catch (t: Throwable) {
            TLog.e(TAG, "Löschen fehlgeschlagen", t)
            0
        }
    }

    fun deleteAll(context: Context): Int {
        if (!canWrite(context)) return 0
        return try {
            context.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null).also { TLog.i(TAG, "Anrufliste geleert: $it Einträge") }
        } catch (t: Throwable) {
            TLog.e(TAG, "Leeren fehlgeschlagen", t)
            0
        }
    }

    /** Änderungen der Anrufliste (neuer Anruf, gelöscht, markiert) als Flow; sendet sofort einmal. */
    fun changes(context: Context): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        trySend(Unit)
        runCatching { context.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer) }
            .onFailure { TLog.w(TAG, "ContentObserver nicht registrierbar", it) }
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }

    /** SIM des Eintrags als Handle, falls noch gesetzt – für den Rückruf über dieselbe SIM. */
    fun accountHandle(entry: CallLogEntry): PhoneAccountHandle? {
        val component = entry.accountComponent?.let(ComponentName::unflattenFromString) ?: return null
        val id = entry.accountId ?: return null
        return PhoneAccountHandle(component, id)
    }

    @SuppressLint("MissingPermission") // Standard-Dialer darf das; SecurityException wird gefangen
    fun cancelSystemMissedNotification(context: Context) {
        runCatching { context.getSystemService(TelecomManager::class.java).cancelMissedCallsNotification() }
            .onFailure { TLog.w(TAG, "cancelMissedCallsNotification fehlgeschlagen", it) }
    }

    private fun readAll(c: Cursor): List<CallLogEntry> = buildList {
        while (c.moveToNext()) {
            val presentation = c.getInt(2)
            val rawNumber = c.getString(1)
            val number = if (presentation == CallLog.Calls.PRESENTATION_ALLOWED) CallerTextSanitizer.sanitizeNumber(rawNumber) else ""
            val isBusiness = c.getInt(11) == 1
            val cached = c.getString(3)?.let { CallerTextSanitizer.sanitizeName(it).text }?.ifEmpty { null }
            val asserted = if (isBusiness) c.getString(12)?.let { CallerTextSanitizer.sanitizeName(it).text }?.ifEmpty { null } else null
            add(
                CallLogEntry(
                    id = c.getLong(0),
                    number = number,
                    presentation = presentation,
                    name = cached ?: asserted,
                    date = c.getLong(4),
                    durationSec = c.getLong(5),
                    type = CallType.fromCallLog(c.getInt(6)),
                    isNew = c.getInt(7) == 1,
                    accountComponent = c.getString(8),
                    accountId = c.getString(9),
                    features = c.getInt(10),
                    isBusiness = isBusiness && cached == null && asserted != null,
                    photoUri = c.getString(13),
                    lookupUri = c.getString(14),
                ),
            )
        }
    }

    private fun typeValue(type: CallType): Int = when (type) {
        CallType.INCOMING -> CallLog.Calls.INCOMING_TYPE
        CallType.OUTGOING -> CallLog.Calls.OUTGOING_TYPE
        CallType.MISSED -> CallLog.Calls.MISSED_TYPE
        CallType.VOICEMAIL -> CallLog.Calls.VOICEMAIL_TYPE
        CallType.REJECTED -> CallLog.Calls.REJECTED_TYPE
        CallType.BLOCKED -> CallLog.Calls.BLOCKED_TYPE
        CallType.ANSWERED_EXTERNALLY -> CallLog.Calls.ANSWERED_EXTERNALLY_TYPE
        CallType.UNKNOWN -> -1
    }

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
