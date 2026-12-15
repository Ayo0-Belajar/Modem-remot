# Relay ModemRemote di Cloudflare (gratis)

Worker + Durable Object SQLite dengan WebSocket Hibernation. Room yang diam
tidak memakai durasi, jadi cocok untuk paket **Workers Free** dan pemakaian
hanya saat dibutuhkan. Setelah deploy, URL relay untuk aplikasi adalah:

```
wss://modemremote-relay.<subdomain-anda>.workers.dev/ws
```

Isi URL yang sama di aplikasi ModemRemote pada HP modem (Host) dan HP
viewer. PIN 6 digit adalah kunci akses viewer — jangan dibagikan.

## Deploy dari HP / browser (tanpa laptop)

Cara paling mudah dari HP adalah lewat GitHub + Cloudflare Workers Builds:

1. Buat akun gratis di cloudflare.com dan github.com (bisa dari browser HP).
2. Upload folder `relay-cloudflare/` ini ke repo GitHub baru
   (tombol **Add file > Upload files** di github.com).
3. Di dashboard Cloudflare: **Workers & Pages > Create > Workers >
   Connect to Git**, pilih repo tersebut.
4. Isi perintah deploy: `npx wrangler deploy`
   dan root directory: `relay-cloudflare` (bila folder ini di dalam repo).
5. Deploy. Cloudflare memberi alamat
   `https://modemremote-relay.<subdomain-anda>.workers.dev`.
6. Cek dari browser: buka `https://modemremote-relay.<subdomain-anda>.workers.dev/health`
   harus tampil `{"ok":true,...}`.
7. Di aplikasi ModemRemote isi URL relay:
   `wss://modemremote-relay.<subdomain-anda>.workers.dev/ws`

## Deploy dari terminal (laptop/Termux)

```bash
cd relay-cloudflare
npm install
npx wrangler login
npm run deploy
```

Tes lokal: `npm run dev`, lalu arahkan aplikasi ke `ws://<IP>:8787/ws`
(alamat lokal hanya untuk tes, aplikasi menolak teks biasa ke internet).

## Keamanan

- Host membuktikan diri dengan secret acak; relay hanya menyimpan hash-nya
  di SQLite Durable Object.
- Viewer masuk dengan PIN; 5 kali PIN salah dari IP yang sama dikunci
  15 menit. Frame dibatasi 1,5 MB.
- Lalu lintas terenkripsi TLS (wss) dari HP ke Cloudflare.
