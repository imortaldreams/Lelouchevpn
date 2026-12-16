@file:OptIn(ExperimentalMaterial3Api::class)

package com.archivpn.app.ui

import android.Manifest
import android.app.Activity
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.archivpn.app.domain.Proto
import com.archivpn.app.domain.ServerConfig
import com.archivpn.app.vpn.DiagLog
import com.archivpn.app.vpn.VpnController
import com.archivpn.app.vpn.VpnState
import java.util.UUID

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home), Servers("Servers", Icons.Filled.Storage),
    Config("Config", Icons.Filled.Settings), Log("Logs", Icons.Filled.BugReport),
    Contact("Contact", Icons.Filled.Chat)
}

@Composable
fun AppRoot(vm: MainViewModel) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(Tab.Home) }

    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) vm.startVpn(ctx)
    }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS) }

    val toggle = {
        val s = VpnController.state.value
        if (s == VpnState.CONNECTED || s == VpnState.CONNECTING) vm.stopVpn(ctx)
        else {
            val p = VpnService.prepare(ctx)
            if (p != null) vpnLauncher.launch(p) else vm.startVpn(ctx)
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (tab) {
            Tab.Home -> HomeScreen(vm, onChangeLocation = { tab = Tab.Servers }, onToggle = toggle)
            Tab.Servers -> ServersScreen(vm) { tab = Tab.Home }
            Tab.Config -> ConfigAdminScreen(vm)
            Tab.Log -> LogScreen()
            Tab.Contact -> ContactScreen()
        }
        FloatingPillNav(tab, { tab = it }, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    }
}

@Composable
fun FloatingPillNav(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.shadow(12.dp, RoundedCornerShape(50)).background(Color.White, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.values().forEach { t ->
            val on = t == current
            Row(
                Modifier.background(if (on) MarioRed else Color.Transparent, CircleShape)
                    .clickable { onSelect(t) }.padding(horizontal = if (on) 14.dp else 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(t.icon, t.label, tint = if (on) Color.White else InkDark, modifier = Modifier.size(22.dp))
                if (on) { Spacer(Modifier.width(6.dp)); Text(t.label, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp) }
            }
        }
    }
}

@Composable
private fun ScreenFrame(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(SkyBlue, SkyLight, Color(0xFFD6ECFF))))) {
        Box(Modifier.fillMaxWidth().background(MarioRed).padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        }
        Box(Modifier.fillMaxWidth().height(5.dp).background(CoinYellow))
        content()
    }
}

// ------------------------------------------------------------------ SERVERS

