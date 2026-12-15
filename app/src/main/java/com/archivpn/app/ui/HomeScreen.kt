package com.archivpn.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.archivpn.app.vpn.VpnController
import com.archivpn.app.vpn.VpnState

fun fmtRate(b: Long) = if (b >= 1_048_576) "%.1f MB/s".format(b / 1_048_576.0) else "%.0f KB/s".format(b / 1024.0)
fun fmtVol(b: Long) = if (b >= 1_073_741_824) "%.2f GB".format(b / 1_073_741_824.0) else "%.1f MB".format(b / 1_048_576.0)

@Composable
fun MarioCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    colors = CardDefaults.cardColors(containerColor = CardWhite),
    elevation = CardDefaults.cardElevation(6.dp),
    border = BorderStroke(2.dp, Color(0xFFE6E6E6)),
) { Column(Modifier.padding(16.dp), content = content) }

@Composable
fun Clouds() = Canvas(Modifier.fillMaxSize()) {
    val c = Color.White.copy(alpha = 0.55f)
    fun cloud(x: Float, y: Float, s: Float) {
        drawCircle(c, 26f * s, Offset(x, y)); drawCircle(c, 34f * s, Offset(x + 34f * s, y - 12f * s))
        drawCircle(c, 26f * s, Offset(x + 70f * s, y)); drawCircle(c, 22f * s, Offset(x + 36f * s, y + 8f * s))
    }
    cloud(size.width * 0.05f, size.height * 0.18f, 1.2f)
    cloud(size.width * 0.62f, size.height * 0.30f, 1.0f)
    cloud(size.width * 0.20f, size.height * 0.62f, 0.9f)
    cloud(size.width * 0.70f, size.height * 0.80f, 1.1f)
}

@Composable
fun HomeScreen(vm: MainViewModel, onChangeLocation: () -> Unit, onToggle: () -> Unit) {
    val state by VpnController.state.collectAsState()
    val msg by VpnController.message.collectAsState()
    val tr by VpnController.traffic.collectAsState()
    val servers by vm.servers.collectAsState()
    val sel by vm.selectedId.collectAsState()
    val share by vm.shareEnabled.collectAsState()
    val shared by VpnController.sharedRequests.collectAsState()
    val shareInfo by VpnController.shareInfo.collectAsState()
    val ann by vm.announcement.collectAsState()
    val cur = servers.firstOrNull { it.id == sel }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(SkyBlue, SkyLight, Color(0xFFD6ECFF))))) {
        Clouds()
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().background(MarioRed).padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                Text("lelouchevpn", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            }
            Box(Modifier.fillMaxWidth().height(5.dp).background(CoinYellow))
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = 96.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (ann.isNotBlank()) MarioCard { Text("📣 $ann", fontWeight = FontWeight.SemiBold) }

                Spacer(Modifier.height(4.dp))
                val label = when (state) {
                    VpnState.CONNECTING -> "CONNECTING…"
                    VpnState.CONNECTED -> "CONNECTED\nTAP TO STOP"
                    else -> "TAP TO\nCONNECT"
                }
                Box(
                    Modifier.size(210.dp).shadow(14.dp, CircleShape)
                        .background(Brush.radialGradient(listOf(Color(0xFFFF5A55), MarioRed, MarioRedDark)), CircleShape)
                        .border(8.dp, CoinGold, CircleShape).clickable(onClick = onToggle),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.PowerSettingsNew, null, tint = Color.White, modifier = Modifier.size(54.dp))
                        Text(label, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, textAlign = TextAlign.Center)
                    }
                }
                if (state == VpnState.ERROR && msg.isNotBlank()) Text("⚠ $msg", color = MarioRedDark, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)

                MarioCard {
                    Text("MUSHROOM KINGDOM", fontSize = 11.sp, color = BrickOrange, fontWeight = FontWeight.ExtraBold)
                    Text(cur?.world ?: "Aucun serveur", style = MaterialTheme.typography.titleLarge)
                    Text(cur?.let { if (it.locked) "Serveur verrouillé 🔒 · ${it.proto.label}" else "${it.host} · ${it.proto.label}" } ?: "—")
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onChangeLocation,
                        colors = ButtonDefaults.buttonColors(containerColor = CoinYellow, contentColor = InkDark),
                        shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth(),
                    ) { Text("CHANGE LOCATION") }
                }

                MarioCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Stat("SPEED", "↓ ${fmtRate(tr.downBps)}\n↑ ${fmtRate(tr.upBps)}")
                        Stat("DATA SAVED", "↓ ${fmtVol(tr.downTotal)}\n↑ ${fmtVol(tr.upTotal)}")
                        Stat("TUNNEL STATUS", when (state) {
                            VpnState.CONNECTED -> "ON ⭐"; VpnState.CONNECTING -> "…"; VpnState.ERROR -> "ERROR"; else -> "OFF"
                        })
                    }
                    TextButton(onClick = { VpnController.resetTotals() }) { Text("Réinitialiser les compteurs", color = BrickOrange) }
                }

                MarioCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Partage de connexion", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (shareInfo.isNotBlank()) "Proxy HTTP/SOCKS5 : $shareInfo · $shared requêtes"
                                else "Proxy HTTP/SOCKS5 sur le hotspot (port 8080), actif à la prochaine connexion",
                                fontSize = 12.sp,
                            )
                        }
                        Switch(checked = share, onCheckedChange = { vm.shareEnabled.value = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = PipeGreen))
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(title: String, value: String) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(title, fontSize = 10.sp, color = PipeGreenDark, fontWeight = FontWeight.ExtraBold)
    Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
}
