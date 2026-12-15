# ModemRemote — Spesifikasi Protokol & Keamanan

Versi protokol: **1** · Status: MVP

ModemRemote adalah aplikasi remote untuk **HP modem milik sendiri**: host menyala terus,
menyebarkan hotspot ke router rumah, dan viewer dapat melihat layar serta mengontrolnya
dari mana saja lewat relay WebSocket di internet. Tanpa VPN, agar lalu lintas hotspot
tidak terganggu.

Prinsip yang tidak boleh dilanggar:

- Transparan: host menampilkan notifikasi permanen selama layanan aktif, ikon/nama
  aplikasi apa adanya, tidak ada penyamaran, tidak ada anti-uninstall.
- Hanya untuk perangkat sendiri dengan persetujuan pemilik yang terlihat.
- Tidak ada fitur pantau diam-diam: tanpa baca SMS/kontak/call log/notifikasi,
  tanpa kamera/mikrofon/lokasi jarak jauh, tanpa file manager jarak jauh.
- Relay hanya meneruskan pesan; relay tidak menyimpan frame, status, atau kredensial
  dalam bentuk teks biasa.

## 1. Peran dan topologi

```
[HP Viewer] --wss--> [Relay] <--wss-- [HP Host / modem]
```

- **Host**: HP modem. Koneksi selalu *outbound* ke relay (aman di balik CGNAT/NAT,
  tidak membuka port masuk, tidak mengganggu hotspot).
- **Viewer**: HP pemilik. Koneksi *outbound* ke relay.
- **Relay**: server WebSocket (wss/TLS wajib di internet; ws hanya untuk tes LAN).
  Satu host = satu "room" yang diidentifikasi `deviceId`. Maksimal **1 viewer aktif**
  per host; viewer baru yang sah menggantikan viewer lama (viewer lama menerima
  `session_replaced` lalu diputus).

## 2. Identitas dan kredensial

Dibuat sekali saat setup pertama di host, disimpan di EncryptedSharedPreferences /
Android Keystore, dan **tetap sama setelah restart** (tidak ada pairing ulang):

| Field | Format | Keterangan |
|---|---|---|
| `deviceId` | 16 hex acak (64-bit) | Identitas room, bukan rahasia |
| `pin` | 6 digit angka | Ditampilkan di host, dimasukkan manual di viewer |
| `secret` | 32 byte acak, base64url | Rahasia bersama host↔viewer, tidak pernah dikirim utuh |

- PIN saja **tidak cukup** untuk masuk. PIN hanya untuk menemukan/memilih perangkat
  dan sebagai faktor yang dihafal manusia; bukti kepemilikan adalah `secret`.
- Cara viewer memperoleh `secret` saat pairing pertama (satu kali, tatap muka):
  host menampilkan QR berisi `modemremote://pair?d=<deviceId>&s=<secret>&pin=<pin>`
  atau kode pairing manual. Setelah itu viewer menyimpan `secret` di Keystore-nya.
- Mengganti PIN di host tidak mengubah `secret`. Tombol **Reset pairing** di host
  membuat `secret` baru dan memutus semua viewer lama.
- Relay menyimpan hanya `deviceId` + hash verifikasi (lihat §4), bukan PIN/secret utuh.

## 3. Transport

- WebSocket teks untuk pesan kontrol (JSON UTF-8), WebSocket biner untuk frame JPEG.
- Semua pesan JSON punya amplop: `{"v":1,"type":"...","id":"<acak>","ts":<epoch_ms>, ...}`.
  `id` dipakai untuk mencocokkan `ack`/`error`; `ts` untuk menolak pesan basi (>60 detik).
- Batas ukuran pesan teks: **16 KiB**. Batas pesan biner (frame): **512 KiB** (§7).
- Kompresi permessage-deflate dimatikan untuk frame (JPEG sudah terkompresi).

## 4. Autentikasi (challenge–response)

Tidak ada PIN/secret yang dikirim dalam bentuk utuh, dan relay tidak bisa menyamar
menjadi host/viewer.

1. Klien (host atau viewer) membuka wss ke relay dan mengirim:
   `{"type":"hello","role":"host"|"viewer","deviceId":"...","appVersion":"..."}`
2. Relay membalas tantangan acak sekali pakai:
   `{"type":"challenge","nonce":"<32 byte base64url>","expiresInSec":30}`
3. Klien membuktikan kepemilikan secret:
   `proof = HMAC-SHA256(secret, role + "." + deviceId + "." + nonce)`
   lalu mengirim `{"type":"auth","proof":"<base64url>","pinProof":"<base64url>"}`
   dengan `pinProof = HMAC-SHA256(secret, "pin." + pin + "." + nonce)` untuk viewer
   (host tidak mengirim `pinProof`).
4. Relay memverifikasi terhadap hash tersimpan dan membalas
   `{"type":"auth_ok","sessionId":"...","hostOnline":true|false}` atau
   `{"type":"error","code":"auth_failed"}` lalu menutup koneksi.

