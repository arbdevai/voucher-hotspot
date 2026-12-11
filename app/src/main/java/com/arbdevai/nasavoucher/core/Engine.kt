package com.arbdevai.nasavoucher.core

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import com.arbdevai.nasavoucher.HotspotService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.Base64
import kotlin.concurrent.thread

data class EngineState(
    val running: Boolean = false,
    val busy: Boolean = false,
    val rootOk: Boolean? = null,
    val gateway: String = "",
    val subnet: String = "",
    val upstream: String = "Belum dicek",
    val hasUpstream: Boolean = false,
    val online: Int = 0,
    val bwMbps: Int = 10,
    val adminToken: String = "",
    val message: String = "",
    val error: String = "",
    /** Pengaturan tersimpan (tab Pengaturan). */
    val settings: HotspotSettings = HotspotSettings(),
    /** SSID/port yang benar-benar dipakai sesi yang sedang jalan. */
    val activeSsid: String = "",
    val activePort: Int = 0,
    val activeHasPassword: Boolean = false
)

object Engine {

    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var db: VoucherDb? = null
    private var server: PortalServer? = null
    @Volatile private var sweeperRunning = false
    @Volatile private var lastShellUpstreamCheck = 0L
    @Volatile private var cachedShellUpstream: Pair<String, Boolean>? = null

    fun init(context: Context) {
        if (appContext != null) return
        val ctx = context.applicationContext
        appContext = ctx
        db = VoucherDb(ctx)
        val token = loadOrCreateToken(ctx)
        _state.value = _state.value.copy(
            adminToken = token,
            bwMbps = db!!.bwLimit(),
            online = db!!.listSessions().size,
            settings = db!!.loadSettings()
        )
        refreshUpstream()
    }

    fun requireDb(): VoucherDb = db ?: error("Engine belum di-init")

    fun settings(): HotspotSettings = requireDb().loadSettings()

    /**
     * Simpan pengaturan dari tab Pengaturan.
     * Mengembalikan pesan error untuk ditampilkan, atau null kalau tersimpan.
     * Harga/brand/prefix berlaku langsung; SSID/port/password berlaku
     * saat Start berikutnya (sesi yang sedang jalan tidak diganggu).
     */
    fun saveSettings(settings: HotspotSettings): String? {
        val normalized = settings.normalized()
        val error = normalized.validationError()
        if (error != null) return error
        requireDb().saveSettings(normalized)
        _state.value = _state.value.copy(settings = normalized)
        return null
    }

    fun adminToken(): String = _state.value.adminToken

    private fun loadOrCreateToken(ctx: Context): String {
        val file = File(ctx.filesDir, ".admin_token")
        if (file.exists()) {
            val existing = file.readText().trim()
            if (existing.isNotEmpty()) return existing
        }
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        file.writeText(token)
        try {
            file.setReadable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        } catch (_: Exception) {
        }
        return token
    }

    fun refreshUpstream() {
        val ctx = appContext ?: return
        val (label, has) = detectUpstream(ctx)
        _state.value = _state.value.copy(upstream = label, hasUpstream = has)
    }

    fun refreshCounts() {
        val d = db ?: return
        _state.value = _state.value.copy(online = d.listSessions().size, bwMbps = d.bwLimit())
    }

    fun checkRootAsync() {
        thread(name = "root-check") {
            val ok = RootShell.checkRoot()
            _state.value = _state.value.copy(
                rootOk = ok,
                error = if (ok) _state.value.error else "Root tidak tersedia. Aplikasi ini wajib Magisk root."
            )
        }
    }

