package de.ble1st.telefon

import androidx.lifecycle.lifecycleScope
import de.ble1st.telefon.shortcuts.FavoriteShortcuts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.provider.CallLog
import android.telecom.TelecomManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import de.ble1st.telefon.dial.DialIntentParser
import de.ble1st.telefon.dial.DialRequest
import de.ble1st.telefon.log.Redact
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.ui.nav.TelefonNavHost
import de.ble1st.telefon.ui.theme.TelefonTheme
import kotlinx.coroutines.flow.MutableStateFlow

/** Wähl-Intent mit laufender Nummer – derselbe tel:-Link zweimal muss zweimal ankommen. */
data class PendingDial(val seq: Long, val request: DialRequest)

class MainViewModel : ViewModel() {
    private var seq = 0L

    /** Wähl-Intent einer anderen App, bis die Wähltastatur ihn übernommen hat. */
    val dialRequest = MutableStateFlow<PendingDial?>(null)

    fun offerDial(request: DialRequest) {
        dialRequest.value = PendingDial(++seq, request)
    }

    /** Anrufliste mit Filter „Verpasst“ öffnen (Benachrichtigung, ACTION_VIEW mit Anruflisten-Typ); Wert = laufende Nummer. */
    val missedRequest = MutableStateFlow<Long?>(null)

    fun offerMissed() {
        missedRequest.value = ++seq
    }

    /** "Später" in der Einrichtung gilt bis zum Ende des Prozesses. */
    var setupDismissed = false
}

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    /** Nur zum Protokollieren; der maßgebliche Stand wird bei jedem onResume über RoleManager gelesen. */
    private val dialerChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            TLog.i(TAG, "ACTION_DEFAULT_DIALER_CHANGED → ${intent.getStringExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME)}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (BuildConfig.SECURE_WINDOW) {
            // Anrufliste und Kontakte gehören weder in Screenshots noch in die Recents-Vorschau.
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        TLog.d(TAG, "onCreate, secureWindow=${BuildConfig.SECURE_WINDOW}")
        if (savedInstanceState == null) handleIntent(intent)
        // System-Broadcast: kommt auch bei NOT_EXPORTED an, fremde Apps können ihn nicht fälschen.
        registerReceiver(dialerChanged, IntentFilter(TelecomManager.ACTION_DEFAULT_DIALER_CHANGED), RECEIVER_NOT_EXPORTED)
        setContent {
            TelefonTheme {
                TelefonNavHost(vm)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Favoriten können sich außerhalb der App geändert haben (Stern in der Kontakte-App).
        lifecycleScope.launch(Dispatchers.IO) { FavoriteShortcuts.updateDynamic(applicationContext) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        unregisterReceiver(dialerChanged)
        super.onDestroy()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null || intent.action == Intent.ACTION_MAIN) return
        // Anrufliste anzeigen (Standard-Intent anderer Apps bzw. eigene Benachrichtigung): nur Navigation.
        if (intent.action == Intent.ACTION_VIEW && intent.type == CallLog.Calls.CONTENT_TYPE) {
            val missed = intent.getIntExtra(CallLog.Calls.EXTRA_CALL_TYPE_FILTER, -1) == CallLog.Calls.MISSED_TYPE
            TLog.i(TAG, "Intent Anrufliste anzeigen (verpasst=$missed) von ${referrer?.host}")
            if (missed) vm.offerMissed()
            return
        }
        val data = intent.data
        val request = DialIntentParser.parse(intent.action, data?.scheme, data?.schemeSpecificPart)
        TLog.i(TAG, "Intent ${intent.action} data=${Redact.uri(data?.toString())} von ${referrer?.host} → " +
            (request?.let { "Wählen(${Redact.number(it.number)}, mailbox=${it.voicemail})" } ?: "ignoriert"))
        if (request != null) vm.offerDial(request)
    }

    private companion object {
        const val TAG = "MainActivity"
    }
}
