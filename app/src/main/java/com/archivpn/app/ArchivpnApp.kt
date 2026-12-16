package com.archivpn.app

import android.app.Application
import com.archivpn.app.vpn.CrashDiag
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
        CrashDiag.report(this)
    }
}
