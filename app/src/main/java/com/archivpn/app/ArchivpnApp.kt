package com.archivpn.app

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
import com.archivpn.app.vpn.DiagLog
import com.archivpn.app.vpn.VpnController

class ArchivpnApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DiagLog.init(this)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            DiagLog.add("CRASH ${t.name}: ${android.util.Log.getStackTraceString(e)}")
            prev?.uncaughtException(t, e)
        }
        VpnController.init(this)
        logPreviousExits()
    }

    /** Android 11+ : motif réel des sorties anormales précédentes (crash natif, ANR, signal…). */
    private fun logPreviousExits() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val am = getSystemService(ActivityManager::class.java)
        val last = getSharedPreferences("diag", MODE_PRIVATE)
        val seen = last.getLong("last_exit_ts", 0)
        val list = runCatching { am.getHistoricalProcessExitReasons(packageName, 0, 5) }.getOrDefault(emptyList())
        for (r in list.filter { it.timestamp > seen }.sortedBy { it.timestamp }) {
            val trace = runCatching { r.traceInputStream?.bufferedReader()?.use { it.readText().take(1200) } }.getOrNull()
            DiagLog.add(
                "SORTIE ${reasonName(r.reason)} status=${r.status} importance=${r.importance} " +
                    "desc=${r.description} ts=${r.timestamp}" + (trace?.let { " trace=$it" } ?: "")
            )
        }
        list.maxOfOrNull { it.timestamp }?.let { last.edit().putLong("last_exit_ts", it).apply() }
    }

    private fun reasonName(r: Int) = when (r) {
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "REASON_CRASH_NATIVE"
        ApplicationExitInfo.REASON_CRASH -> "REASON_CRASH"
        ApplicationExitInfo.REASON_ANR -> "REASON_ANR"
        ApplicationExitInfo.REASON_SIGNALED -> "REASON_SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "REASON_LOW_MEMORY"
        ApplicationExitInfo.REASON_EXIT_SELF -> "REASON_EXIT_SELF"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "REASON_PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "REASON_USER_REQUESTED"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "REASON_INITIALIZATION_FAILURE"
        else -> "REASON_$r"
    }
}
