// Tes relay: host + viewer, frame & kontrol diteruskan, PIN salah ditolak.
const { spawn } = require("child_process");
const fs = require("fs");
const os = require("os");
const path = require("path");
const WebSocket = require("ws");

const port = 18099;
const registry = path.join(os.tmpdir(), `modemremote-test-${Date.now()}.json`);
const server = spawn("node", ["server.js"], {
  cwd: __dirname,
  env: { ...process.env, PORT: String(port), REGISTRY_FILE: registry },
  stdio: "inherit",
});
const url = `ws://127.0.0.1:${port}`;
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
function client() {
  const ws = new WebSocket(url);
  ws.messages = [];
  ws.on("message", (d) => ws.messages.push(JSON.parse(d.toString())));
  return new Promise((res) => ws.on("open", () => res(ws)));
}
async function main() {
  await wait(600);
  const host = await client();
  host.send(JSON.stringify({ type: "host_hello", pin: "123456", secret: "secret-rahasia-panjang-123" }));
  await wait(300);
  const viewer = await client();
  viewer.send(JSON.stringify({ type: "viewer_hello", pin: "123456" }));
  await wait(300);
  host.send(JSON.stringify({ type: "frame", w: 2, h: 2, data: "abcd" }));
  viewer.send(JSON.stringify({ type: "control", action: "tap", x: 0.5, y: 0.5 }));
  await wait(300);
  const bad = await client();
  bad.send(JSON.stringify({ type: "viewer_hello", pin: "999999" }));
  await wait(300);
  const ok =
    host.messages.some((m) => m.type === "viewer_joined") &&
    host.messages.some((m) => m.type === "control") &&
    viewer.messages.some((m) => m.type === "host_online") &&
    viewer.messages.some((m) => m.type === "frame") &&
    bad.messages.some((m) => m.type === "error");
  console.log(ok ? "RELAY TEST PASS" : "RELAY TEST FAIL");
  console.log("host:", JSON.stringify(host.messages));
  console.log("viewer:", JSON.stringify(viewer.messages));
  server.kill();
  try { fs.unlinkSync(registry); } catch (_) {}
  process.exit(ok ? 0 : 1);
}
main().catch((e) => { console.error(e); server.kill(); process.exit(1); });
