package com.archivpn.app.vpn

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

object CrashDiag {

    fun report(ctx: Context) {
        val crashed = runCatching { exitInfo(ctx) }
            .getOrElse { DiagLog.add("CrashDiag: ${it.message}"); false }
        if (crashed) {
            runCatching { logcat() }
                .onFailure { DiagLog.add("CrashDiag logcat: ${it.message}") }
        }
    }

    /** Retourne true si un nouveau crash natif a été trouvé. */
    private fun exitInfo(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        val prefs = ctx.getSharedPreferences("crashdiag", Context.MODE_PRIVATE)
        val seen = prefs.getLong("last_ts", 0L)
        val am = ctx.getSystemService(ActivityManager::class.java)
        var newest = seen
        var nativeCrash = false
        for (i in am.getHistoricalProcessExitReasons(null, 0, 5)) {
            if (i.timestamp <= seen) continue
            if (i.timestamp > newest) newest = i.timestamp
            DiagLog.add("SORTIE reason=${i.reason} status=${i.status} importance=${i.importance} desc=${i.description} ts=${i.timestamp}")
            if (i.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                nativeCrash = true
                val bytes = i.traceInputStream?.use { it.readBytes() }
                if (bytes != null) {
                    strings(bytes).take(6000).chunked(500).forEachIndexed { n, part ->
                        DiagLog.add("TOMBSTONE[$n] $part")
                    }
                }
            }
        }
        prefs.edit().putLong("last_ts", newest).apply()
        return nativeCrash
    }

    /** Extrait le texte lisible de la tombstone (message d'abort, fonctions, bibliothèques). */
    private fun strings(b: ByteArray): String {
        val out = StringBuilder()
        val cur = StringBuilder()
        for (x in b) {
            val c = x.toInt() and 0xFF
            if (c in 32..126) cur.append(c.toChar())
            else {
                if (cur.length >= 5) out.append(cur).append(" | ")
                cur.setLength(0)
            }
        }
        if (cur.length >= 5) out.append(cur)
        return out.toString()
    }

    private fun logcat() {
        val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-b", "main,crash", "-t", "2000"))
        val keys = listOf("Fatal signal", "Abort message", "backtrace", "fdsan", "JNI DETECTED", "SIGABRT", "SIGSEGV", "hev")
        p.inputStream.bufferedReader().readLines()
            .filter { l -> keys.any { l.contains(it, ignoreCase = true) } }
            .takeLast(40)
            .forEach { DiagLog.add("LOGCAT " + it.take(300)) }
    }
}
