package com.archivpn.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.archivpn.app.data.AdminAuth
import com.archivpn.app.data.ConfigCrypto
import com.archivpn.app.data.ConfigStore
import com.archivpn.app.data.RemoteSync
import com.archivpn.app.data.Secure
import com.archivpn.app.domain.Proto
import com.archivpn.app.domain.ServerConfig
import com.archivpn.app.vpn.ArchiVpnService
import com.archivpn.app.vpn.DiagLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ConfigStore(app)
    private val auth = AdminAuth(app)
    val appInstanceId: String = Secure.appInstanceId(app)

    val servers = MutableStateFlow(store.load())
    val selectedId = MutableStateFlow(store.selectedId() ?: servers.value.firstOrNull()?.id)
    val query = MutableStateFlow("")
    val filter = MutableStateFlow<Proto?>(null)
    val shareEnabled = MutableStateFlow(false)
    val announcement = MutableStateFlow(store.announcement())
    val remoteUrl = MutableStateFlow(store.remoteUrl())
    val adminOk = MutableStateFlow(false)
    val status = MutableStateFlow("")

    val visible = combine(servers, query, filter) { l, q, f ->
        l.filter { it.enabled && (f == null || it.proto == f) && (q.isBlank() || it.name.contains(q, true) || it.world.contains(q, true)) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, servers.value)

    fun hasPin() = auth.hasPin()
    fun adminLogin(pin: String) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            try {
                if (!auth.hasPin()) {
                    if (pin.length >= 4) { auth.setPin(pin); adminOk.value = true } else status.value = "PIN : 4 caractères minimum"
                } else {
                    val ok = auth.verify(pin)
                    adminOk.value = ok
                    if (!ok) status.value = "PIN incorrect ou verrouillé (30 s)"
                }
            } catch (e: Throwable) {
                DiagLog.add("Erreur admin : ${e::class.java.simpleName}: ${e.message}")
                status.value = "Erreur admin : ${e.message ?: e::class.java.simpleName}"
            }
        }
    }
    fun adminLogout() { adminOk.value = false }

    fun select(id: String) { selectedId.value = id; store.setSelected(id) }
    private fun persist(l: List<ServerConfig>) { servers.value = l; store.save(l) }
    fun upsert(s: ServerConfig) = persist(servers.value.filterNot { it.id == s.id } + s)
    fun delete(id: String) = persist(servers.value.filterNot { it.id == id })
    fun setAnnouncement(s: String) { announcement.value = s; store.setAnnouncement(s) }

    fun importConfig(ctx: Context, uri: Uri) {
        runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val list = ServerConfig.listFromJson(ConfigCrypto.decrypt(bytes, appInstanceId))
            persist(servers.value.filterNot { o -> list.any { it.id == o.id } } + list)
            status.value = "${list.size} configuration(s) importée(s)"
        }.onFailure { status.value = it.message ?: "Import impossible"; DiagLog.add("Import .archivpn : ${it.message}") }
    }

    fun exportConfig(ctx: Context, uri: Uri, ids: Set<String>, targetId: String?, lock: Boolean) {
        runCatching {
            val l = servers.value.filter { it.id in ids }.map { it.copy(locked = lock, target = targetId) }
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(ConfigCrypto.encrypt(ServerConfig.listToJson(l), targetId)) }
            status.value = "Fichier .archivpn exporté"
        }.onFailure { status.value = it.message ?: "Export impossible" }
    }

    fun syncRemote(url: String) {
        remoteUrl.value = url; store.setRemoteUrl(url)
        viewModelScope.launch {
            runCatching { RemoteSync.fetch(url) }
                .onSuccess { persist(it); status.value = "${it.size} serveur(s) synchronisé(s)" }
                .onFailure { status.value = "Sync impossible (cache local conservé) : ${it.message}" }
        }
    }

    fun startVpn(ctx: Context) {
        val i = Intent(ctx, ArchiVpnService::class.java).setAction(ArchiVpnService.ACTION_START)
            .putExtra(ArchiVpnService.EXTRA_ID, selectedId.value)
            .putExtra(ArchiVpnService.EXTRA_SHARE, shareEnabled.value)
        ContextCompat.startForegroundService(ctx, i)
    }

    fun stopVpn(ctx: Context) {
        ctx.startService(Intent(ctx, ArchiVpnService::class.java).setAction(ArchiVpnService.ACTION_STOP))
    }
}
