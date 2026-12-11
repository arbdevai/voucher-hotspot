# PRD — NASA Voucher

## 1. Ringkasan

NASA Voucher adalah aplikasi Android untuk menjual akses internet lewat
hotspot HP sendiri dengan sistem voucher. Pembeli connect ke hotspot terbuka,
diarahkan ke halaman login (captive portal), memasukkan kode voucher, lalu
internetnya dibuka selama durasi voucher. Setelah durasi habis, akses ditutup
otomatis.

Aplikasi ini adalah versi APK dari voucher hotspot Python yang sudah terbukti
jalan di Redmi 9C (LineageOS 21 / Android 14, root Magisk): server portal
`server.py` + `portal.html` + `admin.html` + script `start.sh`/`stop.sh` di
Termux/DevBox. Versi APK menggantikan seluruh rangkaian itu supaya tidak lagi
butuh Termux, DevBox, atau script manual — cukup install APK, beri akses root,
tekan tombol mulai.

- Nama aplikasi: NASA Voucher
- Package: `com.arbdevai.nasavoucher`
- Perangkat acuan: Redmi 9C, LineageOS 21 / Android 14, root Magisk
- Syarat mutlak: root. Tanpa root aplikasi tidak bisa memasang aturan
  iptables/tc dan harus menolak jalan dengan pesan yang jelas.

## 2. Tujuan

1. Hotspot voucher bisa dinyalakan dan dimatikan dari satu aplikasi, tanpa
   terminal.
2. Perilaku portal, voucher, dan pembatasan sama seperti versi Python yang
   sudah teruji, supaya pengalaman pembeli tidak berubah.
3. Sumber internet (upstream) fleksibel: WiFi (WiFi sharing) ATAU paket data
   seluler. Aplikasi harus tetap jalan saat WiFi STA mati dan data seluler
   nyala.
4. Pengelolaan voucher (buat, lihat, hapus, cabut sesi, atur limit kecepatan)
   bisa dari UI aplikasi maupun halaman admin web yang sudah ada.

Bukan tujuan (di luar cakupan versi ini):

- Kuota data (GB). Yang dijual hanya durasi.
- Pembayaran online / integrasi e-wallet. Pembayaran tetap tunai/manual.
- Multi-perangkat per kode. Satu kode tetap untuk satu perangkat.
- Menjalankan hotspot tanpa root.

## 3. Cara kerja (gambaran)

1. Aplikasi menyalakan hotspot terbuka SSID `NASA-VOUCHER` lewat root shell:
   `cmd wifi start-softap NASA-VOUCHER open`. Tanpa password WiFi — gerbangnya
   adalah halaman voucher, bukan password.
2. Aplikasi mendeteksi IP interface hotspot `ap0` pada sesi itu. Subnet
   tethering Android berubah-ubah antar sesi (pernah tercatat
   192.168.197.110 dan 192.168.242.123; bukan selalu 192.168.43.1), jadi IP
   gateway dan subnet TIDAK boleh di-hardcode — selalu dideteksi ulang tiap
   kali hotspot dinyalakan.
3. Server HTTP embedded jalan di port 8080 (bind 0.0.0.0), melayani halaman
   portal, login, status, deteksi captive portal, dan admin.
4. Aturan iptables dipasang: client yang belum login diblokir dan HTTP-nya
   di-redirect ke portal; client yang sudah login dibuka per IP sampai
   vouchernya habis.
5. Sweeper memeriksa sesi kedaluwarsa tiap 5 detik dan menutup akses IP yang
   sudah habis.
6. Semua ini berjalan di foreground service dengan wakelock, supaya server
   tidak dimatikan sistem saat layar mati.

## 4. Kebutuhan fungsional

### 4.1 Hotspot

- Tombol mulai/berhenti di UI utama.
- Mulai: jalankan `cmd wifi start-softap NASA-VOUCHER open` lewat root shell,
  tunggu interface `ap0` muncul dan punya IP, deteksi IP gateway + subnet
  sesi ini, pasang aturan iptables, nyalakan server HTTP dan sweeper.
- Berhenti: cabut semua aturan iptables dan tc yang dipasang aplikasi
  (termasuk aturan per-IP sesi aktif), matikan server, matikan hotspot.
  Berhenti harus bersih: aturan yang tertinggal membuat hotspot tetap
  memblokir orang. Berhenti aman diulang (idempotent) — aturan yang sudah
  tidak ada bukan error.
