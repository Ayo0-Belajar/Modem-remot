# ModemRemote — Spesifikasi Desain UI (Material 3)

Dokumen ini adalah spesifikasi tampilan untuk aplikasi Android **ModemRemote**:
aplikasi sah dan transparan untuk meremot HP modem milik Bang Imam sendiri
dari mana saja. HP modem menyala terus dan menyebarkan hotspot yang diterima
router, lalu router menyebarkan internet ke seluruh rumah.

Prinsip utama desain:

- **Tanpa VPN.** Aplikasi tidak boleh mengganggu hotspot dan internet rumah.
- **Sekali atur, seterusnya otomatis.** Host berjalan sendiri setelah HP
  restart, PIN tetap, tidak ada pairing ulang.
- **Terlihat dan jujur.** Selama host aktif ada notifikasi permanen dan
  indikator status yang jelas. Tidak ada mode tersembunyi.
- **Bahasa Indonesia sederhana.** Semua teks untuk pengguna HP yang mungkin
  baru pertama kali memakai aplikasi remote. Hindari istilah teknis tanpa
  penjelasan; kalau istilah teknis dipakai, beri keterangan singkat.
- **Tombol besar, mudah disentuh.** Target sentuh minimal 48dp, teks utama
  minimal 16sp, kontras cukup untuk dibaca di luar ruangan.

---

## 1. Sistem desain Material 3

- Tema Material 3 dengan skema warna dinamis (dynamic color) bila tersedia,
  dengan warna cadangan tetap: hijau zamrud sebagai warna utama (primary),
  biru sebagai warna sekunder, oranye untuk peringatan, merah untuk bahaya
  (restart, putuskan).
- Dukung tema terang dan gelap mengikuti pengaturan HP.
- Bentuk: kartu sudut membulat 16dp, tombol sudut membulat penuh (pill),
  chip status sudut membulat penuh.
- Tipografi Material 3 standar: judul layar `titleLarge`, judul kartu
  `titleMedium`, isi `bodyMedium`, keterangan kecil `bodySmall`.
- Ikon Material Symbols garis (outlined), selalu disertai label teks untuk
  tombol penting — jangan hanya ikon tanpa tulisan.
- Jarak antar elemen kelipatan 8dp; tepi layar 16dp.
- Satu warna status yang konsisten di semua layar:
  - **Hijau** = tersambung / sehat / menyala.
  - **Kuning/oranye** = menunggu / perlu perhatian.
  - **Merah** = terputus / bermasalah / tindakan berbahaya.
  - **Abu-abu** = mati / belum diatur.

---

## 2. Alur pertama kali (pilih peran)

Layar pembuka saat aplikasi pertama kali dibuka, dan bisa diakses lagi dari
pengaturan untuk ganti peran.

- Judul: **"ModemRemote"**
- Penjelasan singkat: "Remot HP modem Anda dari mana saja, tanpa VPN,
  hotspot tetap lancar."
- Dua kartu pilihan besar yang bisa disentuh:
  1. **"HP ini jadi Modem (Host)"** — ikon router/sinyal.
     Keterangan: "Pilih ini di HP yang dijadikan modem dan menyala terus
     di rumah."
  2. **"HP ini untuk Meremot (Viewer)"** — ikon ponsel dengan mata/tangan.
     Keterangan: "Pilih ini di HP yang Anda bawa untuk melihat dan
     mengontrol HP modem."
- Di bawahnya catatan kecil: "Aplikasi ini hanya untuk HP milik Anda
  sendiri. Di HP modem akan selalu tampil notifikasi selama aplikasi aktif."

---

## 3. Layar Host (HP modem)

Tujuan: sekali diatur, layar ini jarang dibuka lagi. Semua yang penting
terlihat dalam sekali pandang.

### 3.1 Kartu status utama (paling atas)

- Indikator besar berbentuk titik + teks status, salah satu dari:
  - 🟢 **"Siap Diremot"** — tersambung ke relay, menunggu viewer.
  - 🟢 **"Sedang Diremot"** — viewer sedang terhubung; tampilkan sejak
    kapan (mis. "sejak 14:32") dan tombol **"Putuskan Viewer"**.
  - 🟡 **"Menyambungkan Ulang…"** — koneksi relay putus, aplikasi mencoba
    lagi otomatis. Tampilkan hitungan percobaan bila perlu.
  - 🔴 **"Tidak Tersambung"** — tidak ada internet atau relay tidak bisa
    dihubungi. Tampilkan tombol **"Coba Lagi"**.
  - ⚪ **"Belum Diaktifkan"** — pengaturan awal belum selesai.
- Di bawah status: nama perangkat (bisa diubah, mis. "HP Modem Rumah")
  dan waktu terakhir tersambung.

