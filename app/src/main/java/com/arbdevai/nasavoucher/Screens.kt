package com.arbdevai.nasavoucher

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arbdevai.nasavoucher.core.Engine
import com.arbdevai.nasavoucher.core.SessionInfo
import com.arbdevai.nasavoucher.core.TimeFmt
import com.arbdevai.nasavoucher.core.Voucher
import kotlinx.coroutines.delay

fun formatDuration(minutes: Double): String {
    return when {
        minutes < 1.0 -> "${Math.round(minutes * 60)} detik"
        minutes >= 1440.0 -> "${trimNum(minutes / 1440.0)} hari"
        minutes >= 60.0 -> "${trimNum(minutes / 60.0)} jam"
        else -> "${trimNum(minutes)} mnt"
    }
}

private fun trimNum(value: Double): String {
    return if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
}

fun remainingText(expiresAt: String): String {
    val ms = TimeFmt.parseMillis(expiresAt) - System.currentTimeMillis()
    if (ms <= 0) return "habis"
    val seconds = ms / 1000
    return when {
        seconds < 60 -> "$seconds detik lagi"
        seconds < 3600 -> "${seconds / 60} mnt lagi"
        else -> "${seconds / 3600} jam ${(seconds % 3600) / 60} mnt lagi"
    }
}

fun voucherStatus(voucher: Voucher): String {
    if (voucher.usedAt == null) return "Belum dipakai"
    val exp = voucher.expiresAt
    return if (exp != null && TimeFmt.parseMillis(exp) > System.currentTimeMillis()) {
        "Aktif | ${voucher.usedIp ?: "-"} | ${remainingText(exp)}"
    } else {
        "Expired"
    }
}

private fun copyText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Disalin", Toast.LENGTH_SHORT).show()
}

@Composable
fun ScreenTitle(title: String, subtitle: String) {
    Column {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text(subtitle, fontSize = 12.sp, color = Muted)
    }
}

