package com.arbdevai.nasavoucher.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class Voucher(
    val code: String,
    val durationMinutes: Double,
    val createdAt: String,
    val usedAt: String?,
    val usedIp: String?,
    val expiresAt: String?,
    val note: String
)

data class SessionInfo(val ip: String, val code: String, val expiresAt: String)

object TimeFmt {
    private fun fmt(): SimpleDateFormat {
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f
    }

    fun now(): String = fmt().format(Date())
    fun plusMinutes(minutes: Double): String =
        fmt().format(Date(System.currentTimeMillis() + (minutes * 60_000.0).toLong()))

    fun parseMillis(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        return try {
            fmt().parse(text)?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    fun nowWib(): String {
        val f = SimpleDateFormat("dd MMM HH:mm 'WIB'", Locale("id", "ID"))
        f.timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        return f.format(Date())
    }
}

class VoucherDb(context: Context) : SQLiteOpenHelper(context, "vouchers.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS vouchers (" +
                "code TEXT PRIMARY KEY, duration_minutes REAL NOT NULL, created_at TEXT NOT NULL, " +
                "used_at TEXT, used_ip TEXT, expires_at TEXT, note TEXT DEFAULT '')"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS sessions (" +
                "ip TEXT PRIMARY KEY, code TEXT NOT NULL, expires_at TEXT NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    @Synchronized
    fun getSetting(key: String, default: String): String {
        readableDatabase.rawQuery("SELECT value FROM settings WHERE key=?", arrayOf(key)).use { c ->
            return if (c.moveToFirst()) c.getString(0) ?: default else default
        }
    }

    @Synchronized
    fun setSetting(key: String, value: String) {
        val v = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        writableDatabase.insertWithOnConflict("settings", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun bwLimit(): Int = getSetting("bw_limit_mbps", "10").toIntOrNull() ?: 10

    fun loadSettings(): HotspotSettings {
        val defaults = HotspotSettings()
        val loaded = HotspotSettings(
            ssid = getSetting(HotspotSettings.KEY_SSID, defaults.ssid),
            port = getSetting(HotspotSettings.KEY_PORT, defaults.port.toString())
                .toIntOrNull() ?: defaults.port,
            prefix = getSetting(HotspotSettings.KEY_PREFIX, defaults.prefix),
            brand = getSetting(HotspotSettings.KEY_BRAND, defaults.brand),
            price1Hour = getSetting(HotspotSettings.KEY_PRICE_1H, defaults.price1Hour.toString())
                .toLongOrNull() ?: defaults.price1Hour,
            price3Hours = getSetting(HotspotSettings.KEY_PRICE_3H, defaults.price3Hours.toString())
                .toLongOrNull() ?: defaults.price3Hours,
            price1Day = getSetting(HotspotSettings.KEY_PRICE_1D, defaults.price1Day.toString())
                .toLongOrNull() ?: defaults.price1Day,
            password = getSetting(HotspotSettings.KEY_PASSWORD, "")
        ).normalized()
        // Data lama/rusak tidak boleh membuat aplikasi gagal jalan:
        // kalau hasil muatan tidak valid, pakai default.
        return if (loaded.validationError() == null) loaded else defaults
    }

    fun saveSettings(settings: HotspotSettings) {
        val s = settings.normalized()
        setSetting(HotspotSettings.KEY_SSID, s.ssid)
        setSetting(HotspotSettings.KEY_PORT, s.port.toString())
        setSetting(HotspotSettings.KEY_PREFIX, s.prefix)
        setSetting(HotspotSettings.KEY_BRAND, s.brand)
        setSetting(HotspotSettings.KEY_PRICE_1H, s.price1Hour.toString())
        setSetting(HotspotSettings.KEY_PRICE_3H, s.price3Hours.toString())
        setSetting(HotspotSettings.KEY_PRICE_1D, s.price1Day.toString())
        setSetting(HotspotSettings.KEY_PASSWORD, s.password)
    }

    @Synchronized
    fun createVouchers(durationMinutes: Double, count: Int): List<String> {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        val prefix = loadSettings().prefix
        val codes = mutableListOf<String>()
        val db = writableDatabase
        var guard = 0
        while (codes.size < count && guard < count * 40) {
            guard++
            val suffix = (1..4).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
            val code = "$prefix$suffix"
            val v = ContentValues().apply {
                put("code", code)
                put("duration_minutes", durationMinutes)
                put("created_at", TimeFmt.now())
            }
            val row = db.insertWithOnConflict("vouchers", null, v, SQLiteDatabase.CONFLICT_IGNORE)
            if (row != -1L) codes.add(code)
        }
        return codes
    }

    @Synchronized
    fun listVouchers(limit: Int = 100): List<Voucher> {
        val out = mutableListOf<Voucher>()
        readableDatabase.rawQuery(
            "SELECT code, duration_minutes, created_at, used_at, used_ip, expires_at, note " +
                "FROM vouchers ORDER BY created_at DESC, code DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Voucher(
                        code = c.getString(0),
                        durationMinutes = c.getDouble(1),
                        createdAt = c.getString(2) ?: "",
                        usedAt = if (c.isNull(3)) null else c.getString(3),
                        usedIp = if (c.isNull(4)) null else c.getString(4),
                        expiresAt = if (c.isNull(5)) null else c.getString(5),
                        note = if (c.isNull(6)) "" else c.getString(6) ?: ""
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    fun listSessions(): List<SessionInfo> {
        val out = mutableListOf<SessionInfo>()
        readableDatabase.rawQuery(
            "SELECT ip, code, expires_at FROM sessions ORDER BY expires_at",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(SessionInfo(c.getString(0), c.getString(1), c.getString(2)))
            }
        }
        return out
    }

    @Synchronized
    fun findVoucher(normalizedCode: String): Voucher? {
        readableDatabase.rawQuery(
            "SELECT code, duration_minutes, created_at, used_at, used_ip, expires_at, note " +
                "FROM vouchers WHERE REPLACE(code, '-', '') = ?",
            arrayOf(normalizedCode)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return Voucher(
                code = c.getString(0),
                durationMinutes = c.getDouble(1),
                createdAt = c.getString(2) ?: "",
                usedAt = if (c.isNull(3)) null else c.getString(3),
                usedIp = if (c.isNull(4)) null else c.getString(4),
                expiresAt = if (c.isNull(5)) null else c.getString(5),
                note = if (c.isNull(6)) "" else c.getString(6) ?: ""
            )
        }
    }

    @Synchronized
    fun markUsedAndStartSession(code: String, ip: String, expiresAt: String) {
        val db = writableDatabase
        val v = ContentValues().apply {
            put("used_at", TimeFmt.now())
            put("used_ip", ip)
            put("expires_at", expiresAt)
        }
        db.update("vouchers", v, "code = ?", arrayOf(code))
        val s = ContentValues().apply {
            put("ip", ip)
            put("code", code)
            put("expires_at", expiresAt)
        }
        db.insertWithOnConflict("sessions", null, s, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun authorizedExpiry(ip: String): String? {
        readableDatabase.rawQuery(
            "SELECT expires_at FROM sessions WHERE ip = ? AND expires_at > ?",
            arrayOf(ip, TimeFmt.now())
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    @Synchronized
    fun expiredSessions(): List<SessionInfo> {
        val out = mutableListOf<SessionInfo>()
        readableDatabase.rawQuery(
            "SELECT ip, code, expires_at FROM sessions WHERE expires_at <= ?",
            arrayOf(TimeFmt.now())
        ).use { c ->
            while (c.moveToNext()) out.add(SessionInfo(c.getString(0), c.getString(1), c.getString(2)))
        }
        return out
    }

    @Synchronized
    fun deleteSession(ip: String) {
        writableDatabase.delete("sessions", "ip = ?", arrayOf(ip))
    }

    @Synchronized
    fun deleteVoucher(normalizedCode: String): Pair<Int, String?> {
        val existing = findVoucher(normalizedCode)
        val db = writableDatabase
        if (existing != null) {
            db.delete("sessions", "REPLACE(code, '-', '') = ?", arrayOf(normalizedCode))
        }
        val deleted = db.delete("vouchers", "REPLACE(code, '-', '') = ?", arrayOf(normalizedCode))
        return deleted to existing?.usedIp
    }

    @Synchronized
    fun burnVoucher(normalizedCode: String) {
        val v = ContentValues().apply { put("expires_at", TimeFmt.now()) }
        writableDatabase.update("vouchers", v, "REPLACE(code, '-', '') = ?", arrayOf(normalizedCode))
    }
}
