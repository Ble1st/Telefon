package de.ble1st.telefon.dial

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import de.ble1st.telefon.log.Redact
import de.ble1st.telefon.log.TLog

/**
 * Ausgehende Anrufe – ausschließlich über [TelecomManager.placeCall] (nie ACTION_CALL). Nur so
 * leitet das System Notrufe korrekt an die vorinstallierte Telefon-App weiter.
 */
object OutgoingCalls {
    private const val TAG = "Outgoing"

    sealed interface Result {
        data object Placed : Result
        data object NoPermission : Result
        data object Empty : Result
        data class Failed(val error: Throwable) : Result
    }

    fun place(context: Context, request: DialRequest): Result {
        val uri = when {
            request.voicemail -> Uri.fromParts("voicemail", "", null)
            request.number.isNotEmpty() -> Uri.fromParts("tel", request.number, null)
            else -> return Result.Empty
        }
        if (context.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            TLog.w(TAG, "placeCall abgelehnt: CALL_PHONE fehlt")
            return Result.NoPermission
        }
        val emergency = runCatching {
            context.getSystemService(TelephonyManager::class.java).isEmergencyNumber(request.number)
        }.getOrElse { TLog.w(TAG, "isEmergencyNumber nicht prüfbar", it); false }
        return try {
            // Keine eigenen Extras: SIM-Auswahl übernimmt Telecom (STATE_SELECT_PHONE_ACCOUNT, Phase 3).
            context.getSystemService(TelecomManager::class.java).placeCall(uri, Bundle())
            TLog.i(TAG, "placeCall ${Redact.uri(uri.toString())} notruf=$emergency")
            Result.Placed
        } catch (e: SecurityException) {
            TLog.e(TAG, "placeCall: SecurityException", e)
            Result.NoPermission
        } catch (t: Throwable) {
            TLog.e(TAG, "placeCall fehlgeschlagen", t)
            Result.Failed(t)
        }
    }
}