    private fun detectUpstream(ctx: Context): Pair<String, Boolean> {
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            var wifiLabel: String? = null
            var cellular = false
            val networks = if (Build.VERSION.SDK_INT >= 23) cm.allNetworks.toList()
            else listOfNotNull(cm.activeNetwork)
            for (network in networks) {
                val caps = cm.getNetworkCapabilities(network) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    var ssid: String? = null
                    try {
                        val wm = ctx.applicationContext
                            .getSystemService(Context.WIFI_SERVICE) as WifiManager
                        @Suppress("DEPRECATION")
                        val raw = wm.connectionInfo?.ssid?.trim()?.trim('"')
                        if (!raw.isNullOrBlank() && raw != "<unknown ssid>") ssid = raw
                    } catch (_: Exception) {
                    }
                    if (ssid == null) ssid = ssidFromShell()
                    wifiLabel = if (ssid != null) "WiFi: $ssid" else "WiFi"
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    cellular = true
                }
            }
            if (wifiLabel != null) return wifiLabel to true
            if (cellular) return "Data Seluler" to true
        } catch (_: Exception) {
        }
        // Fallback shell (di-throttle 15 detik agar tidak spam su):
        // STA WiFi tersambung?
        val nowMs = System.currentTimeMillis()
        val cached = cachedShellUpstream
        if (cached != null && nowMs - lastShellUpstreamCheck < 15_000) return cached
        lastShellUpstreamCheck = nowMs
        val ssid = ssidFromShell()
        if (ssid != null) {
            val result = "WiFi: $ssid" to true
            cachedShellUpstream = result
            return result
        }
        // Fallback data seluler dari properti radio / interface rmnet.
        val r = RootShell.exec(
            "getprop gsm.network.type; ip -4 addr show 2>/dev/null | grep -E 'rmnet|ccmni' | head -n 3",
            timeoutSec = 10
        )
        val result = if (r.ok && r.output.contains("inet ")) {
            "Data Seluler" to true
        } else {
            "Tidak ada upstream" to false
        }
        cachedShellUpstream = result
        return result
    }

    private fun ssidFromShell(): String? {
        val r = RootShell.exec("cmd wifi status 2>/dev/null | head -n 5", timeoutSec = 10)
        if (!r.ok) return null
        val match = Regex("Wifi is connected to \"([^\"]+)\"").find(r.output)
        return match?.groupValues?.getOrNull(1)
    }

    private fun ap0Address(): Pair<String, String>? {
        // Jalur utama: shell root, dapat IP + prefix persis.
        val r = RootShell.exec("ip -4 -o addr show ap0 2>/dev/null", timeoutSec = 10)
        if (r.ok) {
            val match = Regex("inet (\\d+\\.\\d+\\.\\d+\\.\\d+)/(\\d+)").find(r.output)
            if (match != null) {
                val ip = match.groupValues[1]
                val prefix = match.groupValues[2].toIntOrNull() ?: 24
                return ip to subnetOf(ip, prefix)
            }
        }
        // Fallback: NetworkInterface Java.
        try {
            val iface = NetworkInterface.getByName("ap0") ?: return null
            for (addr in iface.interfaceAddresses) {
                val host = addr.address?.hostAddress ?: continue
                if (host.contains(":")) continue
                val prefix = addr.networkPrefixLength.toInt().let { if (it in 1..32) it else 24 }
                return host to subnetOf(host, prefix)
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun subnetOf(ip: String, prefix: Int): String {
        val parts = ip.split(".").map { it.toIntOrNull() ?: 0 }
        if (parts.size != 4) return "$ip/$prefix"
        val value = (parts[0] shl 24) or (parts[1] shl 16) or (parts[2] shl 8) or parts[3]
        val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
        val net = value and mask
        val netIp = listOf(
            (net shr 24) and 255, (net shr 16) and 255, (net shr 8) and 255, net and 255
        ).joinToString(".")
        return "$netIp/$prefix"
    }

    /** Kutip satu argumen shell dengan aman (SSID/password bisa berisi spasi). */
    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"

    /**
     * Cek port portal bebas dipakai SEBELUM menyalakan apa pun.
     * Mengembalikan true kalau port sedang dipakai proses lain.
     */
    private fun isPortInUse(port: Int): Boolean {
        return try {
            java.net.ServerSocket().use { probe ->
                probe.reuseAddress = true
                probe.bind(java.net.InetSocketAddress(port))
            }
            false
        } catch (_: java.net.BindException) {
            true
        } catch (_: Exception) {
            // Error lain saat probe: jangan blokir Start, error aslinya
            // akan muncul (dengan pesan ramah) saat server benar-benar bind.
            false
        }
    }

    fun start() {
        val ctx = appContext ?: return
        if (_state.value.running || _state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = "", message = "Menyalakan hotspot...")
        thread(name = "engine-start") {
            try {
                val cfg = settings()
                val cfgError = cfg.validationError()
                if (cfgError != null) {
                    fail("Pengaturan belum valid: $cfgError Perbaiki di tab Pengaturan.")
                    return@thread
                }
                val rootOk = RootShell.checkRoot()
                _state.value = _state.value.copy(rootOk = rootOk)
                if (!rootOk) {
                    fail("Root tidak tersedia. Aplikasi ini wajib Magisk root.")
                    return@thread
                }
                // Pre-flight 1: hotspot lain sudah jalan?
                if (ap0Address() != null) {
                    fail(
                        "Hotspot sudah aktif di luar aplikasi. " +
                            "Matikan hotspot itu dulu, lalu tekan Start di sini."
                    )
                    return@thread
                }
                // Pre-flight 2: port portal sedang dipakai proses lain?
                // (Kejadian nyata: server lama masih memegang port dan pengguna
                // hanya melihat error mentah bind EADDRINUSE. Jangan terulang.)
                if (isPortInUse(cfg.port)) {
                    fail(
                        "Port ${cfg.port} sedang dipakai aplikasi/server lain. " +
                            "Matikan dulu, atau ganti port di Pengaturan."
                    )
                    return@thread
                }
                refreshUpstream()
                val softapCmd = if (cfg.password.isEmpty()) {
                    "cmd wifi start-softap ${shellQuote(cfg.ssid)} open"
                } else {
                    "cmd wifi start-softap ${shellQuote(cfg.ssid)} wpa2 ${shellQuote(cfg.password)}"
                }
                val startResult = RootShell.exec(softapCmd, timeoutSec = 30)
                var ap: Pair<String, String>? = null
                val deadline = System.currentTimeMillis() + 20_000
                while (System.currentTimeMillis() < deadline) {
                    ap = ap0Address()
                    if (ap != null) break
                    Thread.sleep(1000)
                }
                if (ap == null) {
                    RootShell.exec("cmd wifi stop-softap", timeoutSec = 15)
                    fail(
                        "Hotspot gagal nyala, ap0 tidak dapat IP. " +
                            startResult.output.trim().take(300)
                    )
                    return@thread
                }
                val (gateway, subnet) = ap
                RootShell.exec("echo 1 > /proc/sys/net/ipv4/ip_forward", timeoutSec = 10)
                installBaseRules(gateway, subnet, cfg.port)
                if (requireDb().bwLimit() > 0) ensureHtbRoot()
                val srv = PortalServer(ctx, gateway, subnet, cfg.port)
                try {
                    srv.start()
                } catch (e: java.net.BindException) {
                    removeBaseRules(gateway, subnet, cfg.port)
                    RootShell.exec("tc qdisc del dev ap0 root 2>/dev/null; cmd wifi stop-softap", timeoutSec = 15)
                    fail(
                        "Port ${cfg.port} sedang dipakai aplikasi/server lain. " +
                            "Matikan dulu, atau ganti port di Pengaturan."
                    )
                    return@thread
                } catch (e: Exception) {
                    removeBaseRules(gateway, subnet, cfg.port)
                    RootShell.exec("tc qdisc del dev ap0 root 2>/dev/null; cmd wifi stop-softap", timeoutSec = 15)
                    fail("Server portal gagal jalan di port ${cfg.port}. Coba ganti port di Pengaturan.")
                    return@thread
                }
                server = srv
                startSweeper()
                try {
                    val intent = Intent(ctx, HotspotService::class.java)
                    if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent)
                    else ctx.startService(intent)
                } catch (_: Exception) {
                }
                refreshUpstream()
                val upstream = _state.value.upstream
                val hasUpstream = _state.value.hasUpstream
                _state.value = _state.value.copy(
                    running = true,
                    busy = false,
                    gateway = gateway,
                    subnet = subnet,
                    activeSsid = cfg.ssid,
                    activePort = cfg.port,
                    activeHasPassword = cfg.password.isNotEmpty(),
                    online = requireDb().listSessions().size,
                    message = if (hasUpstream) {
                        "Hotspot ${cfg.ssid} aktif di port ${cfg.port}. Upstream: $upstream."
                    } else {
                        "Hotspot ${cfg.ssid} aktif di port ${cfg.port}, tapi tidak ada upstream. " +
                            "Pembeli bisa login, tapi internet tidak akan jalan " +
                            "sampai WiFi atau data seluler nyala."
                    },
                    error = ""
                )
            } catch (e: Exception) {
                fail("Gagal menyalakan hotspot. Coba lagi, atau periksa pengaturan di tab Pengaturan.")
            }
        }
    }

    fun stop() {
        val ctx = appContext ?: return
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, message = "Mematikan hotspot...")
        thread(name = "engine-stop") {
            try {
                sweeperRunning = false
                server?.stop()
                server = null
                val gateway = _state.value.gateway
                val subnet = _state.value.subnet
                // Port sesi yang sedang jalan (bukan pengaturan terbaru,
                // yang mungkin sudah diubah untuk Start berikutnya).
                val port = _state.value.activePort.takeIf { it > 0 } ?: settings().port
                // Cabut aturan per-sesi dulu, lalu aturan dasar + tc + softap.
                for (session in requireDb().listSessions()) {
                    blockIpRules(session.ip)
                }
                if (gateway.isNotEmpty() && subnet.isNotEmpty()) {
                    removeBaseRules(gateway, subnet, port)
                }
                RootShell.exec(
                    "tc qdisc del dev ap0 root 2>/dev/null; cmd wifi stop-softap",
                    timeoutSec = 20
                )
                try {
                    ctx.stopService(Intent(ctx, HotspotService::class.java))
                } catch (_: Exception) {
                }
                _state.value = _state.value.copy(
                    running = false,
                    busy = false,
                    gateway = "",
                    subnet = "",
                    activeSsid = "",
                    activePort = 0,
                    activeHasPassword = false,
                    message = "Hotspot mati. Aturan blokir dan limit sudah dicabut.",
                    error = ""
                )
                refreshCounts()
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    busy = false,
                    error = "Gagal mematikan hotspot: ${e.message}"
                )
            }
        }
    }

    private fun fail(message: String) {
        _state.value = _state.value.copy(busy = false, running = false, error = message, message = "")
    }

    private fun installBaseRules(gateway: String, subnet: String, port: Int) {
        val rules = listOf(
            "-t nat -A PREROUTING -s $subnet -d $gateway -p tcp --dport $port -j ACCEPT",
            "-t nat -A PREROUTING -s $subnet -p tcp --dport 80 -j REDIRECT --to-port $port",
            "-A FORWARD -s $subnet -p udp --dport 53 -j ACCEPT",
            "-A FORWARD -s $subnet -p tcp --dport 53 -j ACCEPT",
            "-A FORWARD -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT",
            "-A FORWARD -s $subnet -p tcp --dport 443 -j REJECT --reject-with tcp-reset",
            "-A FORWARD -s $subnet -j REJECT --reject-with icmp-port-unreachable"
        )
        val cmd = rules.joinToString("; ") { rule ->
            val check = rule.replaceFirst("-A ", "-C ")
            "iptables $check 2>/dev/null || iptables $rule"
        }
        RootShell.exec(cmd, timeoutSec = 30)
    }

    private fun removeBaseRules(gateway: String, subnet: String, port: Int) {
        val rules = listOf(
            "-t nat -D PREROUTING -s $subnet -d $gateway -p tcp --dport $port -j ACCEPT",
            "-t nat -D PREROUTING -s $subnet -p tcp --dport 80 -j REDIRECT --to-port $port",
            "-D FORWARD -s $subnet -p udp --dport 53 -j ACCEPT",
            "-D FORWARD -s $subnet -p tcp --dport 53 -j ACCEPT",
            "-D FORWARD -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT",
            "-D FORWARD -s $subnet -p tcp --dport 443 -j REJECT --reject-with tcp-reset",
            "-D FORWARD -s $subnet -j REJECT --reject-with icmp-port-unreachable"
        )
        RootShell.exec(
            rules.joinToString("; ") { "iptables $it 2>/dev/null" },
            timeoutSec = 30
        )
    }

    fun allowIp(ip: String) {
        RootShell.exec(
            "iptables -t nat -C PREROUTING -s $ip -j RETURN 2>/dev/null || " +
                "iptables -t nat -I PREROUTING 1 -s $ip -j RETURN; " +
                "iptables -C FORWARD -s $ip -j ACCEPT 2>/dev/null || " +
                "iptables -I FORWARD 1 -s $ip -j ACCEPT",
            timeoutSec = 20
        )
        tcAddLimit(ip, requireDb().bwLimit())
        refreshCounts()
    }

    fun blockIp(ip: String) {
        blockIpRules(ip)
        refreshCounts()
    }

    private fun blockIpRules(ip: String) {
        RootShell.exec(
            "iptables -t nat -D PREROUTING -s $ip -j RETURN 2>/dev/null; " +
                "iptables -D FORWARD -s $ip -j ACCEPT 2>/dev/null",
            timeoutSec = 20
        )
        tcRemoveLimit(ip)
    }

    private fun tcIds(ip: String): Pair<Int, Int> {
        val octet = ip.substringAfterLast(".").toIntOrNull() ?: 0
        return (100 + octet) to (100 + octet)
    }

    fun ensureHtbRoot() {
        RootShell.exec(
            "tc qdisc add dev ap0 root handle 1: htb default 10 2>/dev/null; " +
                "tc class add dev ap0 parent 1: classid 1:10 htb rate 100mbit ceil 100mbit 2>/dev/null",
            timeoutSec = 20
        )
    }

    fun tcAddLimit(ip: String, mbps: Int) {
        if (mbps <= 0) return
        val (classId, prio) = tcIds(ip)
        ensureHtbRoot()
        RootShell.exec(
            "tc filter del dev ap0 parent 1: prio $prio 2>/dev/null; " +
                "tc class del dev ap0 parent 1: classid 1:$classId 2>/dev/null; " +
                "tc class add dev ap0 parent 1: classid 1:$classId htb rate ${mbps}mbit ceil ${mbps}mbit; " +
                "tc filter add dev ap0 protocol ip parent 1: prio $prio u32 match ip dst $ip flowid 1:$classId",
            timeoutSec = 20
        )
    }

    fun tcRemoveLimit(ip: String) {
        val (classId, prio) = tcIds(ip)
        RootShell.exec(
            "tc filter del dev ap0 parent 1: prio $prio 2>/dev/null; " +
                "tc class del dev ap0 parent 1: classid 1:$classId 2>/dev/null",
            timeoutSec = 20
        )
    }

    fun setBwLimit(mbps: Int) {
        val clamped = mbps.coerceIn(0, 50)
        requireDb().setSetting("bw_limit_mbps", clamped.toString())
        thread(name = "bw-apply") {
            for (session in requireDb().listSessions()) {
                tcRemoveLimit(session.ip)
                if (clamped > 0) tcAddLimit(session.ip, clamped)
            }
            refreshCounts()
        }
        _state.value = _state.value.copy(bwMbps = clamped)
    }

    fun revoke(ip: String, code: String) {
        thread(name = "revoke") {
            var targetIp = ip
            val normalized = code.trim().uppercase().replace("-", "").replace(" ", "")
            if (targetIp.isBlank() && normalized.isNotBlank()) {
                targetIp = requireDb().findVoucher(normalized)?.usedIp ?: ""
            }
            if (targetIp.isNotBlank()) {
                blockIpRules(targetIp)
                requireDb().deleteSession(targetIp)
            }
            if (normalized.isNotBlank()) requireDb().burnVoucher(normalized)
            refreshCounts()
        }
    }

    fun deleteVoucher(code: String): Int {
        val normalized = code.trim().uppercase().replace("-", "").replace(" ", "")
        val (deleted, usedIp) = requireDb().deleteVoucher(normalized)
        if (usedIp != null) {
            thread(name = "delete-voucher-block") { blockIpRules(usedIp) }
        }
        refreshCounts()
        return deleted
    }

    private fun startSweeper() {
        if (sweeperRunning) return
        sweeperRunning = true
        thread(name = "sweeper", isDaemon = true) {
            while (sweeperRunning) {
                try {
                    Thread.sleep(5000)
                    if (!sweeperRunning) break
                    for (session in requireDb().expiredSessions()) {
                        blockIpRules(session.ip)
                        requireDb().deleteSession(session.ip)
                    }
                    refreshCounts()
                    refreshUpstream()
                } catch (_: InterruptedException) {
                    break
                } catch (_: Exception) {
                }
            }
        }
    }
}