Catatan implementasi relay: relay menyimpan `verifier = SHA256(secret)` yang didaftarkan
host saat pertama kali online lewat endpoint registrasi bertanda tangan HMAC yang sama;
verifikasi proof dilakukan dengan membandingkan HMAC yang dihitung dari `verifier`
sebagai kunci turunan — atau, lebih sederhana dan cukup untuk MVP, relay menyimpan
`HMAC-SHA256(secret, "relay-verifier")` dan klien menghitung proof dari nilai turunan
yang sama. Yang penting: database relay yang bocor tidak memberi secret asli dan tidak
bisa dipakai login sebagai viewer ke relay lain.

Viewer yang belum pairing (tidak punya secret) **tidak bisa masuk hanya dengan PIN**.
Ini disengaja: PIN 6 digit terlalu lemah untuk jadi satu-satunya kunci di internet.

## 5. Pesan kontrol

Arah: V→H = viewer ke host (lewat relay), H→V = host ke viewer, R = relay.

| Type | Arah | Isi | Keterangan |
|---|---|---|---|
| `hello` / `challenge` / `auth` / `auth_ok` | — | §4 | Handshake |
| `host_online` / `host_offline` | R→V | `deviceId`, `since` | Perubahan status host |
| `viewer_joined` / `viewer_left` | R→H | `sessionId` | Host menampilkan notifikasi "Viewer terhubung" |
| `session_replaced` | R→V | — | Viewer lama digantikan viewer baru |
| `request_frame` | V→H | `quality` (30–80), `maxWidth` (≤1080) | Minta satu frame sekarang |
| `set_stream` | V→H | `enabled`, `fps` (1–5), `quality`, `maxWidth` | Screenshot berkala |
| `tap` | V→H | `x`, `y` (0.0–1.0 relatif) | Koordinat relatif terhadap layar host |
| `swipe` | V→H | `x1`,`y1`,`x2`,`y2`, `durationMs` (50–1000) | Gesture geser |
| `long_press` | V→H | `x`, `y`, `durationMs` (400–2000) | Tekan lama |
| `global_action` | V→H | `action`: `home`/`back`/`recents`/`notifications`/`power_dialog`/`lock_screen` | Aksi Aksesibilitas |
| `open_settings` | V→H | `target`: `wifi`/`hotspot`/`mobile_data`/`battery`/`app` | Membuka halaman Pengaturan terkait |
| `status_request` | V→H | — | Minta status modem |
| `status` | H→V | §8 | Status modem |
| `ping` / `pong` | dua arah | `id` sama | Keepalive + ukur latensi |
| `ack` | H→V | `id` pesan asal, `ok` | Konfirmasi perintah |
| `error` | dua arah | `code`, `message`, `id?` | §10 |

Aturan:

- Koordinat selalu relatif 0.0–1.0; host mengalikan dengan ukuran layar aslinya.
  Nilai di luar rentang ditolak (`bad_request`).
- Setiap perintah kontrol dibalas `ack` atau `error` dengan `id` yang sama.
- Host hanya menjalankan perintah dari sesi viewer yang terautentikasi dan sedang aktif.
- `power_dialog` membuka menu daya Android; restart tetap butuh ketukan konfirmasi
  di layar (viewer mengetuk tombol Restart lewat `tap`). Aplikasi tidak bisa dan
  tidak boleh memaksa reboot tanpa interaksi itu pada HP non-root.

## 6. Frame layar (biner)

Satu pesan biner = satu frame JPEG dengan header 16 byte:

```
offset 0  : magic "MRF1" (4 byte)
offset 4  : seq uint32 big-endian (naik terus per sesi host)
offset 8  : width uint16, height uint16
offset 12 : timestamp epoch_ms uint32 (detik cukup untuk urutan; ms penuh di status)
offset 16 : data JPEG
```

- Viewer membuang frame dengan `seq` lebih lama dari yang sudah ditampilkan.
- Host mengambil screenshot lewat `AccessibilityService.takeScreenshot()` (Android 11+),
  memperkecil ke `maxWidth`, encode JPEG sesuai `quality`.
- Default stream: **2 fps, quality 55, maxWidth 720**. Viewer boleh menaikkan sampai
  5 fps / quality 80 / maxWidth 1080 untuk melihat detail sesaat.

## 7. Batas ukuran dan rate limit

| Batas | Nilai | Alasan |
|---|---|---|
| Frame JPEG | ≤ 512 KiB, target ≤ 200 KiB | Hemat kuota HP modem |
| Stream | ≤ 5 fps, dan ≤ 1 MiB/detik rata-rata per host | Kuota + panas HP |
| Pesan teks | ≤ 16 KiB, ≤ 20 pesan/detik per klien | Anti banjir |
| Perintah kontrol | ≤ 10/detik per viewer | Gesture manusiawi |
| `status_request` | ≤ 1 per 2 detik | Status juga dikirim berkala |
| Koneksi auth gagal | lihat §9 | Anti brute-force |

