package de.ble1st.telefon.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.text.format.DateUtils
import de.ble1st.telefon.MainActivity
import de.ble1st.telefon.R
import de.ble1st.telefon.calllog.CallLogEntry
import de.ble1st.telefon.calllog.CallLogGrouping
import de.ble1st.telefon.log.TLog

/**
 * Eigene Benachrichtigung für verpasste Anrufe (die von Telecom entfällt, sobald die App den
 * Empfänger für `ACTION_SHOW_MISSED_CALLS_NOTIFICATION` hat). Inhalt kommt **immer aus der eigenen
 * Abfrage der Anrufliste**, nie aus dem Broadcast – den könnte jede App senden.
 *
 * Aktionen: Zurückrufen (nicht exportierte [CallBackActivity]) und Nachricht (SMS-App), nur wenn
 * alle verpassten Anrufe von derselben sichtbaren Nummer kommen.
 */
class MissedCallNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun show(missed: List<CallLogEntry>) {
        if (missed.isEmpty()) {
            cancel()
            return
        }
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            TLog.w(TAG, "POST_NOTIFICATIONS fehlt – keine Benachrichtigung für ${missed.size} verpasste(n) Anruf(e)")
            return
        }
        ensureChannel()
        val latest = missed.first()
        val singleCaller = missed.all { it.number.isNotEmpty() && CallLogGrouping.sameNumber(it.number, latest.number) }
        val title = if (missed.size == 1) context.getString(R.string.missed_title_one)
        else context.resources.getQuantityString(R.plurals.missed_title_many, missed.size, missed.size)

        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setCategory(Notification.CATEGORY_MISSED_CALL)
            .setContentTitle(if (singleCaller) displayName(latest) else title)
            .setContentText(if (singleCaller) title else displayName(latest))
            .setWhen(latest.date)
            .setShowWhen(true)
            .setNumber(missed.size)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openCallLog())
            .setDeleteIntent(dismissed())
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(
                Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat_call)
                    .setContentTitle(title)
                    .build(),
            )
        if (!singleCaller && missed.size > 1) {
            val style = Notification.InboxStyle()
            missed.take(6).forEach { e -> style.addLine("${displayName(e)} · ${DateUtils.formatDateTime(context, e.date, DateUtils.FORMAT_SHOW_TIME)}") }
            builder.setStyle(style)
        }
        if (singleCaller) {
            builder.addAction(Notification.Action.Builder(null, context.getString(R.string.calllog_call_back), callBack(latest.number)).build())
            builder.addAction(Notification.Action.Builder(null, context.getString(R.string.action_sms), sms(latest.number)).build())
        }
        try {
            manager.notify(NOTIFICATION_ID, builder.build())
            TLog.i(TAG, "Benachrichtigung: ${missed.size} verpasste(r) Anruf(e), ein Anrufer=$singleCaller")
        } catch (t: Throwable) {
            TLog.e(TAG, "Benachrichtigung verpasster Anrufe fehlgeschlagen", t)
        }
    }

    fun cancel() {
        manager.cancel(NOTIFICATION_ID)
    }

    /** Wie die Anrufliste (callLogTitle), damit Benachrichtigung und Liste denselben Text zeigen. */
    private fun displayName(e: CallLogEntry): String = when {
        e.name != null -> e.name
        e.number.isNotEmpty() -> e.number
        e.presentation == CallLog.Calls.PRESENTATION_RESTRICTED -> context.getString(R.string.incall_presentation_restricted)
        e.presentation == CallLog.Calls.PRESENTATION_PAYPHONE -> context.getString(R.string.incall_presentation_payphone)
        e.presentation == CallLog.Calls.PRESENTATION_UNAVAILABLE -> context.getString(R.string.incall_presentation_unavailable)
        else -> context.getString(R.string.incall_unknown_caller)
    }

    /** Öffnet die Anrufliste mit Filter „Verpasst“ – Standard-Intent, den MainActivity ohnehin kennt. */
    private fun openCallLog(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setType(CallLog.Calls.CONTENT_TYPE)
            .putExtra(CallLog.Calls.EXTRA_CALL_TYPE_FILTER, CallLog.Calls.MISSED_TYPE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, REQUEST_OPEN, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun dismissed(): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_DISMISS,
        Intent(context, NotificationActionReceiver::class.java).setAction(NotificationActionReceiver.ACTION_MISSED_DISMISSED),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun callBack(number: String): PendingIntent = PendingIntent.getActivity(
        context, REQUEST_CALL_BACK,
        Intent(context, CallBackActivity::class.java).putExtra(CallBackActivity.EXTRA_NUMBER, number)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun sms(number: String): PendingIntent = PendingIntent.getActivity(
        context, REQUEST_SMS,
        Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun ensureChannel() {
        if (manager.getNotificationChannel(CHANNEL) != null) return
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.channel_missed), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.channel_missed_description)
            // Das Telefon hat schon geklingelt – kein zweiter Ton.
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    private companion object {
        const val TAG = "MissedNotifier"
        const val CHANNEL = "calls_missed"
        const val NOTIFICATION_ID = 2
        const val REQUEST_OPEN = 20
        const val REQUEST_DISMISS = 21
        const val REQUEST_CALL_BACK = 22
        const val REQUEST_SMS = 23
    }
}
