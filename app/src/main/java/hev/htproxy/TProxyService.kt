package hev.htproxy

/** Pont JNI vers hev-socks5-tunnel (PKGNAME=hev/htproxy, CLSNAME=TProxyService, cf. Application.mk). */
object TProxyService {
    init { System.loadLibrary("hev-socks5-tunnel") }
    @JvmStatic external fun TProxyStartService(configPath: String, fd: Int)
    @JvmStatic external fun TProxyStopService()
    /** [txPackets, txBytes, rxPackets, rxBytes] */
    @JvmStatic external fun TProxyGetStats(): LongArray
}
