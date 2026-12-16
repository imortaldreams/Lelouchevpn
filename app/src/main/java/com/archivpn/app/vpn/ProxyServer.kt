package com.archivpn.app.vpn

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.Session
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Serveur SOCKS5 (CONNECT + UDP ASSOCIATE pour le DNS) et, si allowHttp, proxy HTTP/CONNECT,
 * qui relaie via des canaux SSH direct-tcpip.
 * - instance locale 127.0.0.1:1080 -> cible de hev-socks5-tunnel
 * - instance hotspot 0.0.0.0:8080 -> partage de connexion
 */
class ProxyServer(
    private val session: () -> Session?,
    private val bind: String,
    private val port: Int,
    private val allowHttp: Boolean,
    private val onRequest: (() -> Unit)? = null,
) {
    private val pool = Executors.newCachedThreadPool()
    private var server: ServerSocket? = null
    @Volatile private var running = false
    val up = AtomicLong()      // octets client -> SSH
    val down = AtomicLong()    // octets SSH -> client

    fun start() {
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(bind, port), 128)
        server = ss
        running = true
        pool.execute {
            while (running) {
                try {
                    val c = ss.accept()
                    c.tcpNoDelay = true
                    pool.execute { handle(c) }
                } catch (e: IOException) { if (!running) break }
            }
        }
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        pool.shutdownNow()
    }

    private class Remote(val ch: ChannelDirectTCPIP, val inp: InputStream, val out: OutputStream)

    private fun open(host: String, port: Int): Remote {
        val s = session() ?: throw IOException("Session SSH indisponible")
        val ch = s.openChannel("direct-tcpip") as ChannelDirectTCPIP
        ch.setHost(host); ch.setPort(port)
        val i = ch.inputStream
        val o = ch.outputStream
        ch.connect(10_000)
        return Remote(ch, i, o)
    }

    private fun pipe(a: InputStream, b: OutputStream, counter: AtomicLong) {
        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val n = a.read(buf)
                if (n < 0) break
                b.write(buf, 0, n); b.flush()
                counter.addAndGet(n.toLong())
            }
        } catch (_: IOException) { }
    }

    private fun relay(c: Socket, ins: InputStream, r: Remote) {
        val t = Thread { pipe(ins, r.out, up); runCatching { r.out.close() } }
        t.isDaemon = true; t.start()
        pipe(r.inp, c.getOutputStream(), down)
        runCatching { c.close() }; runCatching { r.ch.disconnect() }
    }

    private fun handle(c: Socket) {
        try {
            val ins = BufferedInputStream(c.getInputStream())
            ins.mark(1)
            val first = ins.read()
            if (first < 0) { c.close(); return }
            ins.reset()
            if (first == 5) socks(c, ins) else if (allowHttp) http(c, ins) else c.close()
        } catch (e: Exception) { runCatching { c.close() } }
    }

    // ---------------------------------------------------------------- SOCKS5

    private fun readFully(i: InputStream, n: Int): ByteArray {
        val b = ByteArray(n); var off = 0
        while (off < n) { val r = i.read(b, off, n - off); if (r < 0) throw IOException("EOF"); off += r }
        return b
    }

    private fun reply(out: OutputStream, code: Int, ip: ByteArray = byteArrayOf(0, 0, 0, 0), port: Int = 0) {
        out.write(byteArrayOf(5, code.toByte(), 0, 1) + ip + byteArrayOf((port shr 8).toByte(), port.toByte()))
        out.flush()
    }

    private fun readAddr(i: InputStream, atyp: Int): String = when (atyp) {
        1 -> InetAddress.getByAddress(readFully(i, 4)).hostAddress!!
        3 -> String(readFully(i, i.read()), Charsets.ISO_8859_1)
        4 -> InetAddress.getByAddress(readFully(i, 16)).hostAddress!!.substringBefore('%')
        else -> throw IOException("ATYP $atyp")
    }

    private fun socks(c: Socket, ins: InputStream) {
        val out = c.getOutputStream()
        readFully(ins, 1)                                   // VER
        readFully(ins, ins.read())                          // méthodes
        out.write(byteArrayOf(5, 0)); out.flush()
        val h = readFully(ins, 4)
        val host = readAddr(ins, h[3].toInt())
        val p = readFully(ins, 2)
        val dport = ((p[0].toInt() and 0xFF) shl 8) or (p[1].toInt() and 0xFF)
        when (h[1].toInt()) {
            1 -> {
                val r = try { open(host, dport) } catch (e: Exception) { reply(out, 4); c.close(); return }
                reply(out, 0)
                onRequest?.invoke()
                relay(c, ins, r)
            }
            3 -> udpAssociate(c, ins, out)
            else -> { reply(out, 7); c.close() }
        }
    }

    /** UDP ASSOCIATE : seul le DNS (port 53) est relayé, converti en DNS-over-TCP à travers SSH. */
    private fun udpAssociate(c: Socket, ins: InputStream, out: OutputStream) {
        val ds = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        reply(out, 0, byteArrayOf(127, 0, 0, 1), ds.localPort)
        pool.execute {
            val buf = ByteArray(4096)
            while (!ds.isClosed) {
                val pk = DatagramPacket(buf, buf.size)
                try { ds.receive(pk) } catch (e: IOException) { break }
                val data = pk.data.copyOfRange(pk.offset, pk.offset + pk.length)
                val addr = pk.address; val prt = pk.port
                pool.execute { runCatching { dnsOverSsh(ds, data, addr, prt) } }
            }
        }
        try { while (ins.read() >= 0) { /* contrôle TCP ouvert */ } } catch (_: IOException) { }
        ds.close(); c.close()
    }

    private fun dnsOverSsh(ds: DatagramSocket, d: ByteArray, to: InetAddress, toPort: Int) {
        if (d.size < 10 || d[2].toInt() != 0) return                       // pas de fragmentation
        val atyp = d[3].toInt()
        val hdr = when (atyp) { 1 -> 10; 4 -> 22; 3 -> 7 + (d[4].toInt() and 0xFF); else -> return }
        val bi = java.io.ByteArrayInputStream(d, 4, d.size - 4)
        val host = readAddr(bi, atyp)
        val dport = ((bi.read() shl 8) or bi.read())
        if (dport != 53) return
        val q = d.copyOfRange(hdr, d.size)
        val f = pool.submit(Callable<ByteArray?> {
            val r = open(host, 53)
            try {
                r.out.write(byteArrayOf((q.size shr 8).toByte(), q.size.toByte()) + q); r.out.flush()
                val l = readFully(r.inp, 2)
                readFully(r.inp, ((l[0].toInt() and 0xFF) shl 8) or (l[1].toInt() and 0xFF))
            } finally { r.ch.disconnect() }
        })
        val body = try { f.get(5, TimeUnit.SECONDS) } catch (e: Exception) { f.cancel(true); null } ?: return
        val resp = d.copyOfRange(0, hdr) + body
        ds.send(DatagramPacket(resp, resp.size, to, toPort))
    }

    // ---------------------------------------------------------------- HTTP

    private fun http(c: Socket, ins: InputStream) {
        val sb = ByteArrayOutputStream(); var win = 0
        while (sb.size() < 16 * 1024) {
            val b = ins.read(); if (b < 0) { c.close(); return }
            sb.write(b); win = (win shl 8) or b
            if (win == 0x0D0A0D0A) break
        }
        val lines = sb.toString(Charsets.ISO_8859_1.name()).split("\r\n")
        val (method, target, ver) = lines[0].split(" ").let { Triple(it[0], it[1], it.getOrElse(2) { "HTTP/1.1" }) }
        val out = c.getOutputStream()
        try {
            if (method.equals("CONNECT", true)) {
                val r = open(target.substringBeforeLast(':'), target.substringAfterLast(':').toInt())
                out.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray()); out.flush()
                onRequest?.invoke()
                relay(c, ins, r)
            } else {
                val u = java.net.URI(target)
                val r = open(u.host, if (u.port > 0) u.port else 80)
                val path = (u.rawPath.ifEmpty { "/" }) + (u.rawQuery?.let { "?$it" } ?: "")
                val rebuilt = buildString {
                    append("$method $path $ver\r\n")
                    lines.drop(1).filter { it.isNotEmpty() && !it.startsWith("Proxy-", true) }.forEach { append(it).append("\r\n") }
                    append("\r\n")
                }
                r.out.write(rebuilt.toByteArray(Charsets.ISO_8859_1)); r.out.flush()
                onRequest?.invoke()
                relay(c, ins, r)
            }
        } catch (e: Exception) {
            runCatching { out.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray()) }
            c.close()
        }
    }

    companion object {
        fun hotspotIp(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && listOf("wlan", "ap", "swlan", "rndis", "eth").any { p -> it.name.startsWith(p) } }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address }?.hostAddress
        }.getOrNull()
    }
}
