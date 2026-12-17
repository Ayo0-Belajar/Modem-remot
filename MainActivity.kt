package id.modemremote

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import id.modemremote.core.Prefs
import id.modemremote.databinding.ActivityMainBinding
import id.modemremote.features.host.HostService
import id.modemremote.features.host.RemoteAccessibilityService
import id.modemremote.features.viewer.ViewerClient
import kotlin.math.abs
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var viewer: ViewerClient? = null
    private var viewerConnected = false
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var pinVisible = false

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

        binding.btnBack.setOnClickListener { sendGlobal("back") }
        binding.btnHome.setOnClickListener { sendGlobal("home") }
        binding.btnRecents.setOnClickListener { sendGlobal("recents") }
        binding.btnPower.setOnClickListener { sendGlobal("power") }

        binding.fpsSlider.addOnChangeListener { _, value, _ ->
            binding.fpsLabel.text = "Kecepatan gambar: ${value.toInt()} per detik"
            sendViewerSettings()
        }
        binding.qualitySlider.addOnChangeListener { _, value, _ ->
            binding.qualityLabel.text = "Kualitas gambar: ${value.toInt()}"
            sendViewerSettings()
        }

        setupScreenTouch()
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
        binding.screenImage.setImageBitmap(bitmap)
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
        binding.deviceStatus.text = lines.joinToString("\n")
    }

    private fun setupScreenTouch() {
        binding.screenImage.setOnTouchListener { view, event ->
            if (!viewerConnected) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downTime = event.eventTime
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val x1 = (downX / view.width).coerceIn(0f, 1f)
                    val y1 = (downY / view.height).coerceIn(0f, 1f)
                    val x2 = (event.x / view.width).coerceIn(0f, 1f)
                    val y2 = (event.y / view.height).coerceIn(0f, 1f)
                    val moved = abs(event.x - downX) + abs(event.y - downY)
                    if (moved < 24f) {
                        viewer?.sendControl(
                            JSONObject()
                                .put("action", "tap")
                                .put("x", x2.toDouble())
                                .put("y", y2.toDouble()),
                        )
                    } else {
                        viewer?.sendControl(
                            JSONObject()
                                .put("action", "swipe")
                                .put("x1", x1.toDouble())
                                .put("y1", y1.toDouble())
                                .put("x2", x2.toDouble())
                                .put("y2", y2.toDouble())
                                .put("durationMs", (event.eventTime - downTime).coerceIn(80L, 1200L)),
                        )
                    }
                    view.performClick()
                    true
                }
                else -> false
            }
        }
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
        packageManager.getPackageInfo(packageName, 0).versionName ?: "1.1"
    } catch (e: Exception) {
        "1.1"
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
}
