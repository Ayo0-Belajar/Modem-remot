// Relay ModemRemote — room per PIN antara satu Host dan viewer-nya.
// Host membuktikan diri dengan secret acak (disimpan sebagai hash SHA-256).
// Viewer masuk dengan PIN 6 digit; percobaan salah dibatasi (rate-limit).
// Jalankan di belakang reverse proxy TLS (wss://) untuk pemakaian internet.
const http = require("http");
const fs = require("fs");
const path = require("path");
const crypto = require("crypto");
const { WebSocketServer } = require("ws");

const PORT = process.env.PORT || 8080;
const REGISTRY_FILE = process.env.REGISTRY_FILE || path.join(__dirname, "registry.json");
const MAX_FRAME_BYTES = 1_500_000; // batas satu pesan (frame JPEG base64)
const MAX_PIN_ATTEMPTS = 5;        // percobaan PIN salah per IP...
const PIN_WINDOW_MS = 10 * 60_000; // ...dalam 10 menit, lalu dikunci sementara
const PIN_LOCK_MS = 15 * 60_000;

let registry = {}; // pin -> sha256(secret)
try {
  registry = JSON.parse(fs.readFileSync(REGISTRY_FILE, "utf8"));
} catch (_) { /* belum ada, mulai kosong */ }

function saveRegistry() {
  fs.writeFileSync(REGISTRY_FILE, JSON.stringify(registry, null, 2), { mode: 0o600 });
}
const hash = (s) => crypto.createHash("sha256").update(String(s)).digest("hex");
const safeEqual = (a, b) => {
  const ba = Buffer.from(a), bb = Buffer.from(b);
  return ba.length === bb.length && crypto.timingSafeEqual(ba, bb);
};

const rooms = new Map(); // pin -> { host: ws|null, viewers: Set<ws> }
const attempts = new Map(); // ip -> { count, firstAt, lockedUntil }

function room(pin) {
  if (!rooms.has(pin)) rooms.set(pin, { host: null, viewers: new Set() });
  return rooms.get(pin);
}
function send(ws, obj) {
  if (ws && ws.readyState === ws.OPEN) ws.send(JSON.stringify(obj));
}
function pinAllowed(ip) {
  const a = attempts.get(ip);
  if (!a) return true;
  if (a.lockedUntil && Date.now() < a.lockedUntil) return false;
  if (Date.now() - a.firstAt > PIN_WINDOW_MS) attempts.delete(ip);
  return true;
}
function pinFailed(ip) {
  const now = Date.now();
  let a = attempts.get(ip);
  if (!a || now - a.firstAt > PIN_WINDOW_MS) a = { count: 0, firstAt: now, lockedUntil: 0 };
  a.count += 1;
  if (a.count >= MAX_PIN_ATTEMPTS) a.lockedUntil = now + PIN_LOCK_MS;
  attempts.set(ip, a);
}

const server = http.createServer((req, res) => {
  if (req.url === "/health") {
    res.writeHead(200, { "Content-Type": "application/json" });
    res.end(JSON.stringify({ ok: true, rooms: rooms.size }));
  } else {
    res.writeHead(404); res.end();
  }
});

const wss = new WebSocketServer({ server, maxPayload: MAX_FRAME_BYTES });

wss.on("connection", (ws, req) => {
  const ip = req.headers["x-forwarded-for"]?.split(",")[0]?.trim() || req.socket.remoteAddress || "?";
  ws.isAlive = true;
  ws.on("pong", () => { ws.isAlive = true; });
  let role = null;
  let pin = null;

  const helloTimer = setTimeout(() => ws.close(4001, "hello timeout"), 10_000);

  ws.on("message", (data) => {
    if (data.length > MAX_FRAME_BYTES) { ws.close(4002, "pesan terlalu besar"); return; }
    let msg;
    try { msg = JSON.parse(data.toString()); } catch (_) { return; }

    if (!role) {
      if (msg.type === "host_hello") {
        pin = String(msg.pin || "");
        const secret = String(msg.secret || "");
        if (!/^\d{6}$/.test(pin) || secret.length < 16) {
          send(ws, { type: "error", message: "PIN/secret host tidak valid." });
          ws.close(4003, "invalid host"); return;
        }
        if (registry[pin] && !safeEqual(registry[pin], hash(secret))) {
          send(ws, { type: "error", message: "PIN sudah terdaftar untuk perangkat lain." });
          ws.close(4004, "pin taken"); return;
        }
        if (!registry[pin]) { registry[pin] = hash(secret); saveRegistry(); }
        role = "host";
        clearTimeout(helloTimer);
        const r = room(pin);
        if (r.host && r.host !== ws) r.host.close(4005, "host digantikan");
        r.host = ws;
        send(ws, { type: "auth_ok" });
        for (const v of r.viewers) send(v, { type: "host_online" });
        if (r.viewers.size > 0) send(ws, { type: "viewer_joined" });
        console.log(`[relay] host online pin=${pin}`);
        return;
      }
      if (msg.type === "viewer_hello") {
        pin = String(msg.pin || "");
        if (!pinAllowed(ip)) {
          send(ws, { type: "error", message: "Terlalu banyak percobaan PIN. Coba lagi nanti." });
          ws.close(4006, "rate limited"); return;
        }
        if (!/^\d{6}$/.test(pin) || !registry[pin]) {
          pinFailed(ip);
          send(ws, { type: "error", message: "PIN tidak ditemukan." });
          ws.close(4007, "pin not found"); return;
        }
        role = "viewer";
        clearTimeout(helloTimer);
        const r = room(pin);
        r.viewers.add(ws);
        send(ws, { type: "auth_ok" });
        send(ws, { type: r.host ? "host_online" : "host_offline" });
        if (r.host) send(r.host, { type: "viewer_joined" });
        console.log(`[relay] viewer joined pin=${pin}`);
        return;
      }
      ws.close(4008, "hello tidak dikenal");
      return;
    }

    // Setelah hello: teruskan pesan ke pihak seberang dalam room yang sama.
    const r = room(pin);
    if (role === "host") {
      for (const v of r.viewers) {
        if (v.bufferedAmount < MAX_FRAME_BYTES * 2) v.send(data.toString());
      }
    } else if (role === "viewer") {
      if (["control", "settings", "ping"].includes(msg.type) && r.host) {
        r.host.send(data.toString());
      }
    }
  });

  ws.on("close", () => {
    clearTimeout(helloTimer);
    if (!pin) return;
    const r = rooms.get(pin);
    if (!r) return;
    if (role === "host" && r.host === ws) {
      r.host = null;
      for (const v of r.viewers) send(v, { type: "host_offline" });
      console.log(`[relay] host offline pin=${pin}`);
    }
    if (role === "viewer") {
      r.viewers.delete(ws);
      if (r.viewers.size === 0 && r.host) send(r.host, { type: "viewer_left" });
    }
    if (!r.host && r.viewers.size === 0) rooms.delete(pin);
  });
});

// Ping berkala, putuskan koneksi mati.
setInterval(() => {
  for (const ws of wss.clients) {
    if (!ws.isAlive) { ws.terminate(); continue; }
    ws.isAlive = false;
    ws.ping();
  }
}, 30_000);

server.listen(PORT, () => console.log(`[relay] ModemRemote relay dengar di port ${PORT}`));
