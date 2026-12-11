# STATE — NASA Voucher

Dokumen ini mencatat status pengerjaan, keputusan arsitektur, dan catatan
gotcha supaya sesi berikutnya tidak mengulang kesalahan yang sama.
Requirement lengkap ada di `docs/PRD.md`.

## Status saat ini

- v1.1.0 (pengaturan fleksibel): nama hotspot (SSID), port portal, prefix
  kode, nama brand portal, harga paket (1 jam/3 jam/1 hari), dan password
  hotspot opsional (WPA2, kosong = terbuka) bisa diubah di tab Pengaturan
  dan tersimpan di tabel `settings`. Default sama dengan v1.0.0
  (NASA-VOUCHER, port 8080, prefix NASA, brand NASA VOUCHER,
  Rp2.000/Rp5.000/Rp10.000, tanpa password). Harga/brand/prefix berlaku
  langsung (placeholder HTML diganti server tiap halaman disajikan);
  SSID/port/password berlaku saat Start berikutnya. Pre-flight Start:
  ap0 sudah punya IP atau port portal dipakai proses lain = ditolak
  dengan pesan ramah SEBELUM softAP dinyalakan (perbaikan kejadian
  EADDRINUSE mentah di HP pengguna saat server lama masih memegang 8080).
  Belum terverifikasi di perangkat: start-softap WPA2 + SSID ber-spasi
  lewat root shell dari aplikasi, dan ganti port saat sesi berikutnya.

- Bagian 1 SELESAI dan CI hijau: commit e005357, run 48737336143 success,
  APK debug NasaVoucher-v1.0.0-debug.apk 17.429.772 byte,
  SHA-256 c8bf7e7c7551a23e2b30a0baa480162709b338a048ab2c64082fef3f4ce1e229.
  Core engine (hotspot, deteksi ap0/upstream WiFi/data seluler, server HTTP,
  iptables, tc HTB, SQLite, sweeper 5 detik), foreground service, UI status.
- Bagian 2 SELESAI dan CI hijau: commit 5f4c8ef, run 48737779641 success.
  UI lengkap Voucher/Online/Pengaturan (tab bawah), foreground service +
  notifikasi aksi Stop sudah termasuk sejak Bagian 1. Release keystore +
  4 GitHub secrets terpasang; build release bertanda tangan ikut hijau
  (NasaVoucher-v1.0.0-release.apk 11.409.630 byte).
- Bagian 3: polish (throttle deteksi upstream shell, chip bisa digeser,
  collectAsStateWithLifecycle) + rilis v1.0.0.
- Fondasi aplikasi Android (package
  `com.arbdevai.nasavoucher`) sebagai versi APK dari voucher hotspot Python
  v1-clean yang sudah terbukti di Redmi 9C (LineageOS 21 / Android 14,
  root Magisk).
- Referensi perilaku: `~/workspace/voucher-hotspot/v1-clean/`
  (`server.py`, `portal.html`, `admin.html`, `start.sh`, `stop.sh`,
  `CARA-PAKAI.md`). Versi APK harus meniru perilakunya, bukan mendesain ulang.
- Belum ada yang terverifikasi di HP untuk versi APK. Semua klaim "jalan"
  untuk APK menunggu tes live; yang sudah terbukti baru versi Python-nya.

## Keputusan arsitektur

- Hotspot memakai hotspot bawaan Android, dinyalakan lewat root shell
  `cmd wifi start-softap NASA-VOUCHER open` (SSID terbuka, tanpa password).
  Tidak pakai hostapd — di Android 14 tidak bisa diandalkan, dan versi Python
  membuktikan hotspot bawaan + blokir/redirect di atasnya sudah cukup.
- Semua perintah sistem (`cmd wifi`, `iptables`, `tc`) lewat root shell.
  Root Magisk adalah syarat mutlak; tanpa root aplikasi menolak jalan dengan
  pesan jelas.
- Server HTTP embedded di dalam aplikasi, port 8080, endpoint sama persis
  dengan `server.py`: `/`, `/login`, `/status`, deteksi captive portal
  (`/generate_204`, `/gen_204`, `/hotspot-detect.html`, `/connecttest.txt`),
  `/admin`, `/admin/api`, `/admin/create`, `/admin/delete`, `/admin/revoke`,
  `/admin/bwlimit`. Halaman admin web dipertahankan; UI aplikasi adalah jalur
  pengelolaan utama.
