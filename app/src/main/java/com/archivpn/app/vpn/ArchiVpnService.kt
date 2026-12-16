package com.archivpn.app.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.archivpn.app.data.ConfigStore
import hev.htproxy.TProxyService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

class ArchiVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var tun: ParcelFileDescriptor? = null
    private var tunnel: SshTunnel? = null
    private var local: ProxyServer? = null
    private var share: ProxyServer? = null
    @Volatile private var nativeStarted = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopTunnel()
            ACTION_START -> {
                startFg("Connexion…")
                if (job?.isActive == true) return START_NOT_STICKY   // AJOUT : évite un 2e démarrage de hev
                val sid = intent.getStringExtra(EXTRA_ID)
                val shareOn = intent.getBooleanExtra(EXTRA_SHARE, false)
                job?.cancel()
                job = scope.launch { runTunnel(sid, shareOn) }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runTunnel(sid: String?, shareOn: Boolean) {
        VpnController.state.value = VpnState.CONNECTING
        VpnController.message.value = ""
        try {
            val store = ConfigStore(this)
            val cfg = store.load().firstOrNull { it.id == sid } ?: throw IllegalStateException("Serveur introuvable")
            val t = SshTunnel(cfg, store) { protect(it) }
            tunnel = t
            val session = t.connect()

            local = ProxyServer({ t.session }, "127.0.0.1", SOCKS_PORT, false).also { it.start() }
            VpnController.sharedRequests.value = 0
            if (shareOn) {
                share = ProxyServer({ t.session }, "0.0.0.0", SHARE_PORT, true) { VpnController.bumpShared() }.also { it.start() }
                VpnController.shareInfo.value = "${ProxyServer.hotspotIp() ?: "IP indisponible"}:$SHARE_PORT"
            } else VpnController.shareInfo.value = ""

            val b = Builder()
                .setSession("lelouchevpn")
                .setMtu(MTU)
                .addAddress("198.18.0.1", 32)
                .addAddress("fc00::1", 128)
                .addRoute("0.0.0.0", 0)
                .addRoute("::", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                .addDnsServer("2606:4700:4700::1111")
                .addDnsServer("2001:4860:4860::8888")
            runCatching { b.addDisallowedApplication(packageName) }   // évite la boucle de routage
            tun = b.establish() ?: throw IllegalStateException("Permission VPN refusée")

            val hevLog = File(filesDir, "hev.log")
            if (hevLog.exists()) {
                DiagLog.add("hev.log précédent : " + hevLog.readLines().takeLast(15).joinToString(" | "))
                hevLog.delete()
            }
            val yml = File(filesDir, "hev.yml").apply { writeText(hevYaml(hevLog.absolutePath)) }
            TProxyService.TProxyStartService(yml.absolutePath, tun!!.fd)
            nativeStarted = true

            startFg("Tunnel actif — ${cfg.name}")
            VpnController.state.value = VpnState.CONNECTED

            var lastUp = 0L
            var lastDown = 0L
            var tick = 0
            while (scope.isActive) {
                delay(1000)
                val u = local?.up?.get() ?: 0L
                val d = local?.down?.get() ?: 0L
                VpnController.addSample(maxOf(0, u - lastUp), maxOf(0, d - lastDown))
                lastUp = u; lastDown = d
                if (++tick % 3 == 0 && !session.isConnected) throw IOException("Session SSH perdue")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            DiagLog.add("Erreur tunnel : ${e::class.java.simpleName}: ${e.message}")
            cleanup()
            VpnController.message.value = e.message ?: e::class.java.simpleName
            VpnController.state.value = VpnState.ERROR
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** YAML conforme au schéma officiel de hev-socks5-tunnel (valeurs par défaut pour le reste). */
    private fun hevYaml(logPath: String) = """
        tunnel:
          name: tun0
          mtu: $MTU
          multi-queue: false
          ipv4: 198.18.0.1
          ipv6: 'fc00::1'
        socks5:
          port: $SOCKS_PORT
          address: 127.0.0.1
          udp: 'udp'
        misc:
          log-file: $logPath
          log-level: info
    """.trimIndent() + "\n"

    private fun cleanup() {
        if (nativeStarted) { runCatching { TProxyService.TProxyStopService() }; nativeStarted = false }
        runCatching { tun?.close() }; tun = null
        runCatching { local?.stop() }; local = null
        runCatching { share?.stop() }; share = null
        runCatching { tunnel?.disconnect() }; tunnel = null
    }

    private fun stopTunnel() {
        job?.cancel()
        cleanup()
        VpnController.state.value = VpnState.IDLE
        VpnController.shareInfo.value = ""
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() { stopTunnel() }
    override fun onDestroy() { cleanup(); scope.coroutineContext[Job]?.cancel(); super.onDestroy() }

    private fun startFg(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("vpn", "lelouchevpn", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, ArchiVpnService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, "vpn")
            .setContentTitle("lelouchevpn").setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock).setOngoing(true)
            .addAction(0, "Arrêter", stop).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    companion object {
        const val ACTION_START = "com.archivpn.app.START"
        const val ACTION_STOP = "com.archivpn.app.STOP"
        const val EXTRA_ID = "id"
        const val EXTRA_SHARE = "share"
        const val SOCKS_PORT = 1080
        const val SHARE_PORT = 8080
        const val MTU = 1500
    }
}