@Composable
fun ServersScreen(vm: MainViewModel, onPicked: () -> Unit) {
    val list by vm.visible.collectAsState()
    val q by vm.query.collectAsState()
    val f by vm.filter.collectAsState()
    val sel by vm.selectedId.collectAsState()
    ScreenFrame("Servers") {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            OutlinedTextField(
                q, { vm.query.value = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Rechercher un monde…") },
                leadingIcon = { Icon(Icons.Filled.Search, null) }, shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                item { FilterChip(f == null, { vm.filter.value = null }, { Text("Tous") }) }
                items(Proto.values().toList()) { p -> FilterChip(f == p, { vm.filter.value = if (f == p) null else p }, { Text(p.label) }) }
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 100.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.id }) { s ->
                MarioCard(Modifier.clickable { vm.select(s.id); onPicked() }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.world.ifBlank { s.name }, style = MaterialTheme.typography.titleMedium, color = BrickOrange)
                            Text(s.name, fontWeight = FontWeight.Bold)
                            Text(if (s.locked) "🔒 paramètres masqués" else "${s.host}:${s.port}", fontSize = 12.sp)
                        }
                        AssistChip({}, { Text(s.proto.label) })
                        if (s.id == sel) Icon(Icons.Filled.Star, "actif", tint = CoinGold, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ CONFIG & ADMIN

@Composable
private fun F(label: String, v: String, onChange: (String) -> Unit, pw: Boolean = false) = OutlinedTextField(
    v, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = !label.startsWith("Payload"),
    visualTransformation = if (pw) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
)

@Composable
fun ConfigAdminScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val ok by vm.adminOk.collectAsState()
    val status by vm.status.collectAsState()
    val servers by vm.servers.collectAsState()
    val diag by DiagLog.lines.collectAsState()
    val ann by vm.announcement.collectAsState()
    val remote by vm.remoteUrl.collectAsState()

    var pin by remember { mutableStateOf("") }
    var exportIds by remember { mutableStateOf(setOf<String>()) }
    var targetId by remember { mutableStateOf("") }
    var lock by remember { mutableStateOf(true) }
    var annText by remember(ann) { mutableStateOf(ann) }
    var remoteText by remember(remote) { mutableStateOf(remote) }
    // formulaire serveur
    var name by remember { mutableStateOf("") }; var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("22") }; var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }; var payload by remember { mutableStateOf("") }
    var sni by remember { mutableStateOf("") }; var pHost by remember { mutableStateOf("") }
    var pPort by remember { mutableStateOf("") }; var proto by remember { mutableStateOf(Proto.SSH) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { vm.importConfig(ctx, it) } }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u ->
        u?.let { vm.exportConfig(ctx, it, exportIds, targetId.ifBlank { null }, lock) }
    }

    ScreenFrame("Config & Admin") {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 110.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                MarioCard {
                    Text("Mon AppInstanceID", style = MaterialTheme.typography.titleMedium)
                    Text(vm.appInstanceId, fontSize = 12.sp)
                    Row {
                        TextButton({ clip.setText(AnnotatedString(vm.appInstanceId)) }) { Text("Copier") }
                        TextButton({ importer.launch(arrayOf("*/*")) }) { Text("Importer un .archivpn") }
                    }
                    if (status.isNotBlank()) Text(status, color = BrickOrange, fontWeight = FontWeight.SemiBold)
                }
            }
            item {
                MarioCard {
                    Text("Diagnostic (sorties précédentes, erreurs)", style = MaterialTheme.typography.titleMedium)
                    if (diag.isEmpty()) Text("Rien à signaler.", fontSize = 12.sp)
                    diag.takeLast(12).reversed().forEach { Text(it.take(260), fontSize = 11.sp) }
                }
            }
            if (!ok) item {
                MarioCard {
                    Text(if (vm.hasPin()) "Accès administrateur" else "Créer le PIN administrateur", style = MaterialTheme.typography.titleMedium)
                    F("PIN", pin, { pin = it }, pw = true)
                    Button({ vm.adminLogin(pin); pin = "" }, Modifier.padding(top = 8.dp)) { Text("Valider") }
                }
            } else {
                item {
                    MarioCard {
                        Text("Annonce & backend", style = MaterialTheme.typography.titleMedium)
                        F("Annonce affichée sur Home", annText, { annText = it })
                        Button({ vm.setAnnouncement(annText) }) { Text("Publier") }
                        F("URL backend (JSON) – optionnel", remoteText, { remoteText = it })
                        Button({ vm.syncRemote(remoteText) }, enabled = remoteText.startsWith("http")) { Text("Synchroniser") }
                    }
                }
                item {
                    MarioCard {
                        Text("Ajouter / modifier un serveur", style = MaterialTheme.typography.titleMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(Proto.values().toList()) { p -> FilterChip(proto == p, { proto = p }, { Text(p.label) }) }
                        }
                        F("Nom (ex. World 1-1)", name, { name = it }); F("Hôte SSH", host, { host = it })
                        F("Port", port, { port = it.filter(Char::isDigit) }); F("Utilisateur", user, { user = it })
                        F("Mot de passe", pass, { pass = it }, pw = true)
                        F("Payload ([crlf] [split] [host_port])", payload, { payload = it })
                        F("SNI (mode SNI/TLS)", sni, { sni = it })
                        F("Proxy HTTP hôte (optionnel)", pHost, { pHost = it }); F("Proxy HTTP port", pPort, { pPort = it.filter(Char::isDigit) })
                        Button({
                            if (name.isNotBlank() && host.isNotBlank()) {
                                vm.upsert(ServerConfig(UUID.randomUUID().toString().take(8), name, name.uppercase(), proto, host,
                                    port.toIntOrNull() ?: 22, user, pass, payload, sni, pHost, pPort.toIntOrNull() ?: 0))
                                name = ""; host = ""; pass = ""; payload = ""
                            }
                        }, Modifier.padding(top = 8.dp)) { Text("Enregistrer") }
                    }
                }
                item {
                    MarioCard {
                        Text("Exporter des .archivpn", style = MaterialTheme.typography.titleMedium)
                        F("AppInstanceID cible (vide = fichier public)", targetId, { targetId = it.trim() })
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(lock, { lock = it }); Text("  Verrouiller (masquer les paramètres)")
                        }
                        Button({ exporter.launch("config.archivpn") }, enabled = exportIds.isNotEmpty()) { Text("Exporter la sélection") }
                    }
                }
                items(servers, key = { it.id }) { s ->
                    MarioCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(s.id in exportIds, { c -> exportIds = if (c) exportIds + s.id else exportIds - s.id })
                            Column(Modifier.weight(1f)) { Text(s.name, fontWeight = FontWeight.Bold); Text("${s.proto.label} · ${s.host}", fontSize = 12.sp) }
                            Switch(s.enabled, { vm.upsert(s.copy(enabled = it)) }, colors = SwitchDefaults.colors(checkedTrackColor = PipeGreen))
                            IconButton({ vm.delete(s.id) }) { Icon(Icons.Filled.Delete, "Supprimer", tint = MarioRedDark) }
                        }
                    }
                }
                item { TextButton({ vm.adminLogout() }) { Text("Quitter l'administration") } }
            }
        }
    }
}

// ------------------------------------------------------------------ CONTACT (exactement deux boutons)

@Composable
fun ContactScreen() {
    val uri = LocalUriHandler.current
    ScreenFrame("Contact") {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            MarioCard {
                Text("Une question ? Une config ?", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { uri.openUri("https://wa.me/237621966580?text=salut%20quel%20est%20la%20grille%20des%20prix%20des%20configurations%20%3F") },
                    colors = ButtonDefaults.buttonColors(containerColor = PipeGreen), shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth(),
                ) { Text("WHATSAPP · GRILLE DES PRIX") }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { uri.openUri("https://chat.whatsapp.com/LbdQ6H6GibvHYuJuoTKnBz?s=cl&p=i&iam=2") },
                    colors = ButtonDefaults.buttonColors(containerColor = CoinYellow, contentColor = InkDark), shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth(),
                ) { Text("REJOINDRE LE GROUPE WHATSAPP") }
            }
        }
    }
}

// ------------------------------------------------------------------ LOGS

@Composable
fun LogScreen() {
    val lines by DiagLog.lines.collectAsState()
    val clip = LocalClipboardManager.current
    ScreenFrame("Logs") {
        Row(Modifier.padding(16.dp, 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ clip.setText(AnnotatedString(lines.joinToString("\n"))) }) { Text("Copier tout") }
            OutlinedButton({ DiagLog.clear() }) { Text("Effacer") }
        }
        if (lines.isEmpty()) Text("Aucun événement.", Modifier.padding(16.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 110.dp)) {
            items(lines.reversed()) { Text(it, fontSize = 11.sp, modifier = Modifier.padding(vertical = 3.dp)) }
        }
    }
}
