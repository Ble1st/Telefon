package de.ble1st.telefon.shortcuts

import android.app.Activity
import android.content.pm.ShortcutManager
import android.os.Bundle
import android.widget.Toast
import de.ble1st.telefon.R
import de.ble1st.telefon.dial.DialRequest
import de.ble1st.telefon.dial.OutgoingCalls
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer

/**
 * Ziel der Kurzwahl-Verknüpfungen (Favoriten-Shortcuts, angeheftete Verknüpfungen). **Nicht
 * exportiert:** Der Launcher startet Shortcuts im Namen dieser App, fremde Apps erreichen die
 * Activity nicht – ein Wähl-Intent von außen ruft also weiterhin nie ohne Tippen an.
 */
class ShortcutCallActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val number = CallerTextSanitizer.sanitizeNumber(intent.getStringExtra(FavoriteShortcuts.EXTRA_NUMBER))
        val shortcutId = intent.getStringExtra(FavoriteShortcuts.EXTRA_SHORTCUT_ID)
        TLog.i(TAG, "Kurzwahl angetippt (${shortcutId?.substringBefore('_') ?: "?"})")
        if (number.isEmpty()) {
            TLog.w(TAG, "Kurzwahl ohne Nummer")
        } else {
            shortcutId?.let { id -> runCatching { getSystemService(ShortcutManager::class.java).reportShortcutUsed(id) } }
            if (OutgoingCalls.place(this, DialRequest(number)) !is OutgoingCalls.Result.Placed) {
                Toast.makeText(this, R.string.dial_failed, Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    private companion object {
        const val TAG = "ShortcutCall"
    }
}
