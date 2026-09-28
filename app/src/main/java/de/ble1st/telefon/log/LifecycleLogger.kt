package de.ble1st.telefon.log

import android.app.Activity
import android.app.Application
import android.os.Bundle

/** Protokolliert jeden Activity-Lebenszyklusschritt und sichert das Log, wenn die App den Bildschirm verlässt. */
object LifecycleLogger : Application.ActivityLifecycleCallbacks {
    private const val TAG = "lifecycle"

    private fun name(activity: Activity) = "${activity.localClassName}@${Integer.toHexString(System.identityHashCode(activity))}"

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) =
        TLog.d(TAG, "${name(activity)} onCreate (wiederhergestellt=${savedInstanceState != null}, intent=${activity.intent?.action})")

    override fun onActivityStarted(activity: Activity) = TLog.d(TAG, "${name(activity)} onStart")

    override fun onActivityResumed(activity: Activity) = TLog.d(TAG, "${name(activity)} onResume")

    override fun onActivityPaused(activity: Activity) = TLog.d(TAG, "${name(activity)} onPause")

    override fun onActivityStopped(activity: Activity) {
        TLog.d(TAG, "${name(activity)} onStop (changingConfigurations=${activity.isChangingConfigurations})")
        LogSystem.flush()
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = TLog.t(TAG, "${name(activity)} onSaveInstanceState")

    override fun onActivityDestroyed(activity: Activity) =
        TLog.d(TAG, "${name(activity)} onDestroy (finishing=${activity.isFinishing})")
}