@Composable
fun VoucherScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val options = listOf(
        "10 detik" to (10.0 / 60.0),
        "1 jam" to 60.0,
        "3 jam" to 180.0,
        "6 jam" to 360.0,
        "1 hari" to 1440.0
    )
    var selected by remember { mutableIntStateOf(2) }
    var count by remember { mutableIntStateOf(5) }
    var newCodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var vouchers by remember { mutableStateOf<List<Voucher>>(emptyList()) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var deleteTarget by remember { mutableStateOf<Voucher?>(null) }

    LaunchedEffect(refreshTick) {
        vouchers = Engine.requireDb().listVouchers(100)
        delay(3000)
        refreshTick++
    }

    if (deleteTarget != null) {
        val target = deleteTarget!!
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Hapus voucher?") },
            text = { Text("Voucher ${target.code} akan dihapus permanen.") },
            confirmButton = {
                TextButton(onClick = {
                    Engine.deleteVoucher(target.code)
                    deleteTarget = null
                    refreshTick++
                }) { Text("Hapus", color = Color(0xFFB91C1C)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Batal") }
            }
        )
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("Voucher", "Buat kode dan lihat stok yang siap jual.")

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Buat Voucher Baru", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text(
                    "Kode dibuat otomatis: NASA + 4 karakter, tanpa tanda strip.",
                    fontSize = 12.sp,
                    color = Muted
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    options.forEachIndexed { index, option ->
                        FilterChip(
                            selected = selected == index,
                            onClick = { selected = index },
                            label = { Text(option.first, fontSize = 11.sp) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Jumlah: $count",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                        modifier = Modifier
                            .weight(1f)
                            .padding(top = 10.dp)
                    )
                    OutlinedButton(onClick = { if (count > 1) count-- }) {
                        Text("-", color = Teal)
                    }
                    OutlinedButton(onClick = { if (count < 20) count++ }) {
                        Text("+", color = Teal)
                    }
                }
                Button(
                    onClick = {
                        newCodes = Engine.requireDb().createVouchers(options[selected].second, count)
                        Engine.refreshCounts()
                        refreshTick++
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Orange)
                ) {
                    Text("Buat $count Voucher", fontSize = 14.sp)
                }
                if (newCodes.isNotEmpty()) {
                    Text("Kode baru:", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text(
                        newCodes.joinToString("   "),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Teal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Bg)
                            .padding(10.dp)
                    )
                    OutlinedButton(
                        onClick = { copyText(context, "voucher", newCodes.joinToString("\n")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Salin Semua Kode", fontSize = 13.sp, color = Teal)
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Daftar Voucher",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Ink,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${vouchers.count { it.usedAt == null }} siap jual",
                        fontSize = 12.sp,
                        color = Muted
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (vouchers.isEmpty()) {
                    Text("Belum ada voucher. Buat dulu di atas.", fontSize = 12.sp, color = Muted)
                } else {
                    vouchers.forEachIndexed { index, voucher ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 7.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    voucher.code,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Ink
                                )
                                Text(
                                    "${formatDuration(voucher.durationMinutes)} | ${voucherStatus(voucher)}",
                                    fontSize = 11.sp,
                                    color = Muted
                                )
                            }
                            OutlinedButton(
                                onClick = { copyText(context, "voucher", voucher.code) }
                            ) {
                                Text("Salin", fontSize = 11.sp, color = Teal)
                            }
                            if (voucher.usedAt == null) {
                                Spacer(modifier = Modifier.padding(horizontal = 2.dp))
                                OutlinedButton(onClick = { deleteTarget = voucher }) {
                                    Text("Hapus", fontSize = 11.sp, color = Color(0xFFB91C1C))
                                }
                            }
                        }
                        if (index < vouchers.lastIndex) {
                            HorizontalDivider(color = Bg)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OnlineScreen(modifier: Modifier = Modifier) {
    var sessions by remember { mutableStateOf<List<SessionInfo>>(emptyList()) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var revokeTarget by remember { mutableStateOf<SessionInfo?>(null) }

    LaunchedEffect(refreshTick) {
        sessions = Engine.requireDb().listSessions()
        delay(3000)
        refreshTick++
    }

    if (revokeTarget != null) {
        val target = revokeTarget!!
        AlertDialog(
            onDismissRequest = { revokeTarget = null },
            title = { Text("Putuskan perangkat ini?") },
            text = {
                Text(
                    "${target.ip} (${target.code}) langsung kehilangan internet " +
                        "dan vouchernya hangus."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    Engine.revoke(target.ip, target.code)
                    revokeTarget = null
                    refreshTick++
                }) { Text("Putuskan", color = Color(0xFFB91C1C)) }
            },
            dismissButton = {
                TextButton(onClick = { revokeTarget = null }) { Text("Batal") }
            }
        )
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("Online Sekarang", "Perangkat yang sedang internetan lewat voucher.")
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                if (sessions.isEmpty()) {
                    Text("Belum ada yang online.", fontSize = 12.sp, color = Muted)
                } else {
                    sessions.forEachIndexed { index, session ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 7.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    session.ip,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Ink
                                )
                                Text(
                                    "${session.code} | ${remainingText(session.expiresAt)}",
                                    fontSize = 11.sp,
                                    color = Muted
                                )
                                Text(
                                    "Sampai ${session.expiresAt}",
                                    fontSize = 11.sp,
                                    color = Muted
                                )
                            }
                            OutlinedButton(onClick = { revokeTarget = session }) {
                                Text("Putuskan", fontSize = 11.sp, color = Color(0xFFB91C1C))
                            }
                        }
                        if (index < sessions.lastIndex) {
                            HorizontalDivider(color = Bg)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    val options = listOf(
        0 to "Tanpa batas",
        1 to "1 Mbps",
        2 to "2 Mbps",
        5 to "5 Mbps",
        10 to "10 Mbps"
    )
    var current by remember { mutableIntStateOf(Engine.requireDb().bwLimit()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("Pengaturan", "Batas kecepatan download per HP yang login.")
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Pilihan langsung berlaku ke semua yang sedang online.",
                    fontSize = 12.sp,
                    color = Muted
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    options.forEach { option ->
                        FilterChip(
                            selected = current == option.first,
                            onClick = {
                                current = option.first
                                Engine.setBwLimit(option.first)
                            },
                            label = { Text(option.second, fontSize = 11.sp) }
                        )
                    }
                }
                Text(
                    if (current > 0) {
                        "Saat ini: tiap HP dibatasi $current Mbps download."
                    } else {
                        "Saat ini: tanpa batas kecepatan."
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Ink
                )
                HorizontalDivider(color = Bg)
                Text(
                    "Upload tidak bisa dibatasi di HP ini. Driver WiFi menolak " +
                        "pembatasan arah upload, sudah dites. Yang dibatasi hanya download, " +
                        "yang memang paling banyak dipakai pembeli.",
                    fontSize = 12.sp,
                    color = Muted
                )
                Text(
                    "Harga di halaman login masih contoh: Rp2.000/1 jam, " +
                        "Rp5.000/3 jam, Rp10.000/1 hari.",
                    fontSize = 12.sp,
                    color = Muted
                )
            }
        }
    }
}
