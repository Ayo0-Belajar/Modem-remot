# ModemRemote — Rencana Pengujian & Daftar Risiko (QA)

Proyek: aplikasi Android sah untuk meremot HP modem milik sendiri dari mana saja
via relay WebSocket (tanpa VPN), auto-start setelah restart, PIN tetap,
tanpa pairing ulang. HP modem menyala terus, hotspot-nya diterima router,
router menyebarkan ke seluruh rumah. Kebutuhan utama Bang Imam: saat tidak
di rumah dan internet trouble, bisa cek penyebabnya dan restart HP modem
dari jauh agar internet lancar lagi.

Dokumen ini hanya rencana uji dan risiko. Hasil uji yang sebenarnya wajib
dicatat terpisah; rencana ini bukan bukti fitur sudah bekerja.

## Prinsip pengujian

1. **Hotspot adalah fungsi utama, remote adalah fungsi tambahan.** Setiap
   kegagalan aplikasi tidak boleh mematikan hotspot/data HP modem.
2. **Transparan dan sah.** Hanya untuk HP sendiri, izin terlihat, ada
   notifikasi sesi aktif dan tombol berhenti. Tidak ada mode samaran.
3. **Uji berlapis:** relay lokal dengan host/viewer simulasi dulu, baru
   aplikasi di dua HP asli, terakhir relay internet.
4. **Catat versi persisnya:** versi aplikasi, versi Android kedua HP,
   merek/model, dan alamat relay yang dipakai pada tiap sesi uji.

## 1. Uji relay lokal (host/viewer simulasi)

Tujuan: membuktikan protokol benar sebelum menyentuh HP asli.

- [ ] Jalankan relay lokal; sambungkan host simulasi dan viewer simulasi
      dengan PIN yang sama → keduanya terhubung, status "online" benar.
- [ ] Viewer mengirim perintah (tap, swipe, Home, Back, screenshot,
      status, restart) → host simulasi menerima utuh, urutan tidak acak,
      dan membalas ack/hasil untuk tiap perintah.
- [ ] Host mengirim frame gambar contoh (kecil, sedang, besar) → viewer
      menerima dan menampilkan tanpa korup.
- [ ] Dua viewer dengan PIN sama, dan viewer dengan PIN berbeda:
      perilaku harus jelas (ditolak/digantikan) dan tidak mencampur sesi
      antar-PIN.
- [ ] Host putus mendadak (proses dimatikan) → relay menandai host
      offline, viewer diberi tahu, tidak menggantung tanpa pesan.
- [ ] Relay dimatikan lalu dinyalakan lagi → host dan viewer menyambung
      ulang sendiri tanpa campur tangan.
- [ ] Pesan rusak/tidak dikenal/terlalu besar ke relay → ditolak atau
      diabaikan, relay tidak crash, sesi lain tidak ikut putus.
- [ ] Ukur latensi perintah dan frame di jaringan lokal sebagai patokan
      dasar sebelum uji internet.

Kriteria lolos tahap ini: semua perintah dan frame sampai utuh, sesi
antar-PIN terpisah, dan tidak ada crash relay pada pesan rusak.

## 2. Reconnect dan ketahanan koneksi

- [ ] Matikan WiFi/data viewer 1 menit lalu nyalakan → viewer menyambung
      ulang sendiri, sesi bisa dilanjutkan tanpa pairing ulang.
- [ ] Matikan data HP modem (mode pesawat sebentar) lalu nyalakan →
      host menyambung ulang ke relay sendiri.
- [ ] Ganti jaringan viewer (WiFi ↔ data seluler) di tengah sesi.
- [ ] Sinyal lemah/putus-nyambung berulang: aplikasi tidak crash, tidak
      menumpuk koneksi ganda, dan backoff reconnect tidak membanjiri relay
      (jeda antarpercobaan membesar, ada batasnya).
- [ ] Relay internet tidak terjangkau (alamat salah/server mati) →
      pesan error yang bisa dipahami, bukan muter tanpa akhir; hotspot
      HP modem tetap jalan.
