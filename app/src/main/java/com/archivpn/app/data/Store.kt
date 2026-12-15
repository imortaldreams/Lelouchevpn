package com.archivpn.app.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.archivpn.app.domain.Proto
import com.archivpn.app.domain.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object Secure {
    @Volatile private var cached: SharedPreferences? = null
    fun prefs(ctx: Context): SharedPreferences = cached ?: synchronized(this) {
        cached ?: run {
            val mk = MasterKey.Builder(ctx.applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                ctx.applicationContext, "lelouche_secure", mk,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.also { cached = it }
    }

    /** UUID persistant, stocké chiffré (Keystore). */
    fun appInstanceId(ctx: Context): String {
        val p = prefs(ctx)
        return p.getString("aid", null) ?: UUID.randomUUID().toString().also { p.edit().putString("aid", it).apply() }
    }
}

class ConfigStore(ctx: Context) {
    private val p = Secure.prefs(ctx)

    fun load(): List<ServerConfig> =
        runCatching { ServerConfig.listFromJson(p.getString("servers", "") ?: "") }.getOrNull()
            ?.takeIf { it.isNotEmpty() } ?: seed().also { save(it) }

    fun save(l: List<ServerConfig>) = p.edit().putString("servers", ServerConfig.listToJson(l)).apply()
    fun selectedId(): String? = p.getString("selected", null)
    fun setSelected(id: String?) = p.edit().putString("selected", id).apply()
    fun announcement(): String = p.getString("announce", "") ?: ""
    fun setAnnouncement(s: String) = p.edit().putString("announce", s).apply()
    fun remoteUrl(): String = p.getString("remote_url", "") ?: ""
    fun setRemoteUrl(s: String) = p.edit().putString("remote_url", s).apply()
    fun hostKey(hp: String): String? = p.getString("hk_$hp", null)
    fun setHostKey(hp: String, fp: String) = p.edit().putString("hk_$hp", fp).apply()

    private fun seed() = listOf(
        ServerConfig("w11", "World 1-1", "WORLD 1-1", Proto.SSH, "ssh.example.com", 22, "user", "pass",
            payload = "GET / HTTP/1.1[crlf]Host: example.com[crlf]Upgrade: websocket[crlf][crlf]"),
        ServerConfig("w12", "World 1-2", "WORLD 1-2", Proto.HTTP, "ssh.example.com", 22, "user", "pass",
            payload = "CONNECT [host_port] HTTP/1.1[crlf]Host: [host][crlf][crlf]", proxyHost = "proxy.example.com", proxyPort = 8080),
        ServerConfig("w21", "World 2-1", "WORLD 2-1", Proto.SNI, "ssh.example.com", 443, "user", "pass", sni = "cdn.example.com"),
    )
}

object ConfigCrypto {
    private val MAGIC = "ARCHI1".toByteArray()
    private const val PUBLIC = "lelouchevpn-public-v1"

    private fun key(pass: String, salt: ByteArray): SecretKeySpec {
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pass.toCharArray(), salt, 120_000, 256)).encoded
        return SecretKeySpec(k, "AES")
    }

    /** target == null : fichier public ; sinon lié à l'AppInstanceID cible (AES-256-GCM). */
    fun encrypt(json: String, target: String?): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(target ?: PUBLIC, salt), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC)
        return MAGIC + byteArrayOf(if (target != null) 1 else 0) + salt + iv + c.doFinal(json.toByteArray())
    }

    fun decrypt(data: ByteArray, myId: String): String {
        require(data.size > 6 + 1 + 16 + 12 + 16 && data.copyOfRange(0, 6).contentEquals(MAGIC)) { "Fichier .archivpn invalide" }
        val bound = data[6].toInt() == 1
        val salt = data.copyOfRange(7, 23)
        val iv = data.copyOfRange(23, 35)
        val ct = data.copyOfRange(35, data.size)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(if (bound) myId else PUBLIC, salt), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC)
        return try { String(c.doFinal(ct)) } catch (e: AEADBadTagException) {
            throw IllegalStateException(if (bound) "Ce fichier est lié à une autre installation" else "Fichier corrompu")
        }
    }
}

class AdminAuth(ctx: Context) {
    private val p = Secure.prefs(ctx)
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun hash(pin: String, salt: ByteArray) = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 100_000, 256)).encoded

    fun hasPin() = p.contains("pin_hash")
    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        p.edit().putString("pin_salt", b64(salt)).putString("pin_hash", b64(hash(pin, salt))).apply()
    }

    fun verify(pin: String): Boolean {
        val now = System.currentTimeMillis()
        if (now < p.getLong("lock_until", 0)) return false
        val salt = Base64.decode(p.getString("pin_salt", "") ?: "", Base64.NO_WRAP)
        val stored = Base64.decode(p.getString("pin_hash", "") ?: "", Base64.NO_WRAP)
        val ok = MessageDigest.isEqual(hash(pin, salt), stored)
        if (ok) p.edit().putInt("fails", 0).apply() else {
            val f = p.getInt("fails", 0) + 1
            p.edit().putInt("fails", f).putLong("lock_until", if (f >= 5) now + 30_000 else 0).apply()
        }
        return ok
    }
}

object RemoteSync {
    /** Backend optionnel : GET JSON (tableau de serveurs). Le cache local est géré par l'appelant. */
    suspend fun fetch(url: String): List<ServerConfig> = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        try { ServerConfig.listFromJson(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    }
}
