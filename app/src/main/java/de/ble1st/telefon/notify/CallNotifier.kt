package de.ble1st.telefon.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import de.ble1st.telefon.R
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.telecom.CallDirection
import de.ble1st.telefon.telecom.CallState
import de.ble1st.telefon.telecom.CallUi
import de.ble1st.telefon.telecom.NumberPresentation
import de.ble1st.telefon.ui.incall.InCallActivity

/**
 * Anruf-Benachrichtigungen im CallStyle.
 *
 * - **Eingehend**: Kanal HIGH (Heads-up), Full-Screen-Intent → [InCallActivity] bei gesperrtem
 *   Bildschirm. Der Kanal ist stumm – Ton und Vibration macht der [de.ble1st.telefon.telecom.Ringer].
 * - **Laufend/Wählen/Gehalten**: Kanal DEFAULT, stumm, nicht wegwischbar, Chronometer.
 *
 * Fallstrick: Das System verlangt für CallStyle entweder einen Foreground-Service oder einen
 * Full-Screen-Intent, sonst wirft notify(). Die laufende Benachrichtigung trägt deshalb ebenfalls
 * einen Full-Screen-Intent – auf einem DEFAULT-Kanal startet SystemUI ihn nie selbst (erst ab HIGH).
 *
 * Alle PendingIntents sind explizit, IMMUTABLE und zeigen auf nicht exportierte Komponenten.
 */
class CallNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var lastKey: String? = null

    init {
        createChannels()
    }

    /** Ob eingehende Anrufe über Benachrichtigung + Vollbild angezeigt werden können. */
    fun canShowIncomingUi(): Boolean = hasPostPermission() && manager.canUseFullScreenIntent()

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun update(calls: List<CallUi>) {
        val primary = calls.firstOrNull { it.state == CallState.RINGING && it.direction == CallDirection.INCOMING }
            ?: calls.firstOrNull { it.state == CallState.ACTIVE && !it.isConferenceChild }
            ?: calls.firstOrNull { !it.state.isEnded && !it.isConferenceChild }
        if (primary == null) {
            if (lastKey != null) {
                manager.cancel(NOTIFICATION_ID)
                TLog.i(TAG, "Anruf-Benachrichtigung entfernt")
            }
            lastKey = null
            return
        }
        val incoming = primary.state == CallState.RINGING && primary.direction == CallDirection.INCOMING
        val key = listOf(primary.id, incoming, primary.state, primary.name, primary.number, primary.connectTimeMillis, calls.size).joinToString("|")
        if (key == lastKey) return
        if (!hasPostPermission()) {
            TLog.w(TAG, "POST_NOTIFICATIONS fehlt – keine Anruf-Benachrichtigung")
            lastKey = key
            return
        }
        try {
            val notification = if (incoming) incoming(primary) else ongoing(primary)
            manager.notify(NOTIFICATION_ID, notification)
            lastKey = key
            TLog.i(TAG, "Benachrichtigung ${if (incoming) "eingehend" else "laufend"} id=${primary.id} state=${primary.state} " +
                "fsiErlaubt=${manager.canUseFullScreenIntent()}")
        } catch (t: Throwable) {
            TLog.e(TAG, "Anruf-Benachrichtigung fehlgeschlagen", t)
        }
    }

    fun cancelAll() {
        manager.cancel(NOTIFICATION_ID)
        lastKey = null
    }

    private fun incoming(call: CallUi): Notification {
        val person = person(call)
        val fullScreen = activityIntent(REQUEST_FULLSCREEN, call.id, null)
        return Notification.Builder(context, CHANNEL_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setCategory(Notification.CATEGORY_CALL)
            .setStyle(
                Notification.CallStyle.forIncomingCall(
                    person,
                    receiverIntent(REQUEST_DECLINE, NotificationActionReceiver.ACTION_DECLINE, call.id),
                    activityIntent(REQUEST_ANSWER, call.id, InCallActivity.ACTION_ANSWER),
                ),
            )
            .addPerson(person)
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .setOngoing(true)
            // Eingehend öffentlich: Wer das Telefon in der Hand hat, soll sehen und annehmen können.
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
    }

    private fun ongoing(call: CallUi): Notification {
        val person = person(call)
        val open = activityIntent(REQUEST_OPEN, call.id, null)
        val builder = Notification.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setCategory(Notification.CATEGORY_CALL)
            .setStyle(Notification.CallStyle.forOngoingCall(person, receiverIntent(REQUEST_HANGUP, NotificationActionReceiver.ACTION_HANGUP, call.id)))
            .addPerson(person)
            .setContentIntent(open)
            .setFullScreenIntent(open, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(
                Notification.Builder(context, CHANNEL_ONGOING)
                    .setSmallIcon(R.drawable.ic_stat_call)
                    .setContentTitle(context.getString(R.string.notification_ongoing_public))
                    .build(),
            )
        when (call.state) {
            CallState.ACTIVE -> if (call.connectTimeMillis > 0) builder.setUsesChronometer(true).setWhen(call.connectTimeMillis).setShowWhen(true)
            CallState.HOLDING -> builder.setContentText(context.getString(R.string.incall_state_holding))
            else -> builder.setContentText(context.getString(R.string.incall_state_dialing))
        }
        return builder.build()
    }

    private fun person(call: CallUi): Person = Person.Builder()
        .setName(
            when {
                call.isConference -> context.getString(R.string.incall_conference, call.childIds.size)
                call.isVoicemail -> context.getString(R.string.incall_voicemail)
                call.name != null -> call.name
                call.number.isNotEmpty() -> call.number
                call.presentation == NumberPresentation.RESTRICTED -> context.getString(R.string.incall_presentation_restricted)
                call.presentation == NumberPresentation.PAYPHONE -> context.getString(R.string.incall_presentation_payphone)
                call.presentation == NumberPresentation.UNAVAILABLE -> context.getString(R.string.incall_presentation_unavailable)
                else -> context.getString(R.string.incall_unknown_caller)
            },
        )
        .setImportant(true)
        .build()

    private fun activityIntent(requestCode: Int, callId: String, action: String?): PendingIntent {
        val intent = Intent(context, InCallActivity::class.java)
            .setAction(action ?: InCallActivity.ACTION_SHOW)
            .putExtra(InCallActivity.EXTRA_CALL_ID, callId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun receiverIntent(requestCode: Int, action: String, callId: String): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction(action)
            .putExtra(InCallActivity.EXTRA_CALL_ID, callId)
        return PendingIntent.getBroadcast(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun hasPostPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun createChannels() {
        val incoming = NotificationChannel(CHANNEL_INCOMING, context.getString(R.string.channel_incoming), NotificationManager.IMPORTANCE_HIGH).apply {
            description = context.getString(R.string.channel_incoming_description)
            // Ton/Vibration kommen vom Ringer (Bitte-nicht-stören-Logik, Kontakt-Klingelton).
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val ongoing = NotificationChannel(CHANNEL_ONGOING, context.getString(R.string.channel_ongoing), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.channel_ongoing_description)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannels(listOf(incoming, ongoing))
        TLog.d(TAG, "Kanäle angelegt (eingehend: Wichtigkeit ${manager.getNotificationChannel(CHANNEL_INCOMING)?.importance}, " +
            "laufend: ${manager.getNotificationChannel(CHANNEL_ONGOING)?.importance})")
    }

    private companion object {
        const val TAG = "CallNotifier"
        const val NOTIFICATION_ID = 1
        const val CHANNEL_INCOMING = "calls_incoming"
        const val CHANNEL_ONGOING = "calls_ongoing"
        const val REQUEST_FULLSCREEN = 10
        const val REQUEST_ANSWER = 11
        const val REQUEST_DECLINE = 12
        const val REQUEST_HANGUP = 13
        const val REQUEST_OPEN = 14
    }
}