- [ ] Sesi dibiarkan idle lama (mis. 1 jam) lalu dipakai lagi → masih
      hidup atau menyambung ulang dengan bersih (keepalive/ping bekerja).

## 3. Restart HP modem (skenario inti)

- [ ] Restart HP modem dari menu daya jarak jauh → setelah menyala,
      aplikasi host jalan sendiri (boot receiver + layanan Aksesibilitas
      yang sudah diizinkan sekali), menyambung ke relay, PIN tetap sama,
      viewer bisa masuk lagi tanpa pairing ulang dan tanpa menyentuh
      HP modem.
- [ ] Restart manual (tombol fisik) → hasil sama seperti di atas.
- [ ] Setelah restart, hotspot menyala lagi (otomatis dari sistem atau
      dibantu aplikasi) dan router kembali online; catat berapa lama
      total dari restart sampai internet rumah pulih.
- [ ] HP modem terkunci PIN layar setelah restart: catat perilaku
      sebenarnya. Ini titik rawan — bila layar terkunci, screenshot dan
      kontrol bisa terbatas; solusinya harus disepakati (mis. tanpa kunci
      layar karena HP diam di rumah) dan ditulis di panduan, bukan
      dijanjikan diam-diam.
- [ ] Aplikasi di-force-stop lalu HP restart → catat apakah auto-start
      masih bekerja (di banyak Android, force-stop mematikan auto-start
      sampai aplikasi dibuka manual sekali). Ini harus masuk panduan.
- [ ] Update aplikasi host lalu restart → PIN dan izin tidak hilang.

Kriteria lolos: dari viewer di luar rumah, restart → host online lagi →
internet router pulih, semuanya tanpa menyentuh HP modem.

## 4. Hotspot tidak terganggu (syarat mutlak)

Bandingkan sebelum dan sesudah aplikasi host aktif, dan saat sesi remote
berjalan:

- [ ] Perangkat yang tersambung ke router tetap bisa internetan
      (buka situs, streaming singkat, unduh file kecil) saat host idle,
      saat viewer menonton layar, dan saat viewer mengontrol.
- [ ] Kecepatan dan ping dari perangkat di router tidak turun berarti
      gara-gara frame screenshot; bila turun, turunkan fps/kualitas frame
      default.
- [ ] Aplikasi host crash/force-stop → hotspot dan internet router
      tetap jalan.
- [ ] Tidak ada VPN yang diaktifkan aplikasi (penyebab kegagalan
      Tailscale kemarin tidak boleh terulang).
- [ ] Pemakaian data kuota oleh sesi remote tercatat: ukur MB per menit
      pada kualitas default, agar tidak menggerus kuota modem diam-diam.

## 5. Keamanan PIN dan akses

- [ ] PIN salah → ditolak dengan pesan jelas, tidak ada info bocor
      (tidak memberi tahu PIN benar/salah sebagian).
- [ ] Brute force: coba PIN salah berulang cepat (mis. 20 kali) →
      harus ada perlambatan/penguncian sementara di relay dan/atau host,
      dan percobaan tercatat. PIN 4–6 digit saja lemah untuk akses
      internet; wajib ada rate-limit, dan pertimbangkan PIN lebih panjang
      atau kunci perangkat tambahan di belakang PIN.
- [ ] PIN benar dari viewer baru setelah host restart → tetap bisa masuk
      (PIN tetap), tapi ganti PIN di host langsung menolak PIN lama.
- [ ] Koneksi relay internet memakai wss/TLS, bukan ws polos; PIN tidak
      dikirim/dicatat dalam bentuk terbaca di log relay.
- [ ] Perintah berbahaya (restart, matikan daya) minta konfirmasi di
      viewer agar tidak terpencet.
- [ ] Sesi aktif terlihat di HP modem (notifikasi) dan bisa dihentikan
      dari HP modem; menghentikan dari host langsung memutus viewer.

## 6. Frame besar dan performa layar

- [ ] Layar HP modem resolusi tinggi/isi layar ramai (foto, video) →
      frame tetap terkirim, aplikasi tidak kehabisan memori, tidak ANR.
