package id.modemremote

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import id.modemremote.core.Prefs
import id.modemremote.databinding.ActivityMainBinding
import id.modemremote.features.host.HostService
import id.modemremote.features.host.RemoteAccessibilityService
import id.modemremote.features.viewer.ViewerClient
import kotlin.math.hypot
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var viewer: ViewerClient? = null
    private var viewerConnected = false
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var frameWidthPx = 0
    private var frameHeightPx = 0
    private var lastSentX = 0f
    private var lastSentY = 0f
    private var lastSentAt = 0L
    private var dragging = false
    private var longPressed = false
    private val touchHandler = Handler(Looper.getMainLooper())
    private val longPressRunnable = Runnable {
        if (!dragging && viewerConnected) {
            longPressed = true
            val titik = downView?.let { mapTouch(it, downX, downY) }
            if (titik != null) {
                viewer?.sendControl(
                    JSONObject()
                        .put("action", "longpress")
                        .put("x", titik.first.toDouble())
                        .put("y", titik.second.toDouble()),
                )
            }
        }
    }
    private var pinVisible = false
    private var fullscreen = false
    private var twoFingerTap = false
    private var downView: View? = null

    private val viewerFilePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            takePersistable(uri)
            if (viewerConnected) {
                binding.fileStatus.text = "Menyiapkan file untuk dikirim…"
                viewer?.sendFile(uri)
            } else {
                toast("Sambungkan Viewer dulu sebelum mengirim file.")
            }
        }
    }

    private val hostFilePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            takePersistable(uri)
            if (Prefs.hostEnabled(this)) {
                binding.hostFileStatus.text = "Menyiapkan file untuk dikirim ke Viewer…"
                HostService.sendFile(this, uri)
            } else {
                toast("Nyalakan Host dulu sebelum mengirim file.")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.relayUrl.setText(Prefs.relayUrl(this))
        binding.appVersion.text = "Versi ${appVersionName()}"
        showHostPin()
        refreshHostUi()

        binding.hostToggle.setOnClickListener { toggleHost() }
        binding.accessibilityButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.batteryButton.setOnClickListener { requestBatteryExemption() }
        binding.viewerToggle.setOnClickListener { toggleViewer() }
        binding.pinToggle.setOnClickListener {
            pinVisible = !pinVisible
            showHostPin()
        }
        binding.viewerSendFile.setOnClickListener {
            if (viewerConnected) {
                viewerFilePicker.launch(arrayOf("*/*"))
            } else {
                toast("Sambungkan Viewer dulu sebelum mengirim file.")
            }
        }
        binding.hostSendFile.setOnClickListener {
            if (Prefs.hostEnabled(this)) {
                hostFilePicker.launch(arrayOf("*/*"))
            } else {
                toast("Nyalakan Host dulu sebelum mengirim file.")
            }
        }

        binding.btnFullscreen.setOnClickListener { enterFullscreen() }
        binding.fsBack.setOnClickListener { sendGlobal("back") }
        binding.fsHome.setOnClickListener { sendGlobal("home") }
        binding.fsRecents.setOnClickListener { sendGlobal("recents") }
        binding.fsPower.setOnClickListener { sendGlobal("power") }
        binding.fsExit.setOnClickListener { exitFullscreen() }
        onBackPressedDispatcher.addCallback(this) {
            if (fullscreen) {
                exitFullscreen()
            } else {
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        }

        binding.btnBack.setOnClickListener { sendGlobal("back") }
        binding.btnHome.setOnClickListener { sendGlobal("home") }
        binding.btnRecents.setOnClickListener { sendGlobal("recents") }
        binding.btnPower.setOnClickListener { sendGlobal("power") }

        binding.fpsSlider.addOnChangeListener { _, value, _ ->
            binding.fpsLabel.text = fpsLabelText(value.toInt())
            sendViewerSettings()
        }
        binding.qualitySlider.addOnChangeListener { _, value, _ ->
            binding.qualityLabel.text = qualityLabelText(value.toInt())
            sendViewerSettings()
        }
        binding.widthSlider.addOnChangeListener { _, value, _ ->
            binding.widthLabel.text = widthLabelText(value.toInt())
            sendViewerSettings()
        }

        binding.fpsLabel.text = fpsLabelText(binding.fpsSlider.value.toInt())
        binding.qualityLabel.text = qualityLabelText(binding.qualitySlider.value.toInt())
        binding.widthLabel.text = widthLabelText(binding.widthSlider.value.toInt())
        setupScreenTouch(binding.screenImage)
        setupScreenTouch(binding.fullscreenImage)
        requestNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        refreshHostUi()
    }

    override fun onDestroy() {
        viewer?.disconnect()
        super.onDestroy()
    }

    private fun refreshHostUi() {
        val enabled = Prefs.hostEnabled(this)
        binding.hostToggle.text = if (enabled) "Matikan Host" else "Nyalakan Host"
        val accessibility = if (RemoteAccessibilityService.isRunning()) {
            "Aksesibilitas aktif."
        } else {
            "Aksesibilitas belum aktif — nyalakan ModemRemote Kontrol Layar di Pengaturan."
        }
        val androidNote = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            " HP ini Android di bawah 11, tangkapan layar tidak didukung."
        } else {
            ""
        }
        binding.hostStatus.text = if (enabled) {
            "Host dinyalakan dan akan jalan lagi setelah restart. $accessibility$androidNote"
        } else {
            "Host belum berjalan. $accessibility$androidNote"
        }
    }

    private fun toggleHost() {
        saveRelayUrl()
        if (Prefs.hostEnabled(this)) {
            Prefs.setHostEnabled(this, false)
            HostService.stop(this)
            toast("Host dimatikan.")
        } else {
            Prefs.setHostEnabled(this, true)
            HostService.start(this)
            toast("Host dinyalakan.")
        }
        refreshHostUi()
    }

    private fun toggleViewer() {
        if (viewerConnected) {
            viewer?.disconnect()
            viewerConnected = false
            binding.viewerToggle.text = "Sambungkan"
            binding.viewerStatus.text = "Terputus."
            if (fullscreen) exitFullscreen()
            return
        }
        saveRelayUrl()
        val pin = binding.viewerPin.text?.toString()?.trim().orEmpty()
        if (pin.length != 6 || pin.any { !it.isDigit() }) {
            toast("PIN harus 6 digit angka.")
            return
        }
        viewer = ViewerClient(
            context = this,
            onFrame = { bitmap -> runOnUiThread { showFrame(bitmap) } },
            onStatus = { status -> runOnUiThread { showStatus(status) } },
            onMessage = { message ->
                runOnUiThread {
                    binding.viewerStatus.text = message
                    if (message.contains("auth_ok") || message.contains("host_online")) {
                        sendViewerSettings()
                    }
                }
            },
            onFileMessage = { message ->
                runOnUiThread { binding.fileStatus.text = message }
            },
            onDisconnected = {
                runOnUiThread {
                    viewerConnected = false
                    binding.viewerToggle.text = "Sambungkan"
                    if (fullscreen) {
                        exitFullscreen()
                        binding.viewerStatus.text =
                            "Koneksi terputus. Keluar dari layar penuh."
                    }
                }
            },
        )
        viewerConnected = true
        binding.viewerToggle.text = "Putuskan"
        binding.viewerStatus.text = "Menyambung ke relay…"
        viewer?.connect(Prefs.relayUrl(this), pin)
        // Settings dikirim setelah auth_ok lewat onMessage, bukan sebelum
        // socket terbuka: pesan sebelum hello membuat relay menutup socket.
    }

    private fun showFrame(bitmap: Bitmap) {
        frameWidthPx = bitmap.width
        frameHeightPx = bitmap.height
        binding.screenImage.setImageBitmap(bitmap)
        binding.fullscreenImage.setImageBitmap(bitmap)
        binding.viewerStatus.text = "Tersambung. Ketuk atau geser gambar untuk mengontrol HP modem."
    }

    private fun showStatus(status: JSONObject) {
        val lines = mutableListOf<String>()
        if (status.has("deviceModel")) lines += "Perangkat: ${status.optString("deviceModel")}"
        if (status.has("batteryPercent")) {
            val charging = if (status.optBoolean("charging")) " (mengisi)" else ""
            lines += "Baterai: ${status.optInt("batteryPercent")}%$charging"
        }
        if (status.has("batteryTempC")) {
            lines += "Suhu baterai: ${status.optDouble("batteryTempC")} °C"
        }
        lines += "Jaringan: ${status.optString("network", "-")}" +
            if (status.has("signalDbm")) " (${status.optInt("signalDbm")} dBm)" else ""
        lines += "Hotspot: ${status.optString("hotspot", "Tidak diketahui")}"
        if (status.has("mobileDataSinceBootMb")) {
            lines += "Data seluler sejak restart: ${status.optLong("mobileDataSinceBootMb")} MB"
        }
        if (status.has("uptimeMinutes")) {
            lines += "Menyala sejak: ${status.optLong("uptimeMinutes")} menit"
        }
        lines += "Aksesibilitas: ${if (status.optBoolean("accessibilityOn")) "aktif" else "belum aktif"}"
        if (status.has("screenW") && status.has("screenH")) {
            lines += "Ukuran layar HP modem: ${status.optInt("screenW")} x ${status.optInt("screenH")}"
        }
        binding.deviceStatus.text = lines.joinToString("\n")
    }

    /**
     * Petakan titik sentuh di ImageView ke koordinat ternormalisasi
     * (0..1) pada gambar sebenarnya. Gambar fitCenter berletterbox:
     * ada pita hitam di sisi yang lebih longgar, jadi koordinat harus
     * dihitung dari persegi gambar yang tampil, bukan seluruh view.
     * Sentuhan di pita hitam dijepit ke tepi gambar terdekat.
     */
    private fun mapTouch(view: android.view.View, x: Float, y: Float): Pair<Float, Float>? {
        if (view.width <= 0 || view.height <= 0) return null
        if (frameWidthPx <= 0 || frameHeightPx <= 0) {
            return (x / view.width).coerceIn(0f, 1f) to (y / view.height).coerceIn(0f, 1f)
        }
        val skala = minOf(
            view.width.toFloat() / frameWidthPx,
            view.height.toFloat() / frameHeightPx,
        )
        val lebarTampil = frameWidthPx * skala
        val tinggiTampil = frameHeightPx * skala
        val kiri = (view.width - lebarTampil) / 2f
        val atas = (view.height - tinggiTampil) / 2f
        val nx = ((x - kiri) / lebarTampil).coerceIn(0f, 1f)
        val ny = ((y - atas) / tinggiTampil).coerceIn(0f, 1f)
        return nx to ny
    }

    private fun sendSwipeSegment(x1: Float, y1: Float, x2: Float, y2: Float) {
        viewer?.sendControl(
            JSONObject()
                .put("action", "swipe")
                .put("x1", x1.toDouble())
                .put("y1", y1.toDouble())
                .put("x2", x2.toDouble())
                .put("y2", y2.toDouble())
                .put("durationMs", DRAG_SEGMENT_MS),
        )
        lastSentX = x2
        lastSentY = y2
        lastSentAt = System.currentTimeMillis()
    }

    private fun setupScreenTouch(imageView: android.widget.ImageView) {
        imageView.setOnTouchListener { view, event ->
            if (!viewerConnected) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> {
                    // Ketuk dua jari di layar penuh: sembunyi/tampil tombol.
                    if (fullscreen && event.pointerCount >= 2) {
                        twoFingerTap = true
                        dragging = false
                        touchHandler.removeCallbacks(longPressRunnable)
                        binding.fullscreenBar.visibility =
                            if (binding.fullscreenBar.visibility == View.VISIBLE) {
                                View.GONE
                            } else {
                                View.VISIBLE
                            }
                    }
                    true
                }
                MotionEvent.ACTION_DOWN -> {
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    downView = view
                    twoFingerTap = false
                    downX = event.x
                    downY = event.y
                    downTime = event.eventTime
                    dragging = false
                    longPressed = false
                    val titik = mapTouch(view, event.x, event.y)
                    if (titik != null) {
                        lastSentX = titik.first
                        lastSentY = titik.second
                    }
                    lastSentAt = 0L
                    touchHandler.removeCallbacks(longPressRunnable)
                    touchHandler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val geser = hypot(event.x - downX, event.y - downY)
                    if (geser > DRAG_THRESHOLD_PX) {
                        if (!dragging) {
                            dragging = true
                            touchHandler.removeCallbacks(longPressRunnable)
                        }
                        // Drag berkelanjutan: kirim segmen pendek berkala
                        // supaya layar HP modem mengikuti jari, bukan
                        // menunggu jari dilepas.
                        val sekarang = System.currentTimeMillis()
                        val titik = mapTouch(view, event.x, event.y)
                        if (titik != null && sekarang - lastSentAt >= DRAG_THROTTLE_MS) {
                            val jarak = hypot(titik.first - lastSentX, titik.second - lastSentY)
                            if (jarak >= DRAG_MIN_DISTANCE) {
                                sendSwipeSegment(lastSentX, lastSentY, titik.first, titik.second)
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touchHandler.removeCallbacks(longPressRunnable)
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    val titik = mapTouch(view, event.x, event.y)
                    if (event.actionMasked == MotionEvent.ACTION_UP && titik != null &&
                        !twoFingerTap
                    ) {
                        val geser = hypot(event.x - downX, event.y - downY)
                        if (longPressed) {
                            // Gestur tahan sudah terkirim saat jari menahan.
                        } else if (dragging || geser > DRAG_THRESHOLD_PX) {
                            // Segmen terakhir sampai titik lepas jari.
                            val jarak = hypot(titik.first - lastSentX, titik.second - lastSentY)
                            if (jarak >= DRAG_MIN_DISTANCE) {
                                sendSwipeSegment(lastSentX, lastSentY, titik.first, titik.second)
                            }
                        } else {
                            viewer?.sendControl(
                                JSONObject()
                                    .put("action", "tap")
                                    .put("x", titik.first.toDouble())
                                    .put("y", titik.second.toDouble()),
                            )
                        }
                    }
                    dragging = false
                    longPressed = false
                    twoFingerTap = false
                    view.performClick()
                    true
                }
                else -> false
            }
        }
    }

    private fun enterFullscreen() {
        if (!viewerConnected) {
            toast("Sambungkan Viewer dulu, baru masuk Layar Penuh.")
            return
        }
        fullscreen = true
        binding.mainScroll.visibility = View.GONE
        binding.fullscreenRoot.visibility = View.VISIBLE
        binding.fullscreenBar.visibility = View.VISIBLE
        // Orientasi mengikuti gambar HP modem; layar HP portrait tetap
        // portrait, tidak dipaksa landscape.
        requestedOrientation = if (frameWidthPx > frameHeightPx && frameHeightPx > 0) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        toast("Layar penuh. Ketuk dua jari untuk tombol, Keluar untuk kembali.")
    }

    private fun exitFullscreen() {
        fullscreen = false
        binding.fullscreenRoot.visibility = View.GONE
        binding.mainScroll.visibility = View.VISIBLE
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
    }

    private fun fpsLabelText(fps: Int): String =
        "Kecepatan gambar: $fps per detik" + when {
            fps >= 7 -> " (paling responsif, lebih boros data & baterai HP modem)"
            fps <= 2 -> " (hemat data & baterai, gerakan patah-patah)"
            else -> " (seimbang)"
        }

    private fun qualityLabelText(quality: Int): String =
        "Kualitas gambar: $quality" + when {
            quality >= 80 -> " (paling jernih, data lebih besar, kurang responsif)"
            quality <= 40 -> " (paling ringan & responsif, gambar kurang jernih)"
            else -> " (seimbang)"
        }

    private fun widthLabelText(width: Int): String =
        "Lebar gambar: $width" + when (width) {
            480 -> " (paling ringan & responsif, teks kecil kurang terbaca)"
            720 -> " (paling jernih, data lebih besar, kurang responsif)"
            else -> " (seimbang, disarankan)"
        }

    private fun sendGlobal(action: String) {
        if (!viewerConnected) {
            toast("Sambungkan Viewer dulu.")
            return
        }
        viewer?.sendControl(JSONObject().put("action", action))
    }

    private fun sendViewerSettings() {
        viewer?.sendSettings(
            binding.fpsSlider.value.toInt(),
            binding.qualitySlider.value.toInt(),
            binding.widthSlider.value.toInt(),
        )
    }

    private fun saveRelayUrl() {
        val url = binding.relayUrl.text?.toString()?.trim().orEmpty()
        if (url.isNotEmpty()) Prefs.setRelayUrl(this, url)
    }

    private fun requestBatteryExemption() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName"),
                ),
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                10,
            )
        }
    }

    private fun showHostPin() {
        // PIN default tersembunyi agar aman saat screenshot dibagikan.
        binding.hostPin.text = if (pinVisible) {
            "PIN HP ini: ${Prefs.hostPin(this)}"
        } else {
            "PIN HP ini: ••••••"
        }
        binding.pinToggle.text = if (pinVisible) "Sembunyikan PIN" else "Lihat PIN"
    }

    private fun appVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "1.5"
    } catch (e: Exception) {
        "1.5"
    }

    private fun takePersistable(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (e: Exception) {
            // Sebagian penyedia file tidak menawarkan izin persisten;
            // izin sementara dari intent tetap cukup untuk kiriman ini.
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val DRAG_THRESHOLD_PX = 24f
        private const val DRAG_THROTTLE_MS = 90L
        private const val DRAG_SEGMENT_MS = 90L
        private const val DRAG_MIN_DISTANCE = 0.004f
        private const val LONG_PRESS_MS = 500L
    }
}
