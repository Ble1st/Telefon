package de.ble1st.telefon.contacts

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import de.ble1st.telefon.calllog.CallLogEntry
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer
import java.util.concurrent.ConcurrentHashMap

/**
 * Namen für Anruflisten-Einträge ohne `CACHED_NAME` (z. B. Kontakt erst nach dem Anruf angelegt)
 * per `PhoneLookup` nachschlagen. Ergebnisse – auch „kein Kontakt“ – bleiben bis zur nächsten
 * Kontaktänderung im Speicher; [invalidate] leert den Cache.
 */
object ContactNameCache {
    private const val TAG = "NameCache"
    private const val MAX_LOOKUPS_PER_LOAD = 300

    data class Hit(val name: String, val photoUri: String?, val lookupUri: String?)

    private val cache = ConcurrentHashMap<String, Hit>()
    private val misses = ConcurrentHashMap.newKeySet<String>()

    fun invalidate() {
        cache.clear()
        misses.clear()
    }

    /** Blockierend (IO). Liefert die Einträge mit ergänzten Namen/Fotos zurück. */
    fun fill(context: Context, entries: List<CallLogEntry>): List<CallLogEntry> {
        if (!ContactLookup.canRead(context)) return entries
        var lookups = 0
        val result = entries.map { e ->
            if (e.name != null || e.number.isEmpty()) return@map e
            val hit = cache[e.number] ?: if (e.number in misses || lookups >= MAX_LOOKUPS_PER_LOAD) null else {
                lookups++
                lookup(context, e.number).also { if (it == null) misses += e.number else cache[e.number] = it }
            }
            if (hit == null) e else e.copy(name = hit.name, photoUri = e.photoUri ?: hit.photoUri, lookupUri = e.lookupUri ?: hit.lookupUri)
        }
        if (lookups > 0) TLog.d(TAG, "$lookups Nummer(n) nachgeschlagen, Cache: ${cache.size} Treffer, ${misses.size} ohne Kontakt")
        return result
    }

    /**
     * Für den Anruf-Filter: Ist [number] ein Kontakt? `null`, wenn das nicht prüfbar ist (keine
     * Berechtigung, Abfrage wirft) – dann greift die Regel „unbekannt“ nicht. Blockierend (IO).
     */
    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun isContact(context: Context, number: String): Boolean? {
        if (number.isEmpty() || !ContactLookup.canRead(context)) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return try {
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.CONTACT_ID), null, null, null)
                ?.use { it.moveToFirst() }
        } catch (t: Throwable) {
            TLog.w(TAG, "PhoneLookup für Filter fehlgeschlagen", t)
            null
        }
    }

    fun lookup(context: Context, number: String): Hit? {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI,
                    ContactsContract.PhoneLookup.CONTACT_ID, ContactsContract.PhoneLookup.LOOKUP_KEY,
                ),
                null, null, null,
            )?.use { c ->
                if (!c.moveToFirst()) return null
                val name = CallerTextSanitizer.sanitizeName(c.getString(0).orEmpty()).text.ifEmpty { return null }
                val lookupUri = c.getString(3)?.let { ContactsContract.Contacts.getLookupUri(c.getLong(2), it)?.toString() }
                Hit(name, c.getString(1), lookupUri)
            }
        } catch (t: Throwable) {
            TLog.w(TAG, "PhoneLookup fehlgeschlagen", t)
            null
        }
    }
}
