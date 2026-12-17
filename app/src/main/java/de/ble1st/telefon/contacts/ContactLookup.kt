package de.ble1st.telefon.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import de.ble1st.telefon.log.Redact
import de.ble1st.telefon.log.TLog

/** Kontaktabfragen, die Telecom nicht schon liefert. Alles blockierend – nur aus Worker-Threads. */
object ContactLookup {
    private const val TAG = "Contacts"

    fun canRead(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Eigener Klingelton des Kontakts zu [number] (Kontakt-Einstellung „Klingelton“), sonst null. */
    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun customRingtone(context: Context, number: String): Uri? {
        if (number.isEmpty() || !canRead(context)) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return try {
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.CUSTOM_RINGTONE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let(Uri::parse) else null
            }.also { TLog.d(TAG, "Kontakt-Klingelton für ${Redact.number(number)}: ${if (it != null) "gesetzt" else "keiner"}") }
        } catch (t: Throwable) {
            TLog.w(TAG, "Kontakt-Klingelton nicht lesbar", t)
            null
        }
    }
}
