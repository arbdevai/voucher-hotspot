package com.arbdevai.nasavoucher.core

/**
 * Pengaturan yang bisa diubah pengguna dari tab Pengaturan.
 * Disimpan di tabel `settings` SQLite yang sudah ada; nilai default
 * sama persis dengan perilaku v1.0.0.
 */
data class HotspotSettings(
    val ssid: String = DEFAULT_SSID,
    val port: Int = DEFAULT_PORT,
    val prefix: String = DEFAULT_PREFIX,
    val brand: String = DEFAULT_BRAND,
    val price1Hour: Long = 2_000L,
    val price3Hours: Long = 5_000L,
    val price1Day: Long = 10_000L,
    val password: String = ""
) {
    companion object {
        const val DEFAULT_SSID = "NASA-VOUCHER"
        const val DEFAULT_PORT = 8080
        const val DEFAULT_PREFIX = "NASA"
        const val DEFAULT_BRAND = "NASA VOUCHER"

        const val KEY_SSID = "hotspot_ssid"
        const val KEY_PORT = "portal_port"
        const val KEY_PREFIX = "code_prefix"
        const val KEY_BRAND = "brand_name"
        const val KEY_PRICE_1H = "price_1h"
        const val KEY_PRICE_3H = "price_3h"
        const val KEY_PRICE_1D = "price_1d"
        const val KEY_PASSWORD = "hotspot_password"
    }
}

/** Normalisasi sebelum validasi/simpan: trim, prefix jadi huruf besar. */
fun HotspotSettings.normalized(): HotspotSettings = copy(
    ssid = ssid.trim(),
    prefix = prefix.trim().uppercase(),
    brand = brand.trim()
)

/**
 * Validasi pengaturan. Mengembalikan pesan error berbahasa Indonesia
 * yang siap ditampilkan, atau null kalau semua valid.
 */
fun HotspotSettings.validationError(): String? {
    val s = normalized()
    if (s.ssid.isEmpty()) return "Nama hotspot (SSID) tidak boleh kosong."
    if (s.ssid.length > 32) return "Nama hotspot (SSID) maksimal 32 karakter."
    if (s.port !in 1024..65535) {
        return "Port portal harus antara 1024 dan 65535. Contoh: 8080 atau 8888."
    }
    if (s.prefix.isEmpty()) return "Prefix kode voucher tidak boleh kosong."
    if (s.prefix.length > 8) return "Prefix kode voucher maksimal 8 karakter."
    if (!s.prefix.all { it.isLetterOrDigit() && it.code < 128 }) {
        return "Prefix kode voucher hanya boleh huruf dan angka, contoh: NASA."
    }
    if (s.brand.isEmpty()) return "Nama brand di portal tidak boleh kosong."
    if (s.brand.length > 40) return "Nama brand di portal maksimal 40 karakter."
    if (s.price1Hour < 0 || s.price3Hours < 0 || s.price1Day < 0) {
        return "Harga paket tidak boleh negatif."
    }
    if (s.password.isNotEmpty() && s.password.length < 8) {
        return "Password hotspot minimal 8 karakter, atau kosongkan untuk hotspot terbuka."
    }
    if (s.password.length > 63) return "Password hotspot maksimal 63 karakter."
    return null
}

/** 2000 -> "Rp2.000", 10000 -> "Rp10.000", 0 -> "Rp0". */
fun formatRupiah(amount: Long): String {
    val digits = amount.coerceAtLeast(0).toString()
    val sb = StringBuilder("Rp")
    for ((index, ch) in digits.withIndex()) {
        if (index > 0 && (digits.length - index) % 3 == 0) sb.append('.')
        sb.append(ch)
    }
    return sb.toString()
}
