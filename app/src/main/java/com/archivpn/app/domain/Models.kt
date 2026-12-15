package com.archivpn.app.domain

import org.json.JSONArray
import org.json.JSONObject

enum class Proto(val label: String) {
    SSH("SSH Payload"), HTTP("TCP/HTTP"), SNI("SNI/TLS"), DNS("DNS"), V2RAY("V2Ray")
}

data class ServerConfig(
    val id: String,
    val name: String,
    val world: String,
    val proto: Proto,
    val host: String,
    val port: Int,
    val user: String,
    val pass: String,
    val payload: String = "",
    val sni: String = "",
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    val locked: Boolean = false,
    val target: String? = null,
    val enabled: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("world", world); put("proto", proto.name)
        put("host", host); put("port", port); put("user", user); put("pass", pass)
        put("payload", payload); put("sni", sni); put("proxyHost", proxyHost); put("proxyPort", proxyPort)
        put("locked", locked); put("enabled", enabled)
        target?.let { put("target", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = ServerConfig(
            id = o.getString("id"), name = o.getString("name"), world = o.optString("world", ""),
            proto = runCatching { Proto.valueOf(o.optString("proto", "SSH")) }.getOrDefault(Proto.SSH),
            host = o.getString("host"), port = o.optInt("port", 22),
            user = o.optString("user"), pass = o.optString("pass"),
            payload = o.optString("payload"), sni = o.optString("sni"),
            proxyHost = o.optString("proxyHost"), proxyPort = o.optInt("proxyPort"),
            locked = o.optBoolean("locked"), target = o.optString("target").ifBlank { null },
            enabled = o.optBoolean("enabled", true),
        )

        fun listToJson(l: List<ServerConfig>): String = JSONArray(l.map { it.toJson() }).toString()
        fun listFromJson(s: String): List<ServerConfig> {
            val a = JSONArray(s)
            return (0 until a.length()).map { fromJson(a.getJSONObject(it)) }
        }
    }
}
