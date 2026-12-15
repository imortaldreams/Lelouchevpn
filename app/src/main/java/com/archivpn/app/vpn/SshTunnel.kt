package com.archivpn.app.vpn

import com.archivpn.app.data.ConfigStore
import com.archivpn.app.domain.Proto
import com.archivpn.app.domain.ServerConfig
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory as JschSocketFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Négociation (proxy HTTP / payload / TLS-SNI) puis session SSH JSch sur la socket déjà négociée.
 * Deux garde-fous "peek" protègent le flux SSH :
 *  1) peek anti-bannière avant de sauter le corps d'une réponse HTTP ;
 *  2) peek avant d'écrire chaque requête suivante du payload.
 */
class SshTunnel(
    private val cfg: ServerConfig,
    private val store: ConfigStore,
    private val protect: (Socket) -> Unit,
) {
    private var raw: Socket? = null
    @Volatile var session: Session? = null
        private set

    fun connect(): Session {
        if (cfg.proto == Proto.DNS || cfg.proto == Proto.V2RAY) {
            throw IllegalStateException("Le moteur ${cfg.proto.label} n'est pas intégré à cet APK (voir README).")
        }
        val viaProxy = cfg.proxyHost.isNotBlank() && cfg.proxyPort > 0
        val tHost = if (viaProxy) cfg.proxyHost else cfg.host
        val tPort = if (viaProxy) cfg.proxyPort else cfg.port

        val s0 = Socket()
        protect(s0)                                   // jamais routée dans le tunnel
        s0.tcpNoDelay = true
        s0.connect(InetSocketAddress(tHost, tPort), 15_000)
        raw = s0

        var sock: Socket = s0
        if (cfg.proto == Proto.SNI) sock = tls(s0, cfg.sni.ifBlank { cfg.host }, tPort)

        val ins = PushbackInputStream(sock.getInputStream(), 16 * 1024)
        val outs = sock.getOutputStream()
        if (cfg.payload.isNotBlank()) sendPayload(sock, ins, outs)
        sock.soTimeout = 0

        val jsch = JSch()
        val s = jsch.getSession(cfg.user, cfg.host, cfg.port)
        s.setPassword(cfg.pass)
        s.setConfig("StrictHostKeyChecking", "no")          // TOFU manuel ci-dessous
        s.setConfig("PreferredAuthentications", "password,keyboard-interactive")
        s.setServerAliveInterval(20_000)
        s.setServerAliveCountMax(3)
        s.setSocketFactory(object : JschSocketFactory {
            override fun createSocket(host: String?, port: Int): Socket = sock
            override fun getInputStream(socket: Socket?): InputStream = ins
            override fun getOutputStream(socket: Socket?): OutputStream = outs
        })
        s.connect(20_000)

        // Trust-on-first-use de l'empreinte du serveur SSH
        val hp = "${cfg.host}:${cfg.port}"
        val fp = s.hostKey.getFingerPrint(jsch)
        val known = store.hostKey(hp)
        if (known == null) store.setHostKey(hp, fp)
        else if (known != fp) {
            s.disconnect()
            throw SecurityException("Empreinte SSH modifiée pour $hp (attendue $known, reçue $fp)")
        }
        session = s
        DiagLog.add("SSH connecté à $hp via ${if (viaProxy) "proxy $tHost:$tPort" else "direct"}")
        return s
    }

    fun disconnect() {
        runCatching { session?.disconnect() }
        runCatching { raw?.close() }
    }

    // ------------------------------------------------------------------ TLS / payload

    private fun tls(s: Socket, sni: String, port: Int): Socket {
        val f = SSLSocketFactory.getDefault() as SSLSocketFactory
        val ssl = f.createSocket(s, sni, port, true) as SSLSocket
        val p = ssl.sslParameters
        p.serverNames = listOf(SNIHostName(sni))
        ssl.sslParameters = p
        ssl.startHandshake()
        return ssl
    }

    private fun expand(p: String) = p
        .replace("[crlf]", "\r\n").replace("[cr]", "\r").replace("[lf]", "\n")
        .replace("[host_port]", "${cfg.host}:${cfg.port}").replace("[host]", cfg.host)
        .replace("[port]", cfg.port.toString()).replace("[method]", "CONNECT")
        .replace("\\r", "\r").replace("\\n", "\n")

    private fun sendPayload(sock: Socket, ins: PushbackInputStream, out: OutputStream) {
        val parts = cfg.payload.split("[split]").map(::expand).filter { it.isNotEmpty() }
        parts.forEachIndexed { i, part ->
            if (i > 0) {
                // (2) peek avant chaque requête suivante : données ou changement d'état déjà présents ?
                drainPending(sock, ins)
                Thread.sleep(120)
            }
            out.write(part.toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }
        consumeResponses(sock, ins, 5_000)
    }

    private fun drainPending(sock: Socket, ins: PushbackInputStream) {
        if (sock.isClosed || sock.isInputShutdown) throw java.io.IOException("Socket fermée pendant le payload")
        if (ins.available() > 0 || peek(ins, sock, 4, 80).isNotEmpty()) consumeOne(sock, ins, 2_000)
    }

    private fun consumeResponses(sock: Socket, ins: PushbackInputStream, firstWaitMs: Int) {
        var wait = firstWaitMs
        repeat(4) {
            val h = peek(ins, sock, 4, wait)
            if (h.isEmpty()) return
            if (isBanner(h)) { DiagLog.add("Bannière SSH détectée : flux préservé"); return }
            if (!consumeOne(sock, ins, wait)) return
            wait = 300
        }
    }

    /** Consomme UNE réponse HTTP (en-têtes + corps borné). Renvoie false si ce n'est pas du HTTP. */
    private fun consumeOne(sock: Socket, ins: PushbackInputStream, waitMs: Int): Boolean {
        val head = peek(ins, sock, 5, waitMs)
        if (head.isEmpty() || isBanner(head) || !String(head, Charsets.ISO_8859_1).startsWith("HTTP")) return false

        val old = sock.soTimeout
        sock.soTimeout = 3_000
        val sb = ByteArrayOutputStream()
        var win = 0
        try {
            while (sb.size() < 16 * 1024) {
                val b = ins.read()
                if (b < 0) break
                sb.write(b)
                win = (win shl 8) or b
                if (win == 0x0D0A0D0A) break
            }
        } catch (_: SocketTimeoutException) { }
        val hdr = sb.toString(Charsets.ISO_8859_1.name())
        val len = Regex("(?i)content-length:\\s*(\\d+)").find(hdr)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

        // (1) peek anti-bannière AVANT de sauter le corps : si la suite est "SSH-", on n'y touche pas.
        var left = minOf(len, 1_048_576L)
        while (left > 0) {
            val g = peek(ins, sock, 4, 400)
            if (g.isEmpty() || isBanner(g)) break
            val buf = ByteArray(minOf(left, 4096L).toInt())   // jamais plus que le reste du corps
            val r = try { ins.read(buf) } catch (_: SocketTimeoutException) { -1 }
            if (r < 0) break
            left -= r
        }
        sock.soTimeout = old
        DiagLog.add("Réponse HTTP consommée : ${hdr.lineSequence().firstOrNull()?.trim()}")
        return true
    }

    private fun isBanner(h: ByteArray) = h.size >= 4 && String(h, 0, 4, Charsets.ISO_8859_1) == "SSH-"

    /** Lit jusqu'à n octets (au moins min(n,4) si possible) puis les remet dans le flux. */
    private fun peek(ins: PushbackInputStream, sock: Socket, n: Int, waitMs: Int): ByteArray {
        val old = sock.soTimeout
        try {
            sock.soTimeout = waitMs.coerceAtLeast(1)
            val buf = ByteArray(n)
            var got = 0
            while (got < minOf(n, 4)) {
                val r = try { ins.read(buf, got, n - got) } catch (_: SocketTimeoutException) { -2 }
                if (r < 0) break
                got += r
            }
            if (got > 0) ins.unread(buf, 0, got)
            return buf.copyOf(got)
        } finally { sock.soTimeout = old }
    }
}
