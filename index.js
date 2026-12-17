// Relay ModemRemote di Cloudflare Workers + Durable Object (SQLite).
// Kompatibel dengan protokol aplikasi: host_hello (PIN+secret),
// viewer_hello (PIN), lalu frame/status dari host dan control/settings
// dari viewer diteruskan dalam room per PIN.
// WebSocket Hibernation: room yang diam tidak memakai durasi berbayar,
// cocok untuk paket gratis dan pemakaian hanya saat dibutuhkan.
import { DurableObject } from "cloudflare:workers";

const MAX_FRAME_BYTES = 1_500_000;
const MAX_PIN_ATTEMPTS = 5;
const PIN_WINDOW_MS = 10 * 60_000;
const PIN_LOCK_MS = 15 * 60_000;

async function sha256(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export class RelayRoom extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(
      `CREATE TABLE IF NOT EXISTS hosts (pin TEXT PRIMARY KEY, secret_hash TEXT NOT NULL);
       CREATE TABLE IF NOT EXISTS attempts (
         ip TEXT PRIMARY KEY, count INTEGER NOT NULL,
         first_at INTEGER NOT NULL, locked_until INTEGER NOT NULL DEFAULT 0
       );`,
    );
    // Balas ping teks tanpa membangunkan Durable Object.
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  async fetch(request) {
    if (request.headers.get("Upgrade") !== "websocket") {
      return new Response("ModemRemote relay: sambungkan WebSocket ke /ws", { status: 426 });
    }
    const ip = request.headers.get("CF-Connecting-IP") || "?";
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    this.ctx.acceptWebSocket(server); // Hibernation API
    server.serializeAttachment({ role: null, pin: null, ip });
    return new Response(null, { status: 101, webSocket: client });
  }

  send(ws, obj) {
    try { ws.send(JSON.stringify(obj)); } catch (_) { /* socket sudah tutup */ }
  }

  socketsByRole(pin, role) {
    return this.ctx.getWebSockets().filter((ws) => {
      const a = ws.deserializeAttachment() || {};
      return a.pin === pin && a.role === role;
    });
  }

  pinAllowed(ip) {
    const row = this.sql.exec("SELECT * FROM attempts WHERE ip = ?", ip).toArray()[0];
    if (!row) return true;
    if (row.locked_until > Date.now()) return false;
    if (Date.now() - row.first_at > PIN_WINDOW_MS) {
      this.sql.exec("DELETE FROM attempts WHERE ip = ?", ip);
    }
    return true;
  }

  pinFailed(ip) {
    const now = Date.now();
    const row = this.sql.exec("SELECT * FROM attempts WHERE ip = ?", ip).toArray()[0];
    if (!row || now - row.first_at > PIN_WINDOW_MS) {
      this.sql.exec(
        "INSERT OR REPLACE INTO attempts (ip, count, first_at, locked_until) VALUES (?, 1, ?, 0)",
        ip, now,
      );
      return;
    }
    const count = row.count + 1;
    const locked = count >= MAX_PIN_ATTEMPTS ? now + PIN_LOCK_MS : 0;
    this.sql.exec("UPDATE attempts SET count = ?, locked_until = ? WHERE ip = ?", count, locked, ip);
  }

  async webSocketMessage(ws, message) {
    // Frame layar dikirim Host sebagai pesan biner (JPEG mentah, tanpa
    // base64) agar data ~33% lebih kecil dan lebih responsif. Teruskan
    // apa adanya hanya dari Host terautentikasi ke Viewer room yang sama;
    // pesan biner dari Viewer/belum auth diabaikan dengan aman.
    if (typeof message !== "string") {
      const att = ws.deserializeAttachment() || {};
      if (message.byteLength > MAX_FRAME_BYTES) {
        ws.close(4002, "pesan terlalu besar");
        return;
      }
      if (att.role === "host" && att.pin) {
        for (const viewer of this.socketsByRole(att.pin, "viewer")) {
          try { viewer.send(message); } catch (_) { /* abaikan */ }
        }
      }
      return;
    }
    const text = message;
    if (text.length > MAX_FRAME_BYTES) { ws.close(4002, "pesan terlalu besar"); return; }
    let msg;
    try { msg = JSON.parse(text); } catch (_) { return; }
    const att = ws.deserializeAttachment() || {};

    if (!att.role) {
      if (msg.type === "host_hello") return this.hostHello(ws, att, msg);
      if (msg.type === "viewer_hello") return this.viewerHello(ws, att, msg);
      ws.close(4008, "hello tidak dikenal");
      return;
    }

    // Hello duplikat dari socket yang sudah terautentikasi (Viewer
    // mengirim ulang viewer_hello bila balasan pertama tidak sampai):
    // balas auth_ok + status lagi, jangan tutup socket, dan jangan
    // hitung sebagai percobaan PIN baru.
    if (msg.type === "viewer_hello" && att.role === "viewer") {
      this.send(ws, { type: "auth_ok" });
      const hosts = this.socketsByRole(att.pin, "host");
      this.send(ws, { type: hosts.length ? "host_online" : "host_offline" });
      for (const host of hosts) this.send(host, { type: "viewer_joined" });
      return;
    }
    if (msg.type === "host_hello" && att.role === "host") {
      this.send(ws, { type: "auth_ok" });
      const viewers = this.socketsByRole(att.pin, "viewer");
      for (const viewer of viewers) this.send(viewer, { type: "host_online" });
      if (viewers.length > 0) this.send(ws, { type: "viewer_joined" });
      return;
    }

    if (att.role === "host") {
      for (const viewer of this.socketsByRole(att.pin, "viewer")) {
        try { viewer.send(text); } catch (_) { /* abaikan */ }
      }
    } else if (
      att.role === "viewer" &&
      ["control", "settings", "ping", "file_start", "file_chunk", "file_end", "file_ack", "file_error"]
        .includes(msg.type)
    ) {
      for (const host of this.socketsByRole(att.pin, "host")) {
        try { host.send(text); } catch (_) { /* abaikan */ }
      }
    }
  }

  async hostHello(ws, att, msg) {
    const pin = String(msg.pin || "");
    const secret = String(msg.secret || "");
    if (!/^\d{6}$/.test(pin) || secret.length < 16) {
      this.send(ws, { type: "error", message: "PIN/secret host tidak valid." });
      ws.close(4003, "invalid host");
      return;
    }
    const hash = await sha256(secret);
    const row = this.sql.exec("SELECT secret_hash FROM hosts WHERE pin = ?", pin).toArray()[0];
    if (row && row.secret_hash !== hash) {
      this.send(ws, { type: "error", message: "PIN sudah terdaftar untuk perangkat lain." });
      ws.close(4004, "pin taken");
      return;
    }
    if (!row) this.sql.exec("INSERT INTO hosts (pin, secret_hash) VALUES (?, ?)", pin, hash);
    for (const old of this.socketsByRole(pin, "host")) {
      if (old !== ws) old.close(4005, "host digantikan");
    }
    ws.serializeAttachment({ ...att, role: "host", pin });
    this.send(ws, { type: "auth_ok" });
    const viewers = this.socketsByRole(pin, "viewer");
    for (const viewer of viewers) this.send(viewer, { type: "host_online" });
    if (viewers.length > 0) this.send(ws, { type: "viewer_joined" });
  }

  viewerHello(ws, att, msg) {
    const pin = String(msg.pin || "");
    if (!this.pinAllowed(att.ip)) {
      this.send(ws, { type: "error", message: "Terlalu banyak percobaan PIN. Coba lagi nanti." });
      ws.close(4006, "rate limited");
      return;
    }
    const row = /^\d{6}$/.test(pin)
      ? this.sql.exec("SELECT pin FROM hosts WHERE pin = ?", pin).toArray()[0]
      : null;
    if (!row) {
      this.pinFailed(att.ip);
      this.send(ws, { type: "error", message: "PIN tidak ditemukan." });
      ws.close(4007, "pin not found");
      return;
    }
    ws.serializeAttachment({ ...att, role: "viewer", pin });
    this.send(ws, { type: "auth_ok" });
    const hosts = this.socketsByRole(pin, "host");
    this.send(ws, { type: hosts.length ? "host_online" : "host_offline" });
    for (const host of hosts) this.send(host, { type: "viewer_joined" });
  }

  webSocketClose(ws) {
    const att = ws.deserializeAttachment() || {};
    if (!att.pin) return;
    if (att.role === "host") {
      for (const viewer of this.socketsByRole(att.pin, "viewer")) {
        this.send(viewer, { type: "host_offline" });
      }
    }
    if (att.role === "viewer") {
      const remaining = this.socketsByRole(att.pin, "viewer").filter((v) => v !== ws);
      if (remaining.length === 0) {
        for (const host of this.socketsByRole(att.pin, "host")) {
          this.send(host, { type: "viewer_left" });
        }
      }
    }
  }

  webSocketError(ws) {
    this.webSocketClose(ws);
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/health") {
      return Response.json({ ok: true, service: "modemremote-relay" });
    }
    if (url.pathname !== "/ws") {
      return new Response("ModemRemote relay. WebSocket: /ws", { status: 404 });
    }
    // Satu Durable Object menangani semua room PIN (pemakaian pribadi).
    const stub = env.ROOMS.get(env.ROOMS.idFromName("relay"));
    return stub.fetch(request);
  },
};