- [ ] Frame diperkecil/dikompresi sebelum kirim; ada batas ukuran frame
      dan batas antrean — frame lama dibuang, bukan menumpuk jadi lag
      berantai.
- [ ] Putar layar (portrait ↔ landscape) di tengah sesi → tampilan
      viewer menyesuaikan, koordinat tap tetap tepat.
- [ ] Tap/swipe cepat beruntun → perintah tidak hilang/dobel, posisi
      tap sesuai yang dilihat viewer.
- [ ] Layar HP modem mati/standby → viewer diberi tahu; perintah
      bangunkan layar bekerja atau kegagalannya jelas.
- [ ] Jaringan lambat (batasi kecepatan viewer) → kualitas/fps turun
      dengan anggun, perintah kontrol tetap diprioritaskan di atas frame.

## 7. Baterai, panas, dan pemakaian jangka panjang

HP modem menyala terus sambil hotspot; aplikasi tidak boleh menambah
beban berarti.

- [ ] Ukur konsumsi baterai aplikasi host 24 jam saat idle (tanpa
      viewer) dan 1 jam saat sesi aktif; bandingkan dengan sebelum
      aplikasi terpasang.
- [ ] HP modem sambil dicas terus: suhu tidak naik berarti gara-gara
      aplikasi; tidak ada wake lock yang menahan CPU terus-menerus saat
      idle.
- [ ] Pengecualian optimasi baterai diminta sekali dengan penjelasan;
      tanpa pengecualian, catat apakah host dibunuh sistem setelah
      beberapa jam (uji semalam).
- [ ] Uji rendam (soak) minimal 24–72 jam: host tetap online di relay,
      tidak crash, tidak bocor memori, reconnect otomatis bila jaringan
      sempat putus.
- [ ] Kuota data idle per hari tercatat dan kecil (keepalive saja).

## 8. Android versi lama dan perbedaan merek

- [ ] Uji di Android tertua yang didukung (target minSdk disepakati,
      mis. Android 8/9 bila HP modem lama) dan Android terbaru yang
      dimiliki Bang Imam.
- [ ] Screenshot via Aksesibilitas: di Android 11+ tersedia; di bawah
      itu perilaku harus jelas (fitur berkurang dengan pesan, bukan
      crash). Bila HP modem di bawah Android 11, ini keputusan produk,
      bukan kejutan saat tes.
- [ ] Perbedaan merek (mis. Xiaomi/Oppo/Vivo/Samsung): auto-start,
      izin Aksesibilitas yang dicabut sistem, dan pembunuh aplikasi latar
      belakang berbeda-beda. Uji di merek HP modem Bang Imam yang
      sebenarnya; catat pengaturan tambahan yang harus dinyalakan manual
      (auto-start, kunci aplikasi di recents, dsb.) untuk panduan.
- [ ] Izin Aksesibilitas dicabut/dimatikan → aplikasi memberi tahu viewer
      dan host dengan jelas cara mengaktifkan lagi, tidak diam saja.
- [ ] Mode hemat baterai/data saver menyala → perilaku host tercatat.

## 9. Kriteria lolos tes Bang Imam di dua HP asli

Tes diterima bila semua ini terbukti di HP Bang Imam sendiri, bukan hanya
di simulasi. Bang Imam yang menyatakan lolos; tim tidak mengklaim selesai
sebelum konfirmasi itu.

1. Pemasangan dan izin awal selesai mengikuti panduan dari HP, tanpa
   laptop: izin Aksesibilitas sekali, pengecualian baterai, PIN tetap
   terpasang di host dan viewer.
2. Dari luar rumah (data seluler viewer, bukan WiFi rumah), viewer masuk
   dengan PIN, melihat layar HP modem, dan bisa tap/swipe/Home/Back.
3. Panel status terbaca benar: baterai, sinyal, hotspot, dan data.
4. Restart HP modem dari jauh → host online lagi sendiri, PIN sama,
   tanpa pairing ulang, tanpa menyentuh HP modem.
