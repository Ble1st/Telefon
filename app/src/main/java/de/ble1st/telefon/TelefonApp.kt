package de.ble1st.telefon

import android.app.Application
import android.os.StrictMode
import de.ble1st.telefon.data.TelefonStore
import de.ble1st.telefon.log.LifecycleLogger
import de.ble1st.telefon.log.LogSystem
import de.ble1st.telefon.log.TLog

class TelefonApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LogSystem.init(this)
        registerActivityLifecycleCallbacks(LifecycleLogger)
        if (BuildConfig.DEBUG) enableStrictMode()
        // Verschlüsselte Datenbank im Hintergrund öffnen; Filter und Wählen lesen dann aus dem Speicher.
        TelefonStore.start(this)
        TLog.i(TAG, "Application.onCreate abgeschlossen")
    }

    /**
     * Nur im Debug-Build: meldet unsichere Intent-Starts (Android 15 „Safer Intents“), durchgereichte
     * Intents aus fremden Apps und Leaks – als Log-Zeile, nicht als Absturz.
     */
    private fun enableStrictMode() {
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectUnsafeIntentLaunch()
                .detectLeakedClosableObjects()
                .detectActivityLeaks()
                .detectContentUriWithoutPermission()
                .penaltyListener(mainExecutor) { v -> TLog.w("StrictMode", "VM-Verstoß: ${v.javaClass.simpleName}", v) }
                .build(),
        )
        TLog.d(TAG, "StrictMode (VM) aktiv")
    }

    private companion object {
        const val TAG = "App"
    }
}
