# NASA Voucher

Aplikasi Android untuk menjual akses internet lewat hotspot HP sendiri dengan
sistem voucher. Pembeli connect ke hotspot `NASA-VOUCHER` (nama dan password bisa diatur), diarahkan
ke halaman login, memasukkan kode voucher, dan internetnya dibuka selama
durasi voucher. Setelah durasi habis, akses ditutup otomatis.

Ini versi APK dari voucher hotspot Python yang sudah terbukti jalan di
Redmi 9C (LineageOS 21 / Android 14). Tidak lagi butuh Termux atau script
manual: install APK, beri akses root, tekan mulai.

- Package: `com.arbdevai.nasavoucher`
- Requirement lengkap: [docs/PRD.md](docs/PRD.md)
- Status pengerjaan dan catatan teknis: [docs/STATE.md](docs/STATE.md)

## Syarat

- HP Android dengan root Magisk. Tanpa root aplikasi tidak bisa memasang
  aturan blokir/redirect dan limit kecepatan, dan akan menolak jalan.
- Sumber internet (upstream): WiFi yang sedang connect, atau paket data
  seluler. Aplikasi menampilkan upstream yang aktif dan boleh dinyalakan
  tanpa upstream (dengan peringatan — pembeli belum dapat internet sampai
  ada upstream).
- HP host sebaiknya sambil dicolok charger: hotspot yang jalan terus
  menguras baterai cepat.

## Cara pakai

1. Nyalakan upstream: connect WiFi, atau nyalakan paket data seluler.
2. Buka NASA Voucher, beri akses root saat diminta.
3. Tekan mulai. Hotspot terbuka `NASA-VOUCHER` menyala dan aplikasi
   menampilkan IP gateway sesi itu (subnet tethering Android berubah antar
   sesi, jadi alamatnya memang bisa beda tiap kali).
4. Buat voucher dari aplikasi: pilih durasi (10 detik untuk tes, 1 jam,
   3 jam, sampai 1 hari) dan jumlahnya. Kode berbentuk `NASA` + 4 karakter,
   contoh `NASA3WUP`, tanpa strip.
5. Pembeli connect ke `NASA-VOUCHER`, lalu login lewat pop-up "Login ke
   jaringan" yang muncul. Kalau pop-up tidak muncul, suruh pembeli buka
   browser manual ke `http://<IP-gateway>:8080` (IP-nya tertera di aplikasi)
   atau forget network lalu connect ulang.
6. Sisa waktu bisa dicek pembeli di `http://<IP-gateway>:8080/status`.
7. Atur limit download per pembeli dari aplikasi: tanpa batas / 1 / 2 / 5 /
   10 Mbps (default 10), berlaku langsung ke yang sedang online.
8. Di tab Pengaturan bisa diubah: nama hotspot (SSID), password hotspot
   opsional (kosong = terbuka), port portal (ganti kalau port sedang
   dipakai aplikasi lain), prefix kode voucher, nama brand di halaman
   login, dan harga paket 1 jam / 3 jam / 1 hari. Harga, brand, dan
   prefix berlaku langsung; nama hotspot, password, dan port berlaku
   saat hotspot dinyalakan berikutnya.
9. Tekan berhenti untuk mematikan hotspot. Semua aturan blokir dicabut
   bersih; jangan matikan paksa aplikasi di tengah jalan supaya tidak ada
   aturan yang tertinggal.

Pengelolaan juga bisa dari halaman admin web di
`http://<IP-gateway>:8080/admin?token=...` dengan token admin dari aplikasi.
Token itu jangan disebar ke pembeli.

## Batasan (apa adanya)

- Satu kode = satu perangkat. Kode yang sedang aktif tidak bisa dipakai di
  HP lain.
- Yang dijual durasi, bukan kuota data (GB).
- Hanya download yang bisa dibatasi kecepatannya. Upload tidak bisa
  dibatasi — driver WiFi perangkat acuan menolak ingress policing.
- HP acuan hanya 2.4 GHz, total sekitar 50 Mbps dibagi semua pembeli.
  Cukup untuk 3-5 orang browsing/YouTube 480p.
- Harga di halaman portal bisa diatur sendiri di tab Pengaturan
  (default Rp2.000/1 jam, Rp5.000/3 jam, Rp10.000/1 hari).

## Build

APK dibangun lewat GitHub Actions (CI), bukan Gradle lokal. Push ke repo
memicu workflow build; APK hasil build diambil dari artifact CI. Jangan
build release dari mesin lokal.