5. Setelah restart itu, hotspot dan internet lewat router pulih; total
   waktu pemulihan dicatat dan diterima Bang Imam.
6. Selama dan sesudah sesi remote, perangkat di rumah tetap bisa
   internetan; tidak ada kejadian "tersambung tapi tak ada jaringan"
   seperti saat Tailscale.
7. PIN salah ditolak; percobaan berulang diperlambat/dikunci sementara.
8. Dibiarkan semalam (idealnya 24 jam): pagi harinya host masih online
   dan bisa diremot, baterai/suhu wajar, kuota idle kecil.
9. Sesi bisa dihentikan dari HP modem dan dari viewer; notifikasi sesi
   terlihat selama terhubung.

Bila satu saja dari nomor 2, 4, 5, atau 6 gagal, rilis belum lolos —
itu inti kebutuhan Bang Imam.

## Daftar risiko

| # | Risiko | Dampak | Mitigasi / yang harus dibuktikan |
|---|--------|--------|----------------------------------|
| 1 | Layar terkunci PIN setelah restart membatasi screenshot/kontrol | Restart jarak jauh "berhasil" tapi HP tidak bisa dikendalikan | Uji nyata (bagian 3); sepakati pengaturan kunci layar; tulis di panduan |
| 2 | Merek HP membunuh aplikasi latar belakang / mencabut Aksesibilitas | Host hilang dari relay saat dibutuhkan | Uji di HP asli semalam; panduan pengaturan per merek; status offline jelas di viewer |
| 3 | Force-stop mematikan auto-start | Setelah restart host tidak jalan | Dokumentasikan; jangan force-stop; pertimbangkan pengingat di aplikasi |
| 4 | PIN pendek diserang brute force dari internet | Orang lain bisa mengontrol HP modem | Rate-limit + kunci sementara, wss/TLS, opsi PIN panjang/kunci perangkat, log percobaan |
| 5 | Relay internet mati/berbayar di kemudian hari | Remote dari luar rumah berhenti total | Relay milik sendiri/semurah mungkin; alamat relay bisa diganti di aplikasi tanpa update; pesan error jelas |
| 6 | Frame screenshot menggerus kuota dan bandwidth hotspot | Internet rumah lambat, kuota cepat habis | Kompresi, batas fps/kualitas, ukur MB/menit, mode hemat saat idle |
| 7 | Baterai/panas HP modem yang dicas terus | HP cepat rusak, hotspot mati | Ukur konsumsi; wake lock seperlunya; saran batas cas di panduan |
| 8 | Android lama tidak mendukung screenshot Aksesibilitas | Layar tidak terlihat di HP lama | Tetapkan minSdk jujur; pesan jelas; uji di versi tertua yang didukung |
| 9 | Perintah restart/mati terpencet atau terkirim dobel | Internet rumah mati tanpa sengaja | Konfirmasi di viewer; ack perintah; anti-dobel |
| 10 | Koordinat tap meleset (resolusi/rotasi beda) | Kontrol terasa rusak | Uji portrait/landscape dan resolusi beda; pemetaan koordinat berbasis rasio |
| 11 | CGNAT/operator memblokir koneksi tertentu | Relay tidak terjangkau dari data seluler | Uji viewer dan host di operator Bang Imam; relay di port 443/wss |
| 12 | Update Android/aplikasi mengubah izin | Host berhenti diam-diam | Cek kesehatan izin berkala; status izin tampil di viewer |
| 13 | Sesi remote disalahartikan/dianggap aplikasi mata-mata | Kepercayaan dan keamanan | Transparan: notifikasi, tombol berhenti, hanya HP sendiri, tanpa samaran |

## Catatan pencatatan hasil uji

Setiap sesi uji catat: tanggal, versi aplikasi host/viewer/relay, model
dan versi Android kedua HP, jaringan viewer (WiFi rumah/data/luar rumah),
langkah, hasil, dan bukti (screenshot/log). Kegagalan dicatat apa adanya
beserta langkah mengulanginya; jangan ditutup dengan "sudah diperbaiki"
tanpa uji ulang pada kondisi yang sama.
