package id.modemremote.features.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import id.modemremote.core.FileTransfer
import java.util.concurrent.Executors
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject

class ViewerClient(
    context: Context,
    private val onFrame: (Bitmap) -> Unit,
    private val onStatus: (JSONObject) -> Unit,
    private val onMessage: (String) -> Unit,
    private val onFileMessage: (String) -> Unit,
    private val onDisconnected: () -> Unit,
) {
    private val appContext = context.applicationContext
    // Tanpa pingInterval protokol: relay Cloudflare (hibernasi) tidak
    // membalas ping frame, koneksi putus tiap 20 detik.
    private val client = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .build()
    private val handler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var authenticated = false
    @Volatile private var helloAttempts = 0
    @Volatile private var lastMessageType = "belum ada"
    private var relayUrl: String = ""
    private var pin: String = ""

    private val fileReceiver = FileTransfer.Receiver(
        context = appContext,
        send = { text -> webSocket?.send(text) == true },
        onProgress = { onFileMessage(it) },
        onDone = { onFileMessage(it) },
        onError = { onFileMessage(it) },
    )

    fun connect(relayUrl: String, pin: String) {
        disconnect()
        this.relayUrl = relayUrl
        this.pin = pin
        authenticated = false
        helloAttempts = 0
        lastMessageType = "belum ada"
        val request = try {
            Request.Builder().url(relayUrl).build()
        } catch (e: IllegalArgumentException) {
            onMessage("URL relay tidak valid.")
            onDisconnected()
            return
        }
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                sendHello(ws)
                ws.send("ping")
                onMessage("Menyambung ke HP modem… (menunggu balasan relay)")
                scheduleHelloRetry(ws)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                // Frame biner dari Host: JPEG mentah, langsung decode
                // tanpa base64. Frame JSON lama tetap diterima di bawah
                // agar Viewer baru tetap cocok dengan Host lama.
                lastMessageType = "frame"
                markAuthenticated()
                val bitmap = BitmapFactory.decodeByteArray(
                    bytes.toByteArray(), 0, bytes.size,
                )
                if (bitmap != null) onFrame(bitmap)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (text == "pong") {
                    lastMessageType = "pong"
                    if (!authenticated) {
                        onMessage("Relay membalas ping (pong), menunggu auth…")
                    }
                    return
                }
                val json = try {
                    JSONObject(text)
                } catch (e: Exception) {
                    lastMessageType = "bukan JSON: ${text.take(24)}"
                    onMessage("Pesan terakhir dari relay: $lastMessageType")
                    return
                }
                val type = json.optString("type", "(tanpa tipe)")
                lastMessageType = type
                when (type) {
                    "frame" -> {
                        val bytes = Base64.decode(json.optString("data"), Base64.DEFAULT)
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bitmap != null) onFrame(bitmap)
                    }
                    "status" -> {
                        markAuthenticated()
                        onStatus(json.optJSONObject("status") ?: JSONObject())
                    }
                    "host_online" -> {
                        markAuthenticated()
                        onMessage("HP modem tersambung. Menunggu gambar layar… (pesan terakhir: host_online)")
                    }
                    "host_offline" -> {
                        markAuthenticated()
                        onMessage("PIN diterima, tapi HP modem belum tersambung ke relay. (pesan terakhir: host_offline)")
                    }
                    "auth_ok" -> {
                        markAuthenticated()
                        onMessage("PIN diterima. Menunggu HP modem… (pesan terakhir: auth_ok)")
                    }
                    "error" -> onMessage(
                        json.optString("message", "Terjadi kesalahan.") +
                            " (pesan terakhir: error)",
                    )
                    else -> {
                        if (!fileReceiver.handle(json)) {
                            onMessage("Pesan terakhir dari relay: $type (tidak dikenal)")
                        }
                    }
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                handler.removeCallbacksAndMessages(null)
                onMessage(
                    "Koneksi relay gagal: ${t.message ?: "tidak diketahui"} " +
                        "(pesan terakhir: $lastMessageType)",
                )
                onDisconnected()
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                handler.removeCallbacksAndMessages(null)
                onMessage("Koneksi ditutup relay ($code $reason). Pesan terakhir: $lastMessageType")
                onDisconnected()
            }
        })
    }

    private fun sendHello(ws: WebSocket) {
        helloAttempts++
        ws.send(
            JSONObject()
                .put("type", "viewer_hello")
                .put("pin", pin)
                .toString(),
        )
    }

    /**
     * Di lapangan pernah terjadi Viewer tersambung dan Host menerima
     * viewer_joined, tetapi balasan relay tidak sampai ke Viewer.
     * Kirim ulang viewer_hello tiap 5 detik (maksimal 6 kali) sampai
     * auth_ok/host_online/host_offline diterima; relay menjawab hello
     * duplikat dengan auth_ok lagi tanpa menutup socket.
     */
    private fun scheduleHelloRetry(ws: WebSocket) {
        handler.postDelayed({
            if (!authenticated && webSocket === ws) {
                if (helloAttempts < MAX_HELLO_ATTEMPTS) {
                    sendHello(ws)
                    onMessage(
                        "Menyambung ke HP modem… (percobaan ${helloAttempts}, " +
                            "pesan terakhir: $lastMessageType)",
                    )
                    scheduleHelloRetry(ws)
                } else {
                    onMessage(
                        "Relay belum membalas setelah $MAX_HELLO_ATTEMPTS percobaan. " +
                            "Pesan terakhir: $lastMessageType. Periksa URL relay dan PIN, " +
                            "lalu putuskan dan sambungkan lagi.",
                    )
                }
            }
        }, HELLO_RETRY_MS)
    }

    private fun markAuthenticated() {
        authenticated = true
        handler.removeCallbacksAndMessages(null)
    }

    fun disconnect() {
        handler.removeCallbacksAndMessages(null)
        authenticated = false
        webSocket?.close(1000, "Viewer berhenti")
        webSocket = null
    }

    fun sendControl(json: JSONObject) {
        webSocket?.send(json.put("type", "control").toString())
    }

    fun sendSettings(fps: Int, quality: Int, width: Int) {
        webSocket?.send(
            JSONObject()
                .put("type", "settings")
                .put("fps", fps)
                .put("quality", quality)
                .put("width", width)
                .toString(),
        )
    }

    /** Mengirim file pilihan pengguna ke HP modem di thread latar. */
    fun sendFile(uri: Uri) {
        if (webSocket == null) {
            onFileMessage("Sambungkan Viewer dulu sebelum mengirim file.")
            return
        }
        ioExecutor.execute {
            FileTransfer.sendFile(
                context = appContext,
                uri = uri,
                send = { text -> webSocket?.send(text) == true },
                onProgress = { onFileMessage(it) },
                onDone = { onFileMessage(it) },
                onError = { onFileMessage(it) },
            )
        }
    }

    companion object {
        private const val HELLO_RETRY_MS = 5_000L
        private const val MAX_HELLO_ATTEMPTS = 6
    }
}
