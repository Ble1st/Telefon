package de.ble1st.telefon

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.ui.nav.TelefonNavHost
import de.ble1st.telefon.ui.theme.TelefonTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (BuildConfig.SECURE_WINDOW) {
            // Anrufliste und Kontakte gehören weder in Screenshots noch in die Recents-Vorschau.
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        TLog.d(TAG, "onCreate, secureWindow=${BuildConfig.SECURE_WINDOW}")
        setContent {
            TelefonTheme {
                TelefonNavHost()
            }
        }
    }

    private companion object {
        const val TAG = "MainActivity"
    }
}