### 3.2 Kartu PIN tetap

- Judul: **"PIN HP Ini"**
- PIN ditampilkan besar dan jelas (mis. huruf berjarak), karena PIN ini
  tetap dan dipakai setiap kali viewer menyambung — tidak berubah setelah
  restart.
- Tombol **"Salin PIN"** dan **"Tampilkan QR"** (QR berisi PIN untuk
  dipindai viewer saat pertama kali, supaya tidak salah ketik).
- Tombol **"Ganti PIN"** dengan dialog konfirmasi: "PIN lama tidak bisa
  dipakai lagi. Viewer harus memasukkan PIN baru. Lanjutkan?" — karena
  mengganti PIN berarti viewer perlu memasukkan PIN baru satu kali.
- Catatan kecil: "Jangan bagikan PIN ini ke orang lain. Siapa pun yang
  tahu PIN bisa meremot HP ini."

### 3.3 Kartu izin & kesiapan (checklist)

Daftar periksa dengan ikon centang hijau / tanda seru oranye. Setiap baris
yang belum beres punya tombol **"Atur"** yang langsung membuka halaman
pengaturan Android yang tepat.

1. **Izin Aksesibilitas** — "Diperlukan agar layar bisa dilihat dan
   disentuh dari jauh. Cukup diaktifkan sekali, tetap aktif setelah HP
   restart."
2. **Jalan otomatis setelah restart** — "Aplikasi menyala sendiri setelah
   HP dinyalakan ulang."
3. **Baterai tidak dibatasi** — "Agar aplikasi tidak dimatikan sistem saat
   HP menyala terus. Pilih 'Tidak dibatasi' / 'Tanpa batasan'."
4. **Notifikasi aktif** — "Agar status aplikasi selalu terlihat."

Bila semua beres, kartu berubah ringkas: 🟢 "Semua izin beres. HP ini siap
diremot kapan saja."

### 3.4 Kartu status modem (ringkas di host)

Sama seperti panel status modem di viewer (bagian 5), versi ringkas:
baterai, suhu, sinyal, hotspot, pemakaian data hari ini. Berguna saat
Bang Imam sedang di depan HP modem untuk memeriksa langsung.

### 3.5 Saklar utama

- Saklar besar **"Aktifkan Remote"** di bagian bawah atau atas kartu status.
  Mematikan saklar menghentikan host sepenuhnya dan menghilangkan
  notifikasi; menyalakan lagi menyambung ulang dengan PIN yang sama.
- Mematikan saklar saat viewer sedang terhubung meminta konfirmasi:
  "Viewer sedang terhubung. Matikan remote sekarang?"

### 3.6 Notifikasi permanen

Selama host aktif, notifikasi tetap tampil (tidak bisa digeser hilang):
judul "ModemRemote aktif", isi status singkat ("Siap diremot • PIN ••••12"
— PIN disamarkan sebagian), dan aksi **"Buka"** serta **"Matikan"**.
Saat viewer terhubung, isi notifikasi berubah menjadi "Sedang diremot"
agar selalu terlihat oleh siapa pun yang memegang HP modem.

---

## 4. Layar Viewer (HP yang dibawa)

### 4.1 Layar sambung

- Judul: **"Remot HP Modem"**
- Bila sudah pernah tersambung: kartu perangkat tersimpan (nama perangkat,
  PIN tersamar, status terakhir "Terakhir tersambung kemarin 21:05") dengan
  tombol besar **"Sambungkan"** — satu sentuh, tanpa ketik ulang.
- Kolom PIN (keyboard angka) untuk perangkat baru, plus tombol
  **"Pindai QR"**.
- Tombol **"Sambungkan"** nonaktif sampai PIN terisi lengkap; pesan bantu
  di bawah kolom: "PIN ada di layar HP modem, jumlahnya tetap dan tidak
  berubah setelah restart."

### 4.2 Layar remote (inti aplikasi)

Susunan dari atas ke bawah:

1. **Bilah atas**: nama perangkat, titik status koneksi, tombol
   **"Putuskan"** (ikon + teks), dan menu titik tiga (kualitas gambar,
   kecepatan gambar, tentang).
2. **Area layar HP modem**: gambar layar terbaru, memenuhi lebar layar,
   rasio mengikuti HP modem. Sentuhan di area ini diteruskan ke HP modem:
   ketuk, tahan, geser (swipe), dan cubit untuk zoom tampilan viewer
   (zoom hanya memperbesar tampilan, bukan mengubah HP modem).
   - Beri tanda visual kecil saat sentuhan terkirim (lingkaran riak),
     supaya terasa responsif walau gambar berikutnya belum datang.
   - Penanda "gambar terakhir: 2 detik lalu" di pojok area layar, agar
     jelas gambar ini rangkaian screenshot berkala, bukan video langsung.
