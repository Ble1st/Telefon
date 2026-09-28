package de.ble1st.telefon.ui.common

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.core.net.toUri
import de.ble1st.telefon.R
import de.ble1st.telefon.log.TLog

/**
 * Übergaben an andere Apps (SMS, System-Kontakte-Editor). Die App selbst schreibt keine Kontakte –
 * Anlegen, Bearbeiten und Favorit setzen geschehen im Editor des Systems.
 */
object ExternalActions {
    private const val TAG = "External"

    fun sms(context: Context, number: String) =
        start(context, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)), "SMS")

    fun addToContacts(context: Context, number: String) = start(
        context,
        Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
            .putExtra(ContactsContract.Intents.Insert.PHONE, number),
        "Zu Kontakten",
    )

    fun newContact(context: Context) =
        start(context, Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI), "Neuer Kontakt")

    fun editContact(context: Context, lookupUri: Uri) =
        start(context, Intent(Intent.ACTION_EDIT, lookupUri).putExtra("finishActivityOnSaveCompleted", true), "Kontakt bearbeiten")

    fun viewContact(context: Context, lookupUri: String) =
        start(context, Intent(Intent.ACTION_VIEW, lookupUri.toUri()), "Kontakt ansehen")

    /** Sperrlisten-Seite des Systems (zeigt dieselbe Liste; dort u. a. „unbekannte Nummern sperren“). */
    fun manageBlockedNumbers(context: Context) {
        val intent = runCatching { context.getSystemService(TelecomManager::class.java).createManageBlockedNumbersIntent() }
            .onFailure { TLog.w(TAG, "createManageBlockedNumbersIntent fehlgeschlagen", it) }
            .getOrNull()
        if (intent == null) Toast.makeText(context, R.string.no_app_for_action, Toast.LENGTH_SHORT).show()
        else start(context, intent, "System-Sperrliste")
    }

    /** Seiten der System-Telefon-Einstellungen (Anrufeinstellungen, Bedienungshilfen, Standard-SIM). */
    fun telecomSettings(context: Context, action: String) = start(context, Intent(action), "System-Einstellung $action")

    /** Als sensibel markiert: Die Nummer erscheint nicht in der Vorschau der Zwischenablage. */
    fun copy(context: Context, number: String) {
        val clip = ClipData.newPlainText("Rufnummer", number).apply {
            description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        TLog.i(TAG, "Nummer kopiert")
    }

    private fun start(context: Context, intent: Intent, what: String) {
        try {
            context.startActivity(intent)
            TLog.i(TAG, "$what → ${intent.action}")
        } catch (e: ActivityNotFoundException) {
            TLog.w(TAG, "$what: keine App für ${intent.action}")
            Toast.makeText(context, R.string.no_app_for_action, Toast.LENGTH_SHORT).show()
        }
    }
}