- SQLite dengan tiga tabel sama seperti versi Python: `vouchers`, `sessions`,
  `settings` (termasuk `bw_limit_mbps`).
- Kode voucher tanpa strip: `NASA` + 4 karakter, alfabet tanpa `0/O/1/I`.
  Login menormalisasi strip/spasi/huruf kecil. Durasi 10 detik (tes) sampai
  1 hari. Satu kode = satu perangkat (ikat IP).
- Blokir/redirect iptables meniru `start.sh` + `server.py`: redirect HTTP 80
  ke 8080, DNS diizinkan, HTTPS di-reset (`tcp-reset`), sisanya reject;
  client login dibuka per IP (`nat PREROUTING` RETURN + `FORWARD` ACCEPT di
  posisi teratas). Berhenti mencabut semua aturan termasuk per-IP, dan aman
  diulang.
- Limit download per IP memakai `tc` HTB di `ap0`, default 10 Mbps, pilihan
  0/1/2/5/10, berlaku langsung ke sesi aktif. (Di `server.py` default awalnya
  2 Mbps lalu diubah pengguna ke 10 Mbps; APK mulai dari 10.)
- Sweeper tiap 5 detik menutup sesi kedaluwarsa.
- Layanan berjalan sebagai foreground service + wakelock supaya tidak
  dimatikan sistem saat layar mati.
- UI Jetpack Compose ringkas, Bahasa Indonesia, tanpa emoji, tanpa navy.
- Build lewat GitHub Actions (CI), bukan Gradle lokal.

## Catatan gotcha

- Subnet tethering berubah antar sesi. Android memilih subnet sendiri tiap
  hotspot dinyalakan: pernah tercatat gateway 192.168.197.110
  (2026-12-10) dan 192.168.242.123 (2026-12-11), bukan selalu 192.168.43.1.
  IP `ap0` dan subnet WAJIB dideteksi ulang tiap mulai; jangan hardcode.
  Semua aturan iptables dan alamat portal memakai hasil deteksi sesi itu.
- Wrapper `.sh` yang di-upload kehilangan bit `+x` sehingga dulu harus
  `chmod +x` manual di HP. Di APK masalah ini tidak relevan: tidak ada file
  script yang di-upload, semua perintah dijalankan aplikasi lewat root shell.
  Jangan bawa pola script-upload ke desain APK.
- Upload tidak bisa dibatasi. Driver WiFi Redmi 9C menolak ingress policing,
  jadi `tc` hanya bisa membatasi download (egress `ap0`). Ini batasan
  perangkat yang sudah terbukti di versi Python — tulis jujur di UI dan
  dokumentasi, jangan janjikan limit upload.
- Tes data seluler belum terverifikasi. Requirement utama APK adalah jalan
  saat WiFi STA mati dan paket data nyala, dengan tipe upstream ditampilkan
  dan boleh mulai tanpa upstream (dengan peringatan). Sampai ada tes live di
  HP (WiFi mati, data nyala, client connect + login + internet jalan), jalur
  ini statusnya belum terbukti — jangan klaim sudah jalan.
- Aturan iptables yang tertinggal adalah penyebab masalah paling sering di
  versi Python: kalau tidak di-stop bersih, hotspot tetap memblokir orang dan
  aturan dobel menumpuk tiap start. APK harus membersihkan sisa aturan lama
  saat mulai dan mencabut semuanya saat berhenti.
- Pop-up captive portal kadang tidak muncul di HP client tertentu (DNS lama
  tersimpan, terutama yang pernah connect). Jalan keluar yang terbukti: buka
  browser manual ke `http://<IP-gateway>:8080` atau forget network lalu
  connect ulang. DNS sengaja tidak diblokir supaya pop-up bisa muncul.
- Jangan toggle WiFi/airplane mode di HP host saat hotspot jalan — hotspot
  ikut mati.
- Harga di portal bisa diubah di tab Pengaturan sejak v1.1.0
  (default Rp2.000/1 jam, Rp5.000/3 jam, Rp10.000/1 hari).
- Token admin tidak boleh disebar/ditampilkan ke pembeli. Di versi Python
  token ada di `.admin_token` di HP; di APK simpan di penyimpanan privat
  aplikasi.
- HP host 2.4 GHz saja, total sekitar 50 Mbps dibagi semua pembeli, dan
  baterai terkuras cepat saat hotspot + wakelock jalan (di versi Python
  dipasang watchdog auto-stop 30 menit untuk sesi tes). Pertimbangkan
  pengingat colok charger, bukan pemblokiran.