3. **Panel status modem** yang bisa dilipat (lihat bagian 5), default
   terbuka ringkas satu baris, ketuk untuk rincian.
4. **Baris tombol kontrol** (lihat bagian 6), selalu terlihat di bawah,
   tidak tertutup panel status.

Pengaturan kualitas di menu: **Hemat data / Seimbang / Jernih** dan
kecepatan gambar **Lambat / Normal / Cepat**, dengan keterangan bahwa
semakin jernih dan cepat semakin besar pemakaian data. Default: Seimbang
+ Normal.

### 4.3 Keadaan saat menyambung

- Layar pemuatan dengan langkah yang sedang berjalan, bahasa sederhana:
  "Menghubungi server…", "Mencari HP modem…", "Menunggu gambar pertama…".
- Tombol **"Batal"** selalu tersedia.

---

## 5. Panel status modem

Ditampilkan di viewer (utama) dan ringkas di host. Setiap item berupa
kartu kecil berisi ikon, label, nilai besar, dan keterangan singkat.
Warna nilai berubah mengikuti kondisi (hijau normal, oranye waspada,
merah bermasalah).

| Item | Isi | Contoh keterangan |
|---|---|---|
| **Baterai** | Persen + ikon baterai, status mengisi/tidak | "Mengisi daya" / "Tidak mengisi — periksa kabel" |
| **Suhu baterai** | Derajat °C | Normal < 40°C; oranye 40–45°C "Mulai panas"; merah > 45°C "Terlalu panas, jauhkan dari sumber panas" |
| **Sinyal seluler** | Jenis jaringan (4G/5G/3G) + kekuatan (batang/dBm) | "4G • Sinyal kuat" / "Sinyal lemah, internet bisa lambat" |
| **Hotspot** | Menyala/mati + jumlah perangkat tersambung bila tersedia | "Hotspot menyala • 3 perangkat" / merah bila mati: "Hotspot mati — router tidak dapat internet" |
| **Data hari ini** | Pemakaian data seluler hari ini (unduh + unggah) | "Hari ini terpakai 1,2 GB" |
| **Waktu menyala** | Lama HP menyala sejak restart terakhir | "Menyala 6 hari 4 jam" |
| **Internet** | Hasil cek koneksi terakhir | "Internet lancar" / "Tidak ada internet" |

Di bawah panel ada tombol **"Perbarui Status"** dan teks "Terakhir
diperbarui 14:35:10". Status juga diperbarui otomatis berkala selama
viewer terhubung, tanpa perlu disentuh.

Catatan kejujuran tampilan: bila suatu nilai tidak bisa dibaca di HP modem
tertentu (mis. jumlah perangkat hotspot), tampilkan "Tidak diketahui"
dengan warna abu-abu — jangan mengarang angka.

---

## 6. Tombol kontrol

Baris tombol besar berlabel teks di bawah area layar viewer:

- **Kembali** (Back)
- **Home**
- **Aplikasi Terakhir** (Recents)
- **Pengaturan** — membuka Pengaturan Android di HP modem.
- **Hotspot** — membuka halaman pengaturan hotspot di HP modem agar bisa
  dinyalakan/dimatikan lewat sentuhan remote.
- **Menu Daya** — membuka menu daya HP modem (untuk restart). Karena ini
  tindakan penting, tampilkan dialog konfirmasi dulu di viewer:
  "Buka menu daya di HP modem? Setelah restart, HP modem butuh beberapa
  menit sampai internet rumah kembali, dan aplikasi ini akan menyala
  sendiri tanpa pairing ulang." Tombol: **"Buka Menu Daya"** / **"Batal"**.
- **Kunci Layar** / **Nyalakan Layar** sesuai keadaan layar HP modem.
- **Screenshot** — menyimpan gambar layar saat ini ke galeri HP viewer.
- **Ketik Teks** — membuka kolom teks di viewer; teks yang dikirim
  diketikkan ke kolom yang sedang aktif di HP modem (berguna untuk kata
  sandi WiFi dan sejenisnya). Beri keterangan: "Ketuk dulu kolom isian di
  layar HP modem, lalu kirim teks dari sini."

Tindakan berbahaya (Menu Daya, Putuskan) memakai warna merah/oranye dan
selalu dengan konfirmasi. Tindakan biasa tidak perlu konfirmasi.

---

## 7. Keadaan kosong, menunggu, dan error

Semua pesan error memakai pola: **apa yang terjadi + kemungkinan penyebab
+ tombol tindakan**. Tidak ada kode error mentah untuk pengguna.

- **Belum pernah tersambung (viewer kosong):** ilustrasi sederhana, teks
  "Belum ada HP modem tersimpan. Masukkan PIN dari layar HP modem, atau
  pindai QR-nya." Tombol: **"Masukkan PIN"**, **"Pindai QR"**.
