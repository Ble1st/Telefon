package de.ble1st.telefon.log

import android.app.ActivityManager
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import de.ble1st.telefon.telecom.TelecomStatus
import java.util.Locale
import java.util.TimeZone

/** Alles über Gerät, Build und Telefonie-Stand, was beim Lesen eines Logs von deinem Telefon zählt. */
object SessionHeader {
    private const val TAG = "session"

    fun log(app: Application) {
        val pm = app.packageManager
        val pkg = pm.getPackageInfo(app.packageName, 0)
        val debuggable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val am = app.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val display = app.resources.displayMetrics
        val telecom = runCatching { TelecomStatus.read(app).describe() }.getOrElse { "nicht lesbar: $it" }

        TLog.i(TAG, buildString {
            appendLine("===== Telefon Sitzung ${LogSystem.sessionId} =====")
            appendLine("App: ${app.packageName} ${pkg.versionName} (Code ${pkg.longVersionCode}), debuggable=$debuggable, targetSdk=${app.applicationInfo.targetSdkVersion}")
            appendLine("Installiert: ${pkg.firstInstallTime.asDate()}, aktualisiert: ${pkg.lastUpdateTime.asDate()}")
            appendLine("Gerät: ${Build.MANUFACTURER} ${Build.MODEL} (brand=${Build.BRAND}, device=${Build.DEVICE}, product=${Build.PRODUCT}, hardware=${Build.HARDWARE})")
            appendLine("SoC: ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}${if (Build.VERSION.SDK_INT >= 36) ", full ${Build.VERSION.SDK_INT_FULL}" else ""}), Patch ${Build.VERSION.SECURITY_PATCH}, Build ${Build.VERSION.INCREMENTAL}")
            appendLine("Fingerprint: ${Build.FINGERPRINT}")
            appendLine("Speicher: RAM gesamt=${mem.totalMem / 1_048_576} MB, frei=${mem.availMem / 1_048_576} MB, lowRam=${am.isLowRamDevice}")
            appendLine("Display: ${display.widthPixels}x${display.heightPixels} px, density=${display.density}")
            appendLine("Prozess: pid=${Process.myPid()}, uid=${Process.myUid()}, name=${Application.getProcessName()}")
            appendLine("Locale: ${Locale.getDefault()}, Zeitzone: ${TimeZone.getDefault().id}")
            appendLine("--- Telefonie ---")
            appendLine(telecom)
            appendLine("--- Log ---")
            appendLine("dir=${LogSystem.logDir}, Datei=${LogSystem.currentLogFile()?.name}, Level=${LogSystem.level()}, logcat-Spiegel=${TLog.mirrorToLogcat}")
            append("Beim Start aufgeräumt (Verzeichnis > ${LogSystem.MAX_DIR_BYTES / 1_048_576} MiB): ${LogSystem.lastPruned.ifEmpty { listOf("nichts") }.joinToString()}")
        })
    }

    private fun Long.asDate(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date(this))
}
