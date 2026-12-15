package id.modemremote.features.host

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import id.modemremote.App
import id.modemremote.MainActivity
import id.modemremote.R
import id.modemremote.core.Prefs
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

/**
 * Host: menyambung keluar ke relay (tanpa VPN, hotspot tidak terganggu),
 * mengirim tangkapan layar berkala saat viewer terhubung, dan menjalankan
 * perintah kontrol viewer. Notifikasi permanen selalu terlihat.
 */
class HostService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    // Tanpa pingInterval protokol: relay Cloudflare (hibernasi) tidak
    // membalas ping frame, koneksi putus tiap 20 detik. Heartbeat teks
    // "ping" di scheduleStatus yang dijawab otomatis "pong" oleh relay.
    private val client = OkHttpClient.Builder().build()

    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var running = false
    @Volatile private var viewerConnected = false
    @Volatile private var fps = 2
    @Volatile private var quality = 60
    @Volatile private var frameWidth = 720
    @Volatile private var capturing = false
    private val encoding = AtomicBoolean(false)
    private val frameRunnable = Runnable { captureAndSend() }
    private var reconnectDelayMs = 2_000L
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ModemRemote:host").apply {
            setReferenceCounted(false)
            acquire()
        }
        startForegroundWithNotification("Menyiapkan koneksi ke relay…")
        connect()
        scheduleStatus()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.setHostEnabled(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        viewerConnected = false
        handler.removeCallbacksAndMessages(null)
        webSocket?.close(1000, "Host berhenti")
        webSocket = null
        wakeLock?.release()
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun connect() {
        if (!running) return
        val url = Prefs.relayUrl(this)
        val request = try {
            Request.Builder().url(url).build()
        } catch (e: IllegalArgumentException) {
            updateNotification("URL relay tidak valid. Perbaiki di aplikasi.")
            handler.postDelayed({ connect() }, 30_000L)
            return
        }
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                reconnectDelayMs = 2_000L
                val hello = JSONObject()
                    .put("type", "host_hello")
                    .put("pin", Prefs.hostPin(this@HostService))
                    .put("secret", Prefs.hostSecret(this@HostService))
                    .put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}")
                ws.send(hello.toString())
                updateNotification("Tersambung ke relay. PIN ${Prefs.hostPin(this@HostService)}")
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleMessage(text)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                viewerConnected = false
                scheduleReconnect()
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                viewerConnected = false
                scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        if (!running) return
        updateNotification("Koneksi relay terputus. Menyambung ulang…")
        handler.postDelayed({ connect() }, reconnectDelayMs)
        reconnectDelayMs = (reconnectDelayMs * 2).coerceAtMost(60_000L)
    }

    private fun handleMessage(text: String) {
        val json = try {
            JSONObject(text)
        } catch (e: Exception) {
            return
        }
        when (json.optString("type")) {
            "viewer_joined" -> {
                viewerConnected = true
                updateNotification("Viewer sedang melihat layar HP ini.")
                sendStatus()
                scheduleFrame(0L)
            }
            "viewer_left" -> {
                viewerConnected = false
                handler.removeCallbacks(frameRunnable)
                updateNotification("Tersambung ke relay. PIN ${Prefs.hostPin(this)}")
            }
            "settings" -> {
                fps = json.optInt("fps", fps).coerceIn(1, 5)
                quality = json.optInt("quality", quality).coerceIn(30, 90)
                frameWidth = json.optInt("width", frameWidth).coerceIn(360, 1080)
            }
            "control" -> handleControl(json)
            "ping" -> webSocket?.send(JSONObject().put("type", "pong").toString())
        }
    }

    private fun handleControl(json: JSONObject) {
        val service = RemoteAccessibilityService.instance
        if (service == null) {
            sendError("Aksesibilitas ModemRemote belum aktif di HP modem.")
            return
        }
        when (json.optString("action")) {
            "tap" -> service.tap(
                json.optDouble("x", 0.5).toFloat(),
                json.optDouble("y", 0.5).toFloat(),
            )
            "swipe" -> service.swipe(
                json.optDouble("x1", 0.5).toFloat(),
                json.optDouble("y1", 0.5).toFloat(),
                json.optDouble("x2", 0.5).toFloat(),
                json.optDouble("y2", 0.5).toFloat(),
                json.optLong("durationMs", 300L),
            )
            "home", "back", "recents", "power", "notifications", "lock" ->
                service.globalAction(json.optString("action"))
        }
        if (viewerConnected) scheduleFrame(350L)
    }

    private fun scheduleFrame(delayMs: Long) {
        // Satu loop frame saja: jadwal lama diganti, bukan ditambah.
        // Tanpa ini tiap ketukan kontrol bisa menambah loop tangkapan
        // layar baru dan membebani memori HP modem.
        handler.removeCallbacks(frameRunnable)
        handler.postDelayed(frameRunnable, delayMs)
    }

    private fun captureAndSend() {
        if (!running || !viewerConnected || capturing) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            sendError("Tangkapan layar butuh Android 11 ke atas di HP modem.")
            return
        }
        val service = RemoteAccessibilityService.instance
        if (service == null) {
            sendError("Aksesibilitas ModemRemote belum aktif di HP modem.")
            scheduleFrame(2_000L)
            return
        }
        capturing = true
        service.capture { bitmap ->
            capturing = false
            if (bitmap != null) {
                if (viewerConnected && encoding.compareAndSet(false, true)) {
                    ioExecutor.execute {
                        try {
                            encodeAndSend(bitmap)
                        } finally {
                            encoding.set(false)
                        }
                    }
                } else {
                    // Viewer sudah putus atau encode frame sebelumnya
                    // belum selesai: buang frame ini, jangan antre
                    // bitmap utuh di memori.
                    bitmap.recycle()
                }
            }
            if (viewerConnected) scheduleFrame(1000L / fps)
        }
    }

    private fun encodeAndSend(source: Bitmap) {
        try {
            val scale = frameWidth.toFloat() / source.width
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    source,
                    frameWidth,
                    (source.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                source
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val frame = JSONObject()
                .put("type", "frame")
                .put("w", scaled.width)
                .put("h", scaled.height)
                .put("data", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
            webSocket?.send(frame.toString())
            if (scaled !== source) scaled.recycle()
        } catch (e: Exception) {
            // Frame berikutnya akan dicoba lagi.
        } finally {
            source.recycle()
        }
    }

    private fun scheduleStatus() {
        handler.postDelayed({
            webSocket?.send("ping")
            if (viewerConnected) sendStatus()
            if (running) scheduleStatus()
        }, 10_000L)
    }

    private fun sendStatus() {
        val message = JSONObject()
            .put("type", "status")
            .put("status", DeviceStatus.collect(this))
        webSocket?.send(message.toString())
    }

    private fun sendError(message: String) {
        webSocket?.send(
            JSONObject().put("type", "error").put("message", message).toString(),
        )
    }

    private fun startForegroundWithNotification(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, HostService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, App.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("ModemRemote Host berjalan")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Berhenti", stopIntent)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "id.modemremote.STOP_HOST"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, HostService::class.java),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HostService::class.java))
        }
    }
}