- Mulai ulang juga harus membersihkan sisa aturan lama dulu supaya tidak
  dobel.
- IP forwarding (`/proc/sys/net/ipv4/ip_forward`) dipastikan aktif saat mulai.

### 4.2 Upstream (sumber internet)

Ini requirement utama versi APK:

- Upstream boleh WiFi (HP connect ke WiFi lain, hotspot berbagi dari WiFi itu)
  ATAU paket data seluler (WiFi STA mati, data nyala, hotspot berbagi dari
  data). Keduanya harus jalan.
- UI menampilkan tipe upstream yang sedang aktif: WiFi, Data seluler, atau
  Tidak ada upstream.
- Boleh mulai tanpa upstream, tapi tampilkan peringatan yang jelas bahwa
  pembeli tidak akan dapat internet sampai ada upstream. Jangan menolak mulai
  hanya karena upstream belum ada — portal dan login tetap harus bisa dites.
- Perubahan upstream di tengah jalan (mis. WiFi putus lalu data mengambil
  alih) tidak boleh mematikan server portal atau sesi yang sedang aktif.

Catatan kejujuran status: jalur data seluler belum terverifikasi sampai ada
tes live di HP (WiFi STA mati, data nyala, client connect dan login). Lihat
`docs/STATE.md`.

### 4.3 Server HTTP embedded (port 8080)

Endpoint sama persis dengan `server.py` versi Python:

| Method | Path | Fungsi |
|---|---|---|
| GET | `/` (dan path tak dikenal) | Halaman login portal |
| POST | `/login` | Kirim kode voucher; sukses membuka IP client |
| GET | `/status` | Status sesi client: aktif sampai kapan, atau belum login (403) |
| GET | `/generate_204`, `/gen_204`, `/hotspot-detect.html`, `/connecttest.txt` | Deteksi captive portal Android/iOS/Windows. Sudah login: jawab 204. Belum login: tampilkan portal |
| GET | `/admin?token=...` | Halaman manajemen (admin.html). `format=text` untuk versi teks |
| GET | `/admin/api?token=...&op=list` | JSON: gateway, subnet, port, waktu WIB, limit bandwidth, daftar voucher (100 terakhir), sesi aktif |
| POST | `/admin/create?token=...` | Buat voucher. Parameter `duration_minutes` atau `duration_seconds`, `count` 1-20. Balas JSON berisi kode-kode baru |
| POST | `/admin/delete?token=...` | Hapus voucher; kalau sedang dipakai, IP-nya diblokir dan sesinya dihapus |
| POST | `/admin/revoke?token=...` | Cabut sesi berdasarkan `ip` dan/atau `code`; voucher dibuat hangus saat itu juga |
| POST | `/admin/bwlimit?token=...` | Ubah limit download (`mbps`); berlaku langsung ke semua sesi aktif |

Aturan admin:

- Semua endpoint `/admin*` butuh token admin yang benar; salah token dijawab
  403. Token dibuat acak sekali, disimpan di penyimpanan privat aplikasi,
  tidak pernah ditampilkan ke pembeli dan tidak boleh disebar.
- UI aplikasi adalah jalur utama pengelolaan; halaman admin web dipertahankan
  untuk kompatibilitas dan pengelolaan dari perangkat lain.

### 4.4 Voucher

- Format kode: tanpa strip, `NASA` + 4 karakter, contoh `NASA3WUP`.
  Alfabet huruf besar + angka, tanpa karakter yang membingungkan
  (`0`, `O`, `1`, `I` dikeluarkan) supaya gampang diketik pembeli.
- Login menerima kode dengan atau tanpa strip dan spasi, huruf besar/kecil
  bebas (dinormalisasi: strip dan spasi dibuang, diubah ke huruf besar).
- Durasi yang bisa dibuat: 10 detik (khusus tes) sampai 1 hari.
  Pilihan jualan yang sudah dipakai: 1 jam, 3 jam, 1 hari. Harga di portal
  bisa diubah di tab Pengaturan (default Rp2.000/1 jam, Rp5.000/3 jam,
  Rp10.000/1 hari).
