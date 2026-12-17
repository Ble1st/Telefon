package de.ble1st.telefon.dial

import android.annotation.SuppressLint
import android.content.Context
import android.telephony.TelephonyManager
import de.ble1st.telefon.log.TLog

/** Führt die beim Tippen erkannten [SpecialCodes] aus. */
object SpecialCodeRunner {
    private const val TAG = "SpecialCode"

    sealed interface Outcome {
        data object Sent : Outcome
        data class Imei(val values: List<String>) : Outcome
        /** IMEI nicht lesbar (seit Android 10 nur mit privilegierter Berechtigung) → Hinweis. */
        data object ImeiUnavailable : Outcome
        data class Failed(val error: Throwable) : Outcome
    }

    fun run(context: Context, code: SpecialCodes.Code): Outcome = when (code) {
        is SpecialCodes.Code.Secret -> secret(context, code.code)
        SpecialCodes.Code.Imei -> imei(context)
    }

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    private fun secret(context: Context, code: String): Outcome = try {
        // Nur als Standard-Dialer erlaubt; das System sendet den Code als Broadcast an die
        // zuständige (System-)App, z. B. 4636 → Testmenü.
        context.getSystemService(TelephonyManager::class.java).sendDialerSpecialCode(code)
        TLog.i(TAG, "Geheimcode (${code.length} Ziffern) an das System übergeben")
        Outcome.Sent
    } catch (t: Throwable) {
        TLog.e(TAG, "sendDialerSpecialCode fehlgeschlagen", t)
        Outcome.Failed(t)
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    private fun imei(context: Context): Outcome {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        return try {
            val values = (0 until telephony.activeModemCount).mapNotNull { slot -> telephony.getImei(slot) }
            // Die IMEI selbst nie ins Log.
            TLog.i(TAG, "*#06#: ${values.size} IMEI gelesen")
            if (values.isEmpty()) Outcome.ImeiUnavailable else Outcome.Imei(values)
        } catch (e: SecurityException) {
            TLog.i(TAG, "*#06#: IMEI für Apps nicht lesbar (${e.javaClass.simpleName}) → Hinweis auf Telefoninfo")
            Outcome.ImeiUnavailable
        } catch (t: Throwable) {
            TLog.e(TAG, "*#06# fehlgeschlagen", t)
            Outcome.Failed(t)
        }
    }
}
