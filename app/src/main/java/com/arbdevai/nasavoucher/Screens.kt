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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
import com.arbdevai.nasavoucher.core.HotspotSettings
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
                    "Kode dibuat otomatis: ${Engine.settings().prefix} + 4 karakter, " +
                        "tanpa tanda strip. Prefix bisa diubah di Pengaturan.",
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
private fun SettingField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    showPassword: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            visualTransformation = if (password && !showPassword) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = Ink)
        )
        if (hint.isNotEmpty()) {
            Text(hint, fontSize = 11.sp, color = Muted)
        }
    }
}

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bwOptions = listOf(
        0 to "Tanpa batas",
        1 to "1 Mbps",
        2 to "2 Mbps",
        5 to "5 Mbps",
        10 to "10 Mbps"
    )
    var currentBw by remember { mutableIntStateOf(Engine.requireDb().bwLimit()) }

    // Nilai form dimuat sekali dari pengaturan tersimpan.
    val initial = remember { Engine.settings() }
    var ssid by remember { mutableStateOf(initial.ssid) }
    var portText by remember { mutableStateOf(initial.port.toString()) }
    var prefix by remember { mutableStateOf(initial.prefix) }
    var brand by remember { mutableStateOf(initial.brand) }
    var price1Text by remember { mutableStateOf(initial.price1Hour.toString()) }
    var price3Text by remember { mutableStateOf(initial.price3Hours.toString()) }
    var price1dText by remember { mutableStateOf(initial.price1Day.toString()) }
    var password by remember { mutableStateOf(initial.password) }
    var showPassword by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf("") }
    var savedMessage by remember { mutableStateOf("") }

    fun digitsOnly(text: String, maxLength: Int): String =
        text.filter { it.isDigit() }.take(maxLength)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("Pengaturan", "Nama hotspot, port, kode, brand, harga, dan limit.")

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Hotspot", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text(
                    "Nama hotspot, password, dan port berlaku saat Start berikutnya. " +
                        "Hotspot yang sedang jalan tidak berubah.",
                    fontSize = 12.sp,
                    color = Muted
                )
                SettingField(
                    label = "Nama hotspot (SSID)",
                    value = ssid,
                    onValueChange = { ssid = it.take(32); savedMessage = "" },
                    hint = "Maksimal 32 karakter. Ini nama WiFi yang dilihat pembeli."
                )
                SettingField(
                    label = "Password hotspot (opsional)",
                    value = password,
                    onValueChange = { password = it; savedMessage = "" },
                    hint = "Kosong = hotspot terbuka, pembeli langsung ke halaman login. " +
                        "Kalau diisi, minimal 8 karakter.",
                    password = true,
                    showPassword = showPassword
                )
                OutlinedButton(onClick = { showPassword = !showPassword }) {
                    Text(
                        if (showPassword) "Sembunyikan password" else "Tampilkan password",
                        fontSize = 12.sp,
                        color = Teal
                    )
                }
                SettingField(
                    label = "Port portal",
                    value = portText,
                    onValueChange = { portText = digitsOnly(it, 5); savedMessage = "" },
                    hint = "Antara 1024 dan 65535. Ganti kalau port sedang dipakai " +
                        "aplikasi/server lain, contoh 8888.",
                    keyboardType = KeyboardType.Number
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Voucher & Portal", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text(
                    "Prefix, nama brand, dan harga berlaku langsung setelah disimpan. " +
                        "Kode lama tetap bisa dipakai.",
                    fontSize = 12.sp,
                    color = Muted
                )
                SettingField(
                    label = "Prefix kode voucher",
                    value = prefix,
                    onValueChange = {
                        prefix = it.filter { ch -> ch.isLetterOrDigit() }
                            .uppercase().take(8)
                        savedMessage = ""
                    },
                    hint = "Huruf/angka saja, maksimal 8 karakter. Kode baru jadi " +
                        "${prefix.ifEmpty { "NASA" }} + 4 karakter."
                )
                SettingField(
                    label = "Nama brand di portal",
                    value = brand,
                    onValueChange = { brand = it.take(40); savedMessage = "" },
                    hint = "Judul besar di halaman login pembeli."
                )
                SettingField(
                    label = "Harga 1 jam (Rupiah)",
                    value = price1Text,
                    onValueChange = { price1Text = digitsOnly(it, 9); savedMessage = "" },
                    keyboardType = KeyboardType.Number
                )
                SettingField(
                    label = "Harga 3 jam (Rupiah)",
                    value = price3Text,
                    onValueChange = { price3Text = digitsOnly(it, 9); savedMessage = "" },
                    keyboardType = KeyboardType.Number
                )
                SettingField(
                    label = "Harga 1 hari (Rupiah)",
                    value = price1dText,
                    onValueChange = { price1dText = digitsOnly(it, 9); savedMessage = "" },
                    keyboardType = KeyboardType.Number
                )
            }
        }

        if (formError.isNotEmpty()) {
            Text(formError, fontSize = 12.sp, color = Color(0xFFB91C1C))
        }
        if (savedMessage.isNotEmpty()) {
            Text(
                savedMessage,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Teal
            )
        }
        Button(
            onClick = {
                val settings = HotspotSettings(
                    ssid = ssid,
                    port = portText.toIntOrNull() ?: -1,
                    prefix = prefix,
                    brand = brand,
                    price1Hour = price1Text.toLongOrNull() ?: -1L,
                    price3Hours = price3Text.toLongOrNull() ?: -1L,
                    price1Day = price1dText.toLongOrNull() ?: -1L,
                    password = password
                )
                val error = Engine.saveSettings(settings)
                if (error != null) {
                    formError = error
                    savedMessage = ""
                } else {
                    formError = ""
                    savedMessage = "Pengaturan tersimpan. Harga, brand, dan prefix " +
                        "berlaku langsung; nama hotspot, password, dan port " +
                        "berlaku saat Start berikutnya."
                    Toast.makeText(context, "Pengaturan tersimpan", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Orange)
        ) {
            Text("Simpan Pengaturan", fontSize = 14.sp)
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Batas Kecepatan Download",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Ink
                )
                Text(
                    "Pilihan langsung berlaku ke semua yang sedang online, " +
                        "tidak perlu tekan Simpan.",
                    fontSize = 12.sp,
                    color = Muted
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    bwOptions.forEach { option ->
                        FilterChip(
                            selected = currentBw == option.first,
                            onClick = {
                                currentBw = option.first
                                Engine.setBwLimit(option.first)
                            },
                            label = { Text(option.second, fontSize = 11.sp) }
                        )
                    }
                }
                Text(
                    if (currentBw > 0) {
                        "Saat ini: tiap HP dibatasi $currentBw Mbps download."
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
            }
        }
    }
}