- Satu kode = satu perangkat (diikat ke IP yang pertama memakai). Kode yang
  sedang aktif di perangkat lain ditolak dengan pesan yang jelas. Login ulang
  dari IP yang sama saat masih aktif tidak memperpanjang, hanya menampilkan
  sisa waktu.
- Kode tidak ditemukan dan kode sudah expired dibedakan pesannya.
- Masa aktif dihitung sejak kode pertama kali dipakai, bukan sejak dibuat.

### 4.5 Database SQLite

Tiga tabel, sama seperti versi Python:

- `vouchers`: `code` (PK), `duration_minutes`, `created_at`, `used_at`,
  `used_ip`, `expires_at`, `note`.
- `sessions`: `ip` (PK), `code`, `expires_at`.
- `settings`: `key` (PK), `value` — antara lain `bw_limit_mbps`.

Voucher dan sesi harus bertahan melewati restart aplikasi/HP. Sesi yang
sudah lewat waktu saat aplikasi mulai lagi harus dibersihkan, bukan dibuka.

### 4.6 iptables: blokir dan redirect

Aturan dasar untuk subnet hotspot (dipasang saat mulai, dicabut saat berhenti):

- Akses client ke portal sendiri (gateway:8080) diizinkan.
- HTTP (port 80) dari subnet hotspot di-redirect ke port 8080 (portal).
- DNS (UDP/TCP 53) diizinkan — kalau DNS diblokir, pop-up captive portal
  tidak muncul.
- Koneksi balasan (`ESTABLISHED,RELATED`) diizinkan.
- HTTPS (443) di-REJECT dengan `tcp-reset` (bukan drop) supaya browser
  fallback dan portal muncul.
- Sisanya dari subnet hotspot di-REJECT.

Per client yang login:

- `nat PREROUTING` RETURN untuk IP client (lewati redirect portal) dan
  `FORWARD` ACCEPT untuk IP client, dipasang di posisi teratas.
- Saat sesi habis/dicabut/dihapus: kedua aturan itu dicabut dan limit tc
  IP tersebut dihapus.

### 4.7 Limit kecepatan download (tc HTB)

- Limit download per IP client memakai `tc` HTB di interface `ap0`
  (download ke client adalah egress ap0), classid unik per IP dari oktet
  terakhir.
- Default 10 Mbps. Pilihan: 0 (tanpa batas) / 1 / 2 / 5 / 10 Mbps.
  Perubahan berlaku langsung ke client yang sedang online, tanpa login ulang.
- Upload TIDAK bisa dibatasi. Driver WiFi HP ini menolak ingress policing.
  Ini batasan perangkat, bukan kekurangan yang bisa ditambal di aplikasi —
  UI dan dokumentasi harus menyatakannya apa adanya, jangan menjanjikan
  limit upload.
- Kalau pemasangan tc gagal, limit dianggap nonaktif dan dicatat di log;
  portal dan login tetap jalan.

### 4.8 Sweeper

- Berjalan tiap 5 detik selama layanan aktif.
- Sesi yang `expires_at`-nya sudah lewat: IP diblokir (iptables + tc dicabut),
  baris sesi dihapus. Interval 5 detik membuat voucher 10 detik benar-benar
  mati sekitar 10-15 detik setelah login.

### 4.9 Foreground service dan wakelock

- Server, sweeper, dan pengawasan hotspot berjalan di foreground service
  dengan notifikasi yang menunjukkan status (hotspot nyala, upstream,
  jumlah sesi aktif).
- Wakelock ditahan selama layanan jalan supaya HP tidak tidur dan mematikan
  server di tengah sesi pembeli.
- Berhenti dari notifikasi maupun dari UI harus sama-sama bersih
  (aturan dicabut, hotspot dimatikan).

### 4.10 Pengaturan fleksibel (v1.1.0)

Tab Pengaturan, tersimpan di tabel `settings`, default = perilaku awal:

- Nama hotspot (SSID), default `NASA-VOUCHER`, maks 32 karakter.
- Port portal, default 8080, validasi 1024-65535. Server HTTP, aturan
  redirect iptables, dan URL admin mengikuti port ini.
- Prefix kode voucher, default `NASA`, huruf/angka maks 8 karakter.
  Kode baru memakai prefix ini; kode lama tetap valid.