Host menerapkan *token bucket* untuk frame: bila frame berikutnya melebihi anggaran
byte, frame dilewati (bukan diantrekan) agar viewer selalu melihat gambar terbaru.
Relay memutus klien yang melanggar batas teks/rate secara berulang (`rate_limited`).

## 8. Status modem

Host mengirim `status` saat diminta dan berkala tiap **15 detik** selama viewer terhubung:

```json
{"type":"status","batteryPct":87,"charging":true,"batteryTempC":34.5,
 "networkType":"LTE","signalDbm":-91,"hotspotOn":true,"hotspotClients":1,
 "dataUsedTodayMb":1234,"uptimeSec":86400,"screenOn":true,
 "accessibilityOn":true,"appVersion":"1.0.0","ts":...}
```

- `hotspotClients` boleh `null` bila Android tidak mengizinkan membacanya.
- Status hanya berisi kesehatan perangkat, bukan isi komunikasi pengguna.

## 9. Anti brute-force dan penyalahgunaan

- Auth gagal: relay menunda balasan (1 dtk, berlipat) dan mencatat per `deviceId` + IP.
- **5 kegagalan dalam 10 menit** → room dikunci untuk viewer baru selama **15 menit**
  (`error code: locked`, berisi `retryAfterSec`). Host yang sah tetap bisa online.
- **20 kegagalan dalam 1 jam** → kunci 1 jam dan host menerima notifikasi
  "Ada percobaan masuk gagal berulang".
- Nonce sekali pakai, kedaluwarsa 30 detik; proof yang sama tidak bisa diputar ulang.
- Relay membatasi koneksi per IP (mis. 10/menit) dan total room per IP.
- Semua kegagalan auth dicatat di log relay (tanpa PIN/secret) untuk audit pemilik.

## 10. Kode error

`auth_failed`, `locked`, `host_offline`, `bad_request`, `rate_limited`,
`frame_too_large`, `accessibility_off`, `screenshot_failed`, `unsupported`,
`session_replaced`, `internal`. Pesan `message` untuk manusia, `code` untuk program.

## 11. Ping, reconnect, host offline/restart

- Relay mengirim ping WebSocket tiap **25 detik**; klien yang tidak pong dalam
  10 detik dianggap putus. Klien juga mengirim `ping` aplikasi tiap 30 detik.
- Putus koneksi: host dan viewer reconnect otomatis dengan *exponential backoff*
  1→2→5→10→30→60 detik (+ jitter), tanpa batas percobaan selama layanan aktif.
  Auth diulang penuh setiap koneksi baru (nonce baru).
- **Host offline** (HP mati/jaringan putus): viewer menerima `host_offline`, menampilkan
  frame terakhir dengan label waktu dan status "Host offline sejak HH:MM", perintah
  kontrol dinonaktifkan (tidak diantrekan untuk dieksekusi nanti).
- **Host restart**: `BootReceiver` + layanan Aksesibilitas yang sudah diaktifkan
  membuat host online lagi sendiri dengan `deviceId`/PIN/secret yang sama.
  Viewer yang sedang membuka aplikasi menerima `host_online` dan stream lanjut
  tanpa pairing ulang. Sesi stream lama dianggap berakhir; viewer mengirim
  `set_stream` baru.
- **Viewer putus**: host menghentikan stream screenshot (hemat baterai/kuota) dan
  kembali ke mode standby; notifikasi host berubah jadi "Siap diremot".
- Relay restart: semua klien reconnect sendiri; tidak ada state sesi yang perlu
  dipulihkan selain registrasi room.

## 12. MediaProjection vs screenshot Aksesibilitas

- **MediaProjection** memberi video layar mulus, tetapi Android mewajibkan dialog
  persetujuan pengguna **setiap sesi** dan tokennya tidak bertahan melewati restart.
  Untuk HP modem yang harus bisa diremot setelah restart tanpa ada orang di rumah,
  ini tidak bisa diandalkan.
- **Screenshot Aksesibilitas** (`takeScreenshot`, Android 11+) izinnya diberikan
  sekali, bertahan setelah restart, dan cukup untuk memantau serta mengontrol
  (tap/swipe/global action dari layanan yang sama). Kekurangannya: berupa rangkaian
  gambar 1–5 fps, bukan video; layar yang dilindungi aplikasi (FLAG_SECURE, mis.
  sebagian aplikasi perbankan) tampil hitam — itu perlindungan Android dan tidak
  boleh diakali.
- Keputusan MVP: screenshot Aksesibilitas sebagai jalur utama. MediaProjection boleh
  ditambah nanti sebagai mode "video mulus" opsional saat ada orang di dekat host
  yang bisa menekan tombol Izinkan.

## 13. Catatan keamanan relay

- TLS (wss) wajib; sertifikat valid; klien menolak sertifikat tidak valid.
- Relay tidak mencatat isi frame/status; log hanya metadata koneksi & auth.
- Pemilik relay = pemilik perangkat. Jangan memakai relay publik milik orang lain
  untuk host yang selalu online.
- Rotasi `secret` lewat Reset pairing bila HP viewer hilang/diganti.