- **PIN salah:** "PIN tidak cocok. Periksa lagi PIN di layar HP modem."
  Kolom PIN tetap terisi agar mudah diperbaiki.
- **HP modem tidak ditemukan / offline:** "HP modem belum tersambung.
  Kemungkinan HP modem mati, tidak ada sinyal, atau aplikasinya belum
  aktif. Aplikasi akan terus mencoba; Anda juga bisa mencoba lagi
  sekarang." Tombol: **"Coba Lagi"**.
- **Koneksi viewer terputus di tengah sesi:** area layar membeku dengan
  lapisan redup + spanduk "Koneksi terputus. Menyambungkan ulang…"
  gambar terakhir tetap terlihat (tidak hilang), tombol kontrol
  dinonaktifkan sementara. Bila tersambung lagi, spanduk hilang dan sesi
  berlanjut tanpa memasukkan PIN ulang.
- **Gambar tidak kunjung datang:** setelah beberapa detik tampilkan
  "Gambar layar belum diterima. Periksa izin Aksesibilitas di HP modem."
  dengan tombol **"Perbarui Gambar"**.
- **Izin aksesibilitas mati (host):** kartu status berubah oranye:
  "Izin Aksesibilitas belum aktif, layar belum bisa diremot." + tombol
  **"Aktifkan Sekarang"** yang membuka pengaturan yang tepat, dilengkapi
  petunjuk langkah demi langkah singkat di dalam aplikasi.
- **Relay tidak bisa dihubungi:** "Server penghubung tidak bisa
  dihubungi. Periksa internet HP ini, lalu coba lagi." Tombol:
  **"Coba Lagi"**.
- **Sesi diambil alih viewer lain:** di viewer lama tampilkan "Sesi
  diputus karena perangkat lain menyambung dengan PIN yang sama."
- **Host dimatikan dari HP modem:** viewer menampilkan "Remote dimatikan
  dari HP modem." dan kembali ke layar sambung.

Pesan singkat (snackbar) untuk keberhasilan: "Tersambung ke HP Modem
Rumah", "Screenshot tersimpan di galeri", "PIN disalin".

---

## 8. Pengaturan

Layar pengaturan sederhana, terpisah untuk host dan viewer sesuai peran:

- **Nama perangkat** (host): kolom teks, mis. "HP Modem Rumah".
- **PIN** (host): lihat/ganti PIN (sama seperti kartu PIN).
- **Mulai otomatis setelah restart** (host): saklar, default menyala,
  keterangan "Sangat disarankan untuk HP modem."
- **Kualitas & kecepatan gambar** (viewer): pilihan seperti di menu layar
  remote.
- **Ganti peran**: "Jadikan HP ini Viewer/Host" dengan konfirmasi.
- **Tentang**: nama aplikasi, versi, dan penjelasan singkat cara kerja +
  privasi: "Aplikasi ini hanya menyambung ke server penghubung agar dua
  HP Anda bisa bertemu. Layar HP modem hanya dikirim saat viewer
  terhubung, dan notifikasi di HP modem selalu terlihat selama aplikasi
  aktif."

---

## 9. Aksesibilitas & kenyamanan

- Semua tombol berlabel teks; ikon saja hanya untuk menu titik tiga dan
  tutup, tetap dengan deskripsi konten untuk pembaca layar.
- Mendukung ukuran huruf besar dari pengaturan HP tanpa teks terpotong;
  kartu status modem boleh menjadi dua kolom di layar lebar/tablet.
- Area layar remote tidak boleh tertutup tombol melayang; tombol kontrol
  selalu di baris bawah yang tetap.
- Getaran halus (haptic) saat sentuhan remote terkirim dan saat koneksi
  tersambung/terputus, bisa dimatikan di pengaturan.
- Mode gelap penuh, termasuk area sekitar gambar layar (hitam pekat agar
  gambar layar modem menonjol dan hemat baterai OLED).

---

## 10. Ringkasan layar

1. **Pilih Peran** — Host atau Viewer, dengan penjelasan sederhana.
2. **Host** — status besar, PIN tetap + QR, checklist izin, status modem
   ringkas, saklar utama, notifikasi permanen.
3. **Viewer — Sambung** — perangkat tersimpan satu sentuh, atau PIN/QR.
4. **Viewer — Remote** — gambar layar berkala + sentuhan, panel status
   modem (baterai, suhu, sinyal, hotspot, data, waktu menyala, internet),
   baris tombol kontrol termasuk Menu Daya untuk restart.
5. **Pengaturan & Tentang** — nama perangkat, PIN, mulai otomatis,
   kualitas gambar, ganti peran, penjelasan privasi.
