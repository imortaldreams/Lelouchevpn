package com.archivpn.app.vpn

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class VpnState { IDLE, CONNECTING, CONNECTED, ERROR }
data class Traffic(val upBps: Long = 0, val downBps: Long = 0, val upTotal: Long = 0, val downTotal: Long = 0)

object VpnController {
    val state = MutableStateFlow(VpnState.IDLE)
    val message = MutableStateFlow("")
    val traffic = MutableStateFlow(Traffic())
    val sharedRequests = MutableStateFlow(0L)
    val shareInfo = MutableStateFlow("")
    private var prefs: SharedPreferences? = null

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("traffic", Context.MODE_PRIVATE)
        traffic.value = Traffic(upTotal = prefs!!.getLong("up", 0), downTotal = prefs!!.getLong("down", 0))
    }

    fun addSample(dUp: Long, dDown: Long) {
        val t = traffic.value
        val n = Traffic(dUp, dDown, t.upTotal + dUp, t.downTotal + dDown)
        traffic.value = n
        prefs?.edit()?.putLong("up", n.upTotal)?.putLong("down", n.downTotal)?.apply()
    }

    fun resetTotals() {
        traffic.value = Traffic()
        prefs?.edit()?.clear()?.apply()
    }

    fun bumpShared() = sharedRequests.update { it + 1 }
}

object DiagLog {
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()
    private var file: File? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "diag.log")
        _lines.value = runCatching { file!!.readLines().takeLast(200) }.getOrDefault(emptyList())
    }

    fun clear() {
        _lines.value = emptyList()
        runCatching { file?.writeText("") }
    }

    fun add(msg: String) {
        val l = "${fmt.format(Date())} ${msg.replace('\n', ' ').take(3000)}"
        _lines.update { (it + l).takeLast(200) }
        runCatching { file?.appendText(l + "\n") }
        Log.i("lelouchevpn", msg)
    }
}
