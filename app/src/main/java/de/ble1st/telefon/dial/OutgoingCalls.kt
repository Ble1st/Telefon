package de.ble1st.telefon.dial

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import de.ble1st.telefon.log.Redact
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.telecom.PhoneAccounts

/**
 * Ausgehende Anrufe – ausschließlich über [TelecomManager.placeCall] (nie ACTION_CALL). Nur so
 * leitet das System Notrufe korrekt an die vorinstallierte Telefon-App weiter.
 *
 * SIM: [account] = null heißt „Telecom entscheidet“ (Standard-SIM oder Rückfrage über
 * STATE_SELECT_PHONE_ACCOUNT). Bei Notrufen wird eine Vorauswahl immer verworfen.
 */
object OutgoingCalls {
    private const val TAG = "Outgoing"

    sealed interface Result {
        data object Placed : Result
        data object NoPermission : Result
        data object Empty : Result
        data class Failed(val error: Throwable) : Result
    }

    fun place(context: Context, request: DialRequest, account: PhoneAccountHandle? = null): Result {
        val uri = when {
            request.voicemail -> Uri.fromParts("voicemail", "", null)
            request.number.isNotEmpty() -> Uri.fromParts("tel", request.number, null)
            else -> return Result.Empty
        }
        if (context.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            TLog.w(TAG, "placeCall abgelehnt: CALL_PHONE fehlt")
            return Result.NoPermission
        }
        val emergency = !request.voicemail && EmergencyGuard.isEmergency(context, request.number)
        if (request.voicemail) logVoicemail(context)
        val extras = Bundle()
        if (account != null && !emergency) {
            extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account)
        } else if (account != null) {
            TLog.i(TAG, "Notruf: SIM-Vorauswahl verworfen, das System wählt die Leitung")
        }
        return try {
            context.getSystemService(TelecomManager::class.java).placeCall(uri, extras)
            TLog.i(TAG, "placeCall ${Redact.uri(uri.toString())} notruf=$emergency sim=${if (extras.isEmpty) "Telecom" else "vorgewählt"}" +
                (if (SpecialCodes.looksLikeMmi(request.number)) " (MMI/USSD)" else ""))
            Result.Placed
        } catch (e: SecurityException) {
            TLog.e(TAG, "placeCall: SecurityException", e)
            Result.NoPermission
        } catch (t: Throwable) {
            TLog.e(TAG, "placeCall fehlgeschlagen", t)
            Result.Failed(t)
        }
    }

    /** Nur fürs Log: Ist überhaupt eine Mailbox-Nummer hinterlegt? Gewählt wird trotzdem `voicemail:`. */
    @SuppressLint("MissingPermission")
    private fun logVoicemail(context: Context) {
        if (!PhoneAccounts.canRead(context)) return
        val known = runCatching { !context.getSystemService(TelephonyManager::class.java).voiceMailNumber.isNullOrEmpty() }.getOrNull()
        TLog.i(TAG, "Mailbox: Nummer hinterlegt=${known ?: "unbekannt"}")
    }
}
