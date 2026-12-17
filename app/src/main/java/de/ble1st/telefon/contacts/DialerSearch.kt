package de.ble1st.telefon.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.ContactsContract
import de.ble1st.telefon.dial.T9
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer

/**
 * Datenbasis der T9-Suche auf der Wähltastatur: alle Kontaktnummern plus die Nummern der letzten
 * Anrufe ohne Kontakt. Wird beim Öffnen der Tastatur einmal geladen (blockierend – nur auf IO) und
 * dann im Speicher gefiltert. Ins Log gehen nur Anzahlen.
 */
object DialerSearch {
    private const val TAG = "T9"
    private const val RECENT_LIMIT = 200

    data class Entry(
        val name: String?,
        val number: String,
        val nameWords: List<String>,
        val numberDigits: String,
        val fromContacts: Boolean,
    )

    data class Hit(val entry: Entry, val match: T9.Match)

    fun load(context: Context): List<Entry> {
        val started = System.nanoTime()
        val contacts = if (granted(context, Manifest.permission.READ_CONTACTS)) contacts(context) else emptyList()
        val known = contacts.mapTo(HashSet()) { it.numberDigits }
        val recent = if (granted(context, Manifest.permission.READ_CALL_LOG)) recent(context).filter { it.numberDigits !in known } else emptyList()
        TLog.i(TAG, "Suchbasis geladen: ${contacts.size} Kontaktnummern, ${recent.size} weitere aus der Anrufliste " +
            "in ${(System.nanoTime() - started) / 1_000_000} ms")
        return contacts + recent
    }

    /** Beste Treffer zuerst, gleichwertige in Ladereihenfolge (Kontakte alphabetisch, dann jüngste Anrufe). */
    fun search(entries: List<Entry>, query: String, limit: Int = 30): List<Hit> {
        if (query.isEmpty()) return emptyList()
        return entries.asSequence()
            .map { Hit(it, T9.match(query, it.nameWords, it.numberDigits)) }
            .filter { it.match != T9.Match.NONE }
            .sortedByDescending { it.match.ordinal }
            .take(limit)
            .toList()
    }

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    private fun contacts(context: Context): List<Entry> = try {
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY + " COLLATE LOCALIZED ASC",
        )?.use { c ->
            buildList {
                val seen = HashSet<String>()
                while (c.moveToNext()) {
                    val name = c.getString(0)?.let { CallerTextSanitizer.sanitizeName(it).text }?.ifEmpty { null }
                    val number = CallerTextSanitizer.sanitizeNumber(c.getString(1))
                    if (number.isEmpty() || !seen.add("$name|$number")) continue
                    add(Entry(name, number, name?.let(T9::encodeWords).orEmpty(), T9.digitsOnly(number), fromContacts = true))
                }
            }
        }.orEmpty()
    } catch (t: Throwable) {
        TLog.w(TAG, "Kontakte nicht lesbar", t)
        emptyList()
    }

    private fun recent(context: Context): List<Entry> = try {
        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI.buildUpon().appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, RECENT_LIMIT.toString()).build(),
            arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME),
            null, null,
            CallLog.Calls.DATE + " DESC",
        )?.use { c ->
            buildList {
                val seen = HashSet<String>()
                while (c.moveToNext()) {
                    val number = CallerTextSanitizer.sanitizeNumber(c.getString(0))
                    if (number.isEmpty() || !seen.add(T9.digitsOnly(number))) continue
                    val name = c.getString(1)?.let { CallerTextSanitizer.sanitizeName(it).text }?.ifEmpty { null }
                    add(Entry(name, number, name?.let(T9::encodeWords).orEmpty(), T9.digitsOnly(number), fromContacts = false))
                }
            }
        }.orEmpty()
    } catch (t: Throwable) {
        TLog.w(TAG, "Anrufliste nicht lesbar", t)
        emptyList()
    }

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
