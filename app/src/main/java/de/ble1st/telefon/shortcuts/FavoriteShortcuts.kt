package de.ble1st.telefon.shortcuts

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.Icon
import androidx.core.net.toUri
import de.ble1st.telefon.R
import de.ble1st.telefon.calllog.CallLogGrouping
import de.ble1st.telefon.contacts.ContactLookup
import de.ble1st.telefon.contacts.ContactsRepository
import de.ble1st.telefon.log.TLog
import kotlin.math.roundToInt

/**
 * Kurzwahl über Launcher-Shortcuts: Favoriten (mit Stern) als dynamische Shortcuts beim langen
 * Druck auf das App-Symbol, einzelne Nummern als angeheftete Verknüpfung auf dem Startbildschirm.
 * Alle Aufrufe blockieren (Kontakte, Fotos) – nur auf IO.
 */
object FavoriteShortcuts {
    private const val TAG = "Shortcuts"
    const val ACTION_CALL = "de.ble1st.telefon.action.SHORTCUT_CALL"
    const val EXTRA_NUMBER = "de.ble1st.telefon.extra.SHORTCUT_NUMBER"
    const val EXTRA_SHORTCUT_ID = "de.ble1st.telefon.extra.SHORTCUT_ID"
    private const val MAX_DYNAMIC = 4
    private const val ICON_PX = 192

    /** Dynamische Shortcuts an die aktuellen Favoriten anpassen. Favoriten mit mehreren Nummern ohne Standard entfallen. */
    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun updateDynamic(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        if (!ContactLookup.canRead(context)) {
            manager.removeAllDynamicShortcuts()
            TLog.d(TAG, "Keine Kontakte-Berechtigung – dynamische Shortcuts entfernt")
            return
        }
        try {
            val max = minOf(MAX_DYNAMIC, manager.maxShortcutCountPerActivity)
            val shortcuts = ContactsRepository.starred(context).asSequence()
                .mapNotNull { c -> ContactsRepository.detail(context, c.id) }
                .mapNotNull { d ->
                    val number = d.numbers.firstOrNull { it.isPrimary }?.number ?: d.numbers.singleOrNull()?.number ?: return@mapNotNull null
                    build(context, "fav_${d.contact.id}", d.contact.name, number, d.contact.photoUri)
                }
                .take(max)
                .toList()
            manager.dynamicShortcuts = shortcuts
            TLog.i(TAG, "${shortcuts.size} Favoriten-Shortcut(s) gesetzt (höchstens $max)")
        } catch (t: Throwable) {
            TLog.e(TAG, "Dynamische Shortcuts nicht aktualisierbar", t)
        }
    }

    enum class PinResult { REQUESTED, UNSUPPORTED, FAILED }

    /** Verknüpfung auf dem Startbildschirm anfragen; der Launcher zeigt dazu seinen eigenen Dialog. */
    fun requestPin(context: Context, contactId: Long, name: String, number: String, photoUri: String?): PinResult {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return PinResult.UNSUPPORTED
        if (!manager.isRequestPinShortcutSupported) return PinResult.UNSUPPORTED
        return try {
            val id = "pin_${contactId}_${CallLogGrouping.numberKey(number)}"
            val ok = manager.requestPinShortcut(build(context, id, name, number, photoUri), null)
            TLog.i(TAG, "Angeheftete Verknüpfung angefragt: $ok")
            if (ok) PinResult.REQUESTED else PinResult.FAILED
        } catch (t: Throwable) {
            TLog.e(TAG, "Anheften fehlgeschlagen", t)
            PinResult.FAILED
        }
    }

    private fun build(context: Context, id: String, name: String, number: String, photoUri: String?): ShortcutInfo {
        val intent = Intent(ACTION_CALL)
            .setClass(context, ShortcutCallActivity::class.java)
            .putExtra(EXTRA_NUMBER, number)
            .putExtra(EXTRA_SHORTCUT_ID, id)
        val icon = photoUri?.let { loadPhoto(context, it) }?.let(Icon::createWithBitmap)
            ?: Icon.createWithResource(context, R.drawable.ic_shortcut_call)
        return ShortcutInfo.Builder(context, id)
            .setShortLabel(name.take(SHORT_LABEL))
            .setLongLabel(context.getString(R.string.shortcut_call_long, name).take(LONG_LABEL))
            .setIcon(icon)
            .setIntent(intent)
            .build()
    }

    private fun loadPhoto(context: Context, uri: String): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri.toUri())) { decoder, info, _ ->
            val scale = ICON_PX.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1f) decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
            // Software-Bitmap: Icon.createWithBitmap muss es an den Launcher übergeben können.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (t: Throwable) {
        TLog.w(TAG, "Kontaktfoto für Shortcut nicht ladbar: ${t.javaClass.simpleName}")
        null
    }

    private const val SHORT_LABEL = 25
    private const val LONG_LABEL = 50
}
