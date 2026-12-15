package id.modemremote.features.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

class ViewerClient(
    private val onFrame: (Bitmap) -> Unit,
    private val onStatus: (JSONObject) -> Unit,
    private val onMessage: (String) -> Unit,
    private val onDisconnected: () -> Unit,
) {
    // Tanpa pingInterval protokol: relay Cloudflare (hibernasi) tidak
    // membalas ping frame, koneksi putus tiap 20 detik.
    private val client = OkHttpClient.Builder().build()
    @Volatile private var webSocket: WebSocket? = null

    fun connect(relayUrl: String, pin: String) {
        disconnect()
        val request = try {
            Request.Builder().url(relayUrl).build()
        } catch (e: IllegalArgumentException) {
            onMessage("URL relay tidak valid.")
            onDisconnected()
            return
        }
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                ws.send(
                    JSONObject()
                        .put("type", "viewer_hello")
                        .put("pin", pin)
                        .toString(),
                )
                onMessage("Menyambung ke HP modem…")
            }

            override fun onMessage(ws: WebSocket, text: String) {
                val json = try {
                    JSONObject(text)
                } catch (e: Exception) {
                    return
                }
                when (json.optString("type")) {
                    "frame" -> {
                        val bytes = Base64.decode(json.optString("data"), Base64.DEFAULT)
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bitmap != null) onFrame(bitmap)
                    }
                    "status" -> onStatus(json.optJSONObject("status") ?: JSONObject())
                    "host_online" -> onMessage("HP modem tersambung. Menunggu gambar layar…")
                    "host_offline" -> onMessage("HP modem belum tersambung ke relay.")
                    "auth_ok" -> onMessage("PIN diterima. Menunggu HP modem…")
                    "error" -> onMessage(json.optString("message", "Terjadi kesalahan."))
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                onMessage("Koneksi relay gagal: ${t.message ?: "tidak diketahui"}")
                onDisconnected()
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                onDisconnected()
            }
        })
    }

    fun disconnect() {
        webSocket?.close(1000, "Viewer berhenti")
        webSocket = null
    }

    fun sendControl(json: JSONObject) {
        webSocket?.send(json.put("type", "control").toString())
    }

    fun sendSettings(fps: Int, quality: Int) {
        webSocket?.send(
            JSONObject()
                .put("type", "settings")
                .put("fps", fps)
                .put("quality", quality)
                .put("width", 720)
                .toString(),
        )
    }
}
