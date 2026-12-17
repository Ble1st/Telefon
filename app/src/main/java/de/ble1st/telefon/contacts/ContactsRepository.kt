package de.ble1st.telefon.contacts

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import de.ble1st.telefon.calllog.CallLogGrouping
import de.ble1st.telefon.calllog.CallLogRepository
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Lesender Zugriff auf die System-Kontakte. Bearbeitet wird ausschließlich im System-Editor
 * (`ACTION_EDIT`/`ACTION_INSERT`) – die App braucht kein WRITE_CONTACTS. Nur das eigene Profil
 * (keine Enterprise-/Private-Space-URIs): Daten des Private Space bleiben dort.
 */
object ContactsRepository {
    private const val TAG = "ContactsRepo"

    data class Contact(
        val id: Long,
        val lookupKey: String,
        val name: String,
        val photoUri: String?,
        val starred: Boolean,
    ) {
        val lookupUri: Uri get() = Contacts.getLookupUri(id, lookupKey)
    }

    data class PhoneNumber(val number: String, val type: Int, val label: String?, val isPrimary: Boolean)

    data class Detail(val contact: Contact, val largePhotoUri: String?, val numbers: List<PhoneNumber>)

    data class Frequent(val number: String, val name: String?, val photoUri: String?, val lookupUri: String?, val count: Int)

    /** Alle Kontakte mit mindestens einer Nummer, alphabetisch. Blockierend (IO). */
    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun list(context: Context): List<Contact> {
        if (!ContactLookup.canRead(context)) return emptyList()
        val started = System.nanoTime()
        return try {
            context.contentResolver.query(
                Contacts.CONTENT_URI,
                arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_THUMBNAIL_URI, Contacts.STARRED),
                "${Contacts.HAS_PHONE_NUMBER} = 1", null,
                "${Contacts.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC",
            )?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val name = CallerTextSanitizer.sanitizeName(c.getString(2).orEmpty()).text.ifEmpty { continue }
                        add(Contact(c.getLong(0), c.getString(1) ?: continue, name, c.getString(3), c.getInt(4) == 1))
                    }
                }
            }.orEmpty().also { TLog.d(TAG, "${it.size} Kontakte geladen in ${(System.nanoTime() - started) / 1_000_000} ms") }
        } catch (t: Throwable) {
            TLog.e(TAG, "Kontakte nicht lesbar", t)
            emptyList()
        }
    }

    fun detail(context: Context, id: Long): Detail? {
        if (!ContactLookup.canRead(context)) return null
        return try {
            val contact = context.contentResolver.query(
                Contacts.CONTENT_URI,
                arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_THUMBNAIL_URI, Contacts.STARRED, Contacts.PHOTO_URI),
                "${Contacts._ID} = ?", arrayOf(id.toString()), null,
            )?.use { c ->
                if (!c.moveToFirst()) return null
                val name = CallerTextSanitizer.sanitizeName(c.getString(2).orEmpty()).text
                Contact(c.getLong(0), c.getString(1).orEmpty(), name, c.getString(3), c.getInt(4) == 1) to c.getString(5)
            } ?: return null
            val numbers = context.contentResolver.query(
                Phone.CONTENT_URI,
                arrayOf(Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.IS_SUPER_PRIMARY),
                "${Phone.CONTACT_ID} = ?", arrayOf(id.toString()),
                "${Phone.IS_SUPER_PRIMARY} DESC",
            )?.use { c ->
                buildList {
                    val seen = HashSet<String>()
                    while (c.moveToNext()) {
                        val number = CallerTextSanitizer.sanitizeNumber(c.getString(0))
                        if (number.isEmpty() || !seen.add(number.filter { it.isDigit() || it == '+' })) continue
                        val label = c.getString(2)?.let { CallerTextSanitizer.sanitizeName(it, 24).text }?.ifEmpty { null }
                        add(PhoneNumber(number, c.getInt(1), label, c.getInt(3) == 1))
                    }
                }
            }.orEmpty()
            TLog.d(TAG, "Kontakt $id: ${numbers.size} Nummer(n)")
            Detail(contact.first, contact.second, numbers)
        } catch (t: Throwable) {
            TLog.e(TAG, "Kontakt $id nicht lesbar", t)
            null
        }
    }

    /** Favoriten = im System markierte Kontakte (STARRED). */
    fun starred(context: Context): List<Contact> = list(context).filter { it.starred }

    /**
     * Häufig angerufen/angenommen der letzten 30 Tage aus der Anrufliste. Die Kontakt-Statistik des
     * Systems (TIMES_CONTACTED) gibt es seit Android 10 nicht mehr.
     */
    fun frequent(context: Context, max: Int = 8): List<Frequent> {
        if (!CallLogRepository.canRead(context)) return emptyList()
        val since = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        return try {
            val counts = LinkedHashMap<String, Pair<String, Int>>()
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.NUMBER_PRESENTATION),
                "${CallLog.Calls.DATE} > ? AND ${CallLog.Calls.DURATION} > 0 AND ${CallLog.Calls.TYPE} IN (?, ?)",
                arrayOf(since.toString(), CallLog.Calls.INCOMING_TYPE.toString(), CallLog.Calls.OUTGOING_TYPE.toString()),
                CallLog.Calls.DEFAULT_SORT_ORDER,
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(1) != CallLog.Calls.PRESENTATION_ALLOWED) continue
                    val number = CallerTextSanitizer.sanitizeNumber(c.getString(0))
                    val key = CallLogGrouping.numberKey(number).ifEmpty { continue }
                    val prev = counts[key]
                    counts[key] = (prev?.first ?: number) to ((prev?.second ?: 0) + 1)
                }
            }
            counts.values.sortedByDescending { it.second }.take(max).map { (number, count) ->
                val hit = ContactNameCache.lookup(context, number)
                Frequent(number, hit?.name, hit?.photoUri, hit?.lookupUri, count)
            }.also { TLog.d(TAG, "Häufig: ${it.size} Nummern aus ${counts.size} der letzten 30 Tage") }
        } catch (t: Throwable) {
            TLog.e(TAG, "Häufige Nummern nicht lesbar", t)
            emptyList()
        }
    }

    /** Kontaktänderungen als Flow (sendet sofort einmal); leert dabei den Namens-Cache. */
    fun changes(context: Context): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                ContactNameCache.invalidate()
                trySend(Unit)
            }
        }
        trySend(Unit)
        runCatching { context.contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, observer) }
            .onFailure { TLog.w(TAG, "ContentObserver nicht registrierbar", it) }
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }
}