- Nama brand di portal, default `NASA VOUCHER`.
- Harga paket 1 jam / 3 jam / 1 hari (Rupiah), tampil `RpX.XXX` di portal.
- Password hotspot opsional: kosong = terbuka; terisi (min 8) = WPA2.
- Harga/brand/prefix berlaku langsung; SSID/port/password berlaku saat
  Start berikutnya. UI menyatakan perbedaan ini.
- Pre-flight Start: hotspot lain sudah aktif (ap0 punya IP) atau port
  portal dipakai proses lain harus ditolak dengan pesan ramah sebelum
  softAP/server dinyalakan — bukan error bind mentah.

### 4.11 UI aplikasi

- Jetpack Compose, ringkas, Bahasa Indonesia, tanpa emoji, tanpa warna navy.
- Layar utama menampilkan: status hotspot (mati/nyala, SSID, IP gateway,
  subnet), tipe upstream (WiFi / Data seluler / Tidak ada + peringatan bila
  tidak ada), tombol mulai/berhenti, jumlah sesi aktif, limit download yang
  berlaku.
- Pengelolaan voucher dari UI: buat voucher (pilihan durasi termasuk
  10 detik untuk tes, jumlah), daftar voucher beserta statusnya
  (belum dipakai / aktif sampai kapan / expired), hapus voucher, cabut sesi,
  ubah limit download (0/1/2/5/10 Mbps).
- Pesan error harus menyebut penyebabnya (mis. root ditolak, `ap0` tidak
  muncul, port 8080 dipakai proses lain), bukan pesan generik.

## 5. Kebutuhan non-fungsional

- Root Magisk wajib; semua perintah sistem (`cmd wifi`, `iptables`, `tc`)
  dijalankan lewat root shell. Kegagalan perintah dicatat di log dengan
  perintah dan pesan errornya.
- Tidak ada dependensi layanan luar: server HTTP, database, dan portal semua
  di dalam APK. Aplikasi harus jalan penuh offline selain upstream itu
  sendiri.
- Baterai: hotspot + wakelock menguras baterai cepat. UI/notifikasi boleh
  mengingatkan untuk colok charger saat jualan, tapi tidak memblokir.
- Perangkat 2.4 GHz saja: total kecepatan mentok sekitar 50 Mbps dibagi semua
  pembeli. Cukup untuk 3-5 orang browsing/YouTube 480p; jangan menjanjikan
  lebih di UI maupun portal.
- Pop-up captive portal kadang tidak muncul di HP pembeli tertentu (DNS lama
  tersimpan). Portal dan UI harus menyebut jalan keluarnya: buka browser
  manual ke `http://<IP-gateway>:8080`, atau forget network lalu connect
  ulang.

## 6. Kriteria penerimaan

1. Di Redmi 9C root: tekan mulai, hotspot `NASA-VOUCHER` muncul tanpa
   password, IP gateway terdeteksi dan ditampilkan (sesuai subnet sesi itu,
   bukan angka hardcode).
2. Client belum login: pop-up captive portal muncul atau HTTP ter-redirect
   ke portal; internet lain terblokir.
3. Login kode valid: internet client jalan; `/status` menunjukkan aktif
   sampai waktu yang benar.
4. Voucher 10 detik: akses client mati sendiri sekitar 10-15 detik setelah
   login, tanpa campur tangan.
5. Kode yang sama dipakai perangkat kedua saat masih aktif: ditolak.
6. Limit download diubah dari UI/admin: kecepatan client aktif berubah
   langsung; pilihan 0 mencabut semua limit.
7. Upstream WiFi: HP connect WiFi, client dapat internet lewat WiFi itu.
8. Upstream data seluler: WiFi STA mati, data nyala, hotspot dinyalakan,
   client login dan dapat internet lewat data seluler; UI menampilkan
   upstream "Data seluler". (Belum terverifikasi — wajib tes live.)
9. Mulai tanpa upstream: aplikasi tetap jalan dengan peringatan jelas;
   portal tetap bisa dibuka client.
10. Berhenti: hotspot mati, tidak ada aturan iptables/tc sisa dari aplikasi,
    client tidak lagi terblokir aturan lama.
11. Restart aplikasi: voucher dan sesi yang belum habis tetap tercatat;
    sesi yang sudah habis tidak dibuka lagi.
