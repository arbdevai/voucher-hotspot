package com.arbdevai.nasavoucher.core

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

class PortalServer(
    private val context: Context,
    private val gateway: String,
    private val subnet: String,
    private val port: Int
) {
    @Volatile private var running = false
    private var socket: ServerSocket? = null

    fun start() {
        val serverSocket = ServerSocket()
        serverSocket.reuseAddress = true
        serverSocket.bind(java.net.InetSocketAddress(port))
        socket = serverSocket
        running = true
        thread(name = "portal-accept", isDaemon = true) {
            while (running) {
                try {
                    val client = serverSocket.accept()
                    thread(name = "portal-client", isDaemon = true) { handle(client) }
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }
    }

    fun stop() {
        running = false
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }

    private fun handle(client: Socket) {
        try {
            client.soTimeout = 15_000
            val ip = client.inetAddress?.hostAddress ?: "0.0.0.0"
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1]
            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val lower = line.lowercase()
                if (lower.startsWith("content-length:")) {
                    contentLength = lower.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }
            val body = if (contentLength > 0) {
                val buf = CharArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = reader.read(buf, read, contentLength - read)
                    if (n <= 0) break
                    read += n
                }
                String(buf, 0, read)
            } else {
                ""
            }
            val path = rawPath.substringBefore("?")
            val query = parseParams(rawPath.substringAfter("?", ""))
            val out = client.getOutputStream()
            when {
                method == "GET" && path in setOf(
                    "/generate_204", "/gen_204", "/hotspot-detect.html", "/connecttest.txt"
                ) -> {
                    if (Engine.requireDb().authorizedExpiry(ip) != null) {
                        respond(out, 204, "text/plain", "")
                    } else {
                        respond(out, 200, "text/html; charset=utf-8", portalHtml())
                    }
                }
                method == "GET" && path == "/status" -> {
                    val exp = Engine.requireDb().authorizedExpiry(ip)
                    if (exp != null) {
                        respond(out, 200, "text/plain; charset=utf-8", "AKTIF sampai $exp\nIP: $ip\n")
                    } else {
                        respond(
                            out, 403, "text/plain; charset=utf-8",
                            "BELUM LOGIN — masukkan kode voucher di halaman login.\n"
                        )
                    }
                }
                method == "GET" && path == "/admin/api" -> handleAdminApi(out, query)
                method == "GET" && path == "/admin" -> {
                    if (!adminOk(query)) {
                        respond(
                            out, 403, "text/plain; charset=utf-8",
                            "Token admin salah. Token ada di aplikasi NASA Voucher.\n"
                        )
                    } else if (query["format"] == "text") {
                        respond(out, 200, "text/plain; charset=utf-8", adminText())
                    } else {
                        respond(out, 200, "text/html; charset=utf-8", adminHtml())
                    }
                }
                method == "POST" && path in setOf(
                    "/admin/create", "/admin/delete", "/admin/revoke", "/admin/bwlimit"
                ) -> handleAdminPost(out, path, query, body)
                method == "POST" && path == "/login" -> handleLogin(out, ip, body)
                method == "GET" -> respond(out, 200, "text/html; charset=utf-8", portalHtml())
                else -> respond(out, 404, "text/plain; charset=utf-8", "Tidak ditemukan.\n")
            }
            out.flush()
        } catch (_: Exception) {
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun adminOk(query: Map<String, String>): Boolean =
        query["token"] == Engine.adminToken()

    private fun handleAdminApi(out: java.io.OutputStream, query: Map<String, String>) {
        if (!adminOk(query)) {
            respondJson(out, 403, "{\"error\":\"Token admin salah.\"}")
            return
        }
        if (query["op"] != "list") {
            respondJson(out, 400, "{\"error\":\"op tidak dikenal.\"}")
            return
        }
        val db = Engine.requireDb()
        val vouchers = db.listVouchers(100).joinToString(",") { v ->
            "{\"code\":${jsonStr(v.code)},\"duration_minutes\":${jsonNum(v.durationMinutes)}," +
                "\"created_at\":${jsonStr(v.createdAt)},\"used_at\":${jsonStrOrNull(v.usedAt)}," +
                "\"used_ip\":${jsonStrOrNull(v.usedIp)},\"expires_at\":${jsonStrOrNull(v.expiresAt)}}"
        }
        val sessions = db.listSessions().joinToString(",") { s ->
            "{\"ip\":${jsonStr(s.ip)},\"code\":${jsonStr(s.code)},\"expires_at\":${jsonStr(s.expiresAt)}}"
        }
        val json = "{\"gateway\":${jsonStr(gateway)},\"subnet\":${jsonStr(subnet)},\"port\":$port," +
            "\"now_wib\":${jsonStr(TimeFmt.nowWib())},\"bw_limit_mbps\":${db.bwLimit()}," +
            "\"vouchers\":[$vouchers],\"sessions\":[$sessions]}"
        respondJson(out, 200, json)
    }

    private fun handleAdminPost(
        out: java.io.OutputStream,
        path: String,
        query: Map<String, String>,
        body: String
    ) {
        if (!adminOk(query)) {
            respondJson(out, 403, "{\"error\":\"Token admin salah.\"}")
            return
        }
        val db = Engine.requireDb()
        when (path) {
            "/admin/create" -> {
                val seconds = jsonNumber(body, "duration_seconds")
                val minutes = jsonNumber(body, "duration_minutes")
                val count = (jsonNumber(body, "count") ?: 1.0).toInt().coerceIn(1, 20)
                val duration = when {
                    seconds != null -> seconds / 60.0
                    minutes != null -> minutes
                    else -> 60.0
                }.coerceIn(5.0 / 60.0, 10080.0)
                val codes = db.createVouchers(duration, count)
                Engine.refreshCounts()
                val codesJson = codes.joinToString(",") { jsonStr(it) }
                respondJson(
                    out, 200,
                    "{\"ok\":true,\"codes\":[$codesJson],\"duration_minutes\":${jsonNum(duration)}}"
                )
            }
            "/admin/bwlimit" -> {
                val mbps = (jsonNumber(body, "mbps") ?: jsonNumber(body, "limit_mbps") ?: 0.0)
                    .toInt().coerceIn(0, 50)
                Engine.setBwLimit(mbps)
                respondJson(out, 200, "{\"ok\":true,\"bw_limit_mbps\":$mbps}")
            }
            "/admin/delete" -> {
                val code = jsonString(body, "code") ?: ""
                if (code.isBlank()) {
                    respondJson(out, 400, "{\"error\":\"Kode kosong.\"}")
                    return
                }
                val deleted = Engine.deleteVoucher(code)
                respondJson(out, 200, "{\"ok\":true,\"deleted\":$deleted}")
            }
            "/admin/revoke" -> {
                val ip = jsonString(body, "ip") ?: ""
                val code = jsonString(body, "code") ?: ""
                if (ip.isBlank() && code.isBlank()) {
                    respondJson(out, 400, "{\"error\":\"IP / kode kosong.\"}")
                    return
                }
                Engine.revoke(ip, code)
                respondJson(out, 200, "{\"ok\":true}")
            }
        }
    }

    private fun handleLogin(out: java.io.OutputStream, ip: String, body: String) {
        val fields = parseParams(body)
        val code = (fields["code"] ?: "").trim().uppercase().replace("-", "").replace(" ", "")
        if (code.isEmpty()) {
            respond(out, 200, "text/html; charset=utf-8", portalHtml(error = "Kode voucher kosong."))
            return
        }
        val db = Engine.requireDb()
        val voucher = db.findVoucher(code)
        if (voucher == null) {
            respond(
                out, 200, "text/html; charset=utf-8",
                portalHtml(error = "Kode tidak ditemukan. Cek lagi hurufnya.")
            )
            return
        }
        val now = TimeFmt.now()
        if (voucher.usedIp != null && voucher.usedIp != ip) {
            if (voucher.expiresAt != null && voucher.expiresAt <= now) {
                respond(out, 200, "text/html; charset=utf-8", portalHtml(error = "Voucher sudah expired."))
            } else {
                respond(
                    out, 200, "text/html; charset=utf-8",
                    portalHtml(error = "Voucher ini sudah dipakai device lain.")
                )
            }
            return
        }
        if (voucher.usedIp == ip && voucher.expiresAt != null && voucher.expiresAt > now) {
            respond(
                out, 200, "text/html; charset=utf-8",
                portalHtml(ok = "Kamu sudah login. Aktif sampai ${voucher.expiresAt}.")
            )
            return
        }
        val expires = TimeFmt.plusMinutes(voucher.durationMinutes)
        db.markUsedAndStartSession(voucher.code, ip, expires)
        Engine.allowIp(ip)
        respond(
            out, 200, "text/html; charset=utf-8",
            portalHtml(ok = "Berhasil! Internet aktif sampai $expires. Selamat browsing.")
        )
    }

    private fun adminText(): String {
        val db = Engine.requireDb()
        val sb = StringBuilder("=== VOUCHER (50 terakhir) ===\n")
        for (v in db.listVouchers(50)) {
            sb.append(
                "${v.code} | ${v.durationMinutes} mnt | dibuat ${v.createdAt} | " +
                    "dipakai ${v.usedAt ?: "-"} oleh ${v.usedIp ?: "-"} | expired ${v.expiresAt ?: "-"}\n"
            )
        }
        sb.append("\n=== SESI AKTIF ===\n")
        for (s in db.listSessions()) {
            sb.append("${s.ip} | ${s.code} | sampai ${s.expiresAt}\n")
        }
        return sb.toString()
    }

    private fun asset(name: String): String {
        return try {
            context.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            "<html><body><h1>NASA Voucher</h1></body></html>"
        }
    }

    /**
     * Ganti placeholder pengaturan di HTML aset dengan nilai tersimpan.
     * Dibaca ulang tiap halaman disajikan, jadi perubahan brand/harga/prefix
     * di tab Pengaturan berlaku langsung tanpa restart hotspot.
     */
    private fun applySettingsPlaceholders(html: String): String {
        val s = Engine.settings()
        return html
            .replace("{BRAND}", escapeHtml(s.brand))
            .replace("{PREFIX}", escapeHtml(s.prefix))
            .replace("{PRICE_1H}", formatRupiah(s.price1Hour))
            .replace("{PRICE_3H}", formatRupiah(s.price3Hours))
            .replace("{PRICE_1D}", formatRupiah(s.price1Day))
            .replace(
                "{PASSWORD_NOTE}",
                if (s.password.isEmpty()) {
                    "Tanpa password WiFi."
                } else {
                    "Pakai password WiFi dari penjual."
                }
            )
    }

    private fun adminHtml(): String = applySettingsPlaceholders(asset("admin.html"))

    private fun portalHtml(error: String = "", ok: String = ""): String {
        var html = applySettingsPlaceholders(asset("portal.html"))
        html = html.replace(
            "{ERROR}",
            if (error.isEmpty()) "" else "<p class='error'>${escapeHtml(error)}</p>"
        )
        html = html.replace(
            "{OK}",
            if (ok.isEmpty()) "" else "<p class='ok'>${escapeHtml(ok)}</p>"
        )
        return html
    }

    private fun respond(out: java.io.OutputStream, code: Int, contentType: String, body: String) {
        val data = body.toByteArray(Charsets.UTF_8)
        val reason = when (code) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            else -> "OK"
        }
        val header = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${data.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.UTF_8))
        if (data.isNotEmpty()) out.write(data)
    }

    private fun respondJson(out: java.io.OutputStream, code: Int, json: String) {
        respond(out, code, "application/json; charset=utf-8", json)
    }

    private fun parseParams(text: String): Map<String, String> {
        if (text.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (pair in text.split("&")) {
            if (pair.isEmpty()) continue
            val key = pair.substringBefore("=")
            val value = pair.substringAfter("=", "")
            try {
                map[URLDecoder.decode(key, "UTF-8")] = URLDecoder.decode(value, "UTF-8")
            } catch (_: Exception) {
                map[key] = value
            }
        }
        return map
    }

    private fun jsonString(body: String, name: String): String? {
        val match = Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"([^\"]*)\"").find(body)
        return match?.groupValues?.getOrNull(1)
    }

    private fun jsonNumber(body: String, name: String): Double? {
        val match = Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)").find(body)
        return match?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    }

    private fun jsonStr(value: String): String {
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
        return "\"$escaped\""
    }

    private fun jsonStrOrNull(value: String?): String = if (value == null) "null" else jsonStr(value)

    private fun jsonNum(value: Double): String {
        return if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
    }

    private fun escapeHtml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
