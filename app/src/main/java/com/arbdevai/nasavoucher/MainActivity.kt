package com.arbdevai.nasavoucher

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.arbdevai.nasavoucher.core.Engine
import com.arbdevai.nasavoucher.core.EngineState
import kotlinx.coroutines.delay

val Teal = Color(0xFF0F766E)
val Orange = Color(0xFFEA580C)
val Ink = Color(0xFF1A2E2B)
val Muted = Color(0xFF5B6F6B)
val Bg = Color(0xFFEEF2F1)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Engine.init(this)
        Engine.checkRootAsync()
        Engine.refreshUpstream()
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                val state by Engine.state.collectAsStateWithLifecycle()
                val context = LocalContext.current
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { }
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    while (true) {
                        Engine.refreshCounts()
                        Engine.refreshUpstream()
                        delay(3000)
                    }
                }
                var tab by remember { mutableIntStateOf(0) }
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Bg,
                    bottomBar = {
                        NavigationBar(containerColor = Color.White) {
                            NavigationBarItem(
                                selected = tab == 0,
                                onClick = { tab = 0 },
                                icon = { Icon(Icons.Filled.Wifi, contentDescription = "Status") },
                                label = { Text("Status", fontSize = 11.sp) }
                            )
                            NavigationBarItem(
                                selected = tab == 1,
                                onClick = { tab = 1 },
                                icon = {
                                    Icon(
                                        Icons.Filled.ConfirmationNumber,
                                        contentDescription = "Voucher"
                                    )
                                },
                                label = { Text("Voucher", fontSize = 11.sp) }
                            )
                            NavigationBarItem(
                                selected = tab == 2,
                                onClick = { tab = 2 },
                                icon = { Icon(Icons.Filled.People, contentDescription = "Online") },
                                label = { Text("Online", fontSize = 11.sp) }
                            )
                            NavigationBarItem(
                                selected = tab == 3,
                                onClick = { tab = 3 },
                                icon = { Icon(Icons.Filled.Settings, contentDescription = "Pengaturan") },
                                label = { Text("Pengaturan", fontSize = 11.sp) }
                            )
                        }
                    }
                ) { innerPadding ->
                    val screenModifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .imePadding()
                    when (tab) {
                        0 -> StatusScreen(state = state, modifier = screenModifier)
                        1 -> VoucherScreen(modifier = screenModifier)
                        2 -> OnlineScreen(modifier = screenModifier)
                        else -> SettingsScreen(modifier = screenModifier)
                    }
                }
            }
        }
    }
}

@Composable
fun StatusScreen(state: EngineState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text("NASA Voucher", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("Manajemen hotspot voucher", fontSize = 12.sp, color = Muted)
            }
            Text(
                text = when {
                    state.busy -> "Proses..."
                    state.running -> "AKTIF"
                    else -> "MATI"
                },
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (state.running) Teal else Muted
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Teal)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    "Internet cepat, bayar pakai voucher.",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    if (state.running) {
                        val ssid = state.activeSsid.ifEmpty { state.settings.ssid }
                        if (state.activeHasPassword) {
                            "SSID $ssid pakai password WiFi. Halaman login tetap jadi pagarnya."
                        } else {
                            "SSID $ssid tanpa password. Halaman login jadi pagarnya."
                        }
                    } else if (state.settings.password.isEmpty()) {
                        "SSID ${state.settings.ssid} tanpa password. Halaman login jadi pagarnya."
                    } else {
                        "SSID ${state.settings.ssid} pakai password WiFi. " +
                            "Halaman login tetap jadi pagarnya."
                    },
                    fontSize = 12.sp,
                    color = Color(0xFFD7ECE8)
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                InfoRow(
                    "Root",
                    when (state.rootOk) {
                        true -> "Tersedia"
                        false -> "Tidak tersedia (wajib Magisk)"
                        null -> "Mengecek..."
                    }
                )
                InfoRow("Upstream", state.upstream)
                InfoRow(
                    "Hotspot (SSID)",
                    if (state.running) {
                        state.activeSsid.ifEmpty { state.settings.ssid }
                    } else {
                        state.settings.ssid
                    }
                )
                InfoRow("Gateway", if (state.gateway.isEmpty()) "-" else state.gateway)
                InfoRow("Subnet", if (state.subnet.isEmpty()) "-" else state.subnet)
                InfoRow(
                    "Port portal",
                    (if (state.running && state.activePort > 0) {
                        state.activePort
                    } else {
                        state.settings.port
                    }).toString()
                )
                InfoRow("Online", state.online.toString())
                InfoRow(
                    "Limit download",
                    if (state.bwMbps > 0) "${state.bwMbps} Mbps per HP" else "Tanpa batas"
                )
                if (!state.hasUpstream && !state.running) {
                    Text(
                        "Tidak ada upstream terdeteksi. Hotspot tetap bisa dinyalakan, " +
                            "tapi pembeli tidak dapat internet sampai WiFi atau data seluler nyala.",
                        fontSize = 12.sp,
                        color = Orange
                    )
                }
                if (state.message.isNotEmpty()) {
                    Text(state.message, fontSize = 12.sp, color = Muted)
                }
                if (state.error.isNotEmpty()) {
                    Text(state.error, fontSize = 12.sp, color = Color(0xFFB91C1C))
                }
                Spacer(modifier = Modifier.height(4.dp))
                if (state.running) {
                    Button(
                        onClick = { Engine.stop() },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB91C1C))
                    ) {
                        Text(if (state.busy) "Mematikan..." else "Stop Hotspot", fontSize = 15.sp)
                    }
                } else {
                    Button(
                        onClick = { Engine.start() },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Orange)
                    ) {
                        Text(if (state.busy) "Menyalakan..." else "Start Hotspot", fontSize = 15.sp)
                    }
                }
                if (state.running && state.gateway.isNotEmpty()) {
                    val adminPort =
                        if (state.activePort > 0) state.activePort else state.settings.port
                    val adminUrl =
                        "http://${state.gateway}:$adminPort/admin?token=${state.adminToken}"
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("admin", adminUrl))
                            Toast.makeText(context, "Link admin disalin", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Salin Link Admin Web", fontSize = 13.sp, color = Teal)
                    }
                    Text(
                        "Link admin berisi token rahasia. Jangan sebarkan ke pembeli.",
                        fontSize = 11.sp,
                        color = Muted
                    )
                }
            }
        }

        Text(
            "Jangan toggle WiFi atau mode pesawat saat hotspot jalan. " +
                "Untuk paket data: matikan WiFi, nyalakan data seluler, lalu Start.",
            fontSize = 11.sp,
            color = Muted,
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(12.dp)
        )
    }
}

@Composable
fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, fontSize = 12.sp, color = Muted, modifier = Modifier.weight(1f))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    }
}
