package id.modemremote.features.host

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import java.util.concurrent.Executors

/**
 * Layanan aksesibilitas yang transparan: hanya mengambil tangkapan layar dan
 * menjalankan gestur dari viewer ber-PIN. Tidak membaca isi layar/teks.
 */
class RemoteAccessibilityService : AccessibilityService() {

    private val captureExecutor = Executors.newSingleThreadExecutor()

    // Antre gestur: segmen drag pendek dari Viewer dieksekusi satu per
    // satu berurutan, tidak saling menimpa. Antre dibatasi; segmen
    // tertua dibuang bila Viewer mengirim lebih cepat dari eksekusi.
    private val gestureQueue = ArrayDeque<Pair<Path, Long>>()
    private var gestureRunning = false

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        gestureQueue.clear()
        gestureRunning = false
        captureExecutor.shutdown()
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun screenSize(): Pair<Int, Int> {
        val metrics = resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    /** Mengambil satu tangkapan layar. Butuh Android 11 (API 30) ke atas. */
    @RequiresApi(Build.VERSION_CODES.R)
    fun capture(onResult: (Bitmap?) -> Unit) {
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            captureExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val bitmap = try {
                        val wrapped = Bitmap.wrapHardwareBuffer(
                            result.hardwareBuffer,
                            result.colorSpace,
                        )
                        val copy = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        wrapped?.recycle()
                        copy
                    } catch (e: Exception) {
                        null
                    }
                    result.hardwareBuffer.close()
                    onResult(bitmap)
                }

                override fun onFailure(errorCode: Int) {
                    onResult(null)
                }
            },
        )
    }

    fun tap(xRatio: Float, yRatio: Float) {
        val (w, h) = screenSize()
        val path = Path().apply { moveTo(xRatio * w, yRatio * h) }
        dispatch(path, 60L)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        val (w, h) = screenSize()
        val path = Path().apply {
            moveTo(x1 * w, y1 * h)
            lineTo(x2 * w, y2 * h)
        }
        dispatch(path, durationMs.coerceIn(30L, 1500L))
    }

    /** Tekan lama di satu titik (mis. membuka menu konteks). */
    fun longPress(xRatio: Float, yRatio: Float) {
        val (w, h) = screenSize()
        val path = Path().apply { moveTo(xRatio * w, yRatio * h) }
        dispatch(path, 650L)
    }

    private fun dispatch(path: Path, durationMs: Long) {
        synchronized(gestureQueue) {
            if (gestureQueue.size >= MAX_QUEUED_GESTURES) {
                gestureQueue.removeFirst()
            }
            gestureQueue.addLast(path to durationMs)
            if (gestureRunning) return
            gestureRunning = true
        }
        dispatchNext()
    }

    private fun dispatchNext() {
        val berikut = synchronized(gestureQueue) {
            if (gestureQueue.isEmpty()) {
                gestureRunning = false
                null
            } else {
                gestureQueue.removeFirst()
            }
        } ?: return
        val (path, durationMs) = berikut
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()
        val terkirim = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    dispatchNext()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    dispatchNext()
                }
            },
            null,
        )
        if (!terkirim) dispatchNext()
    }

    fun globalAction(name: String): Boolean {
        val action = when (name) {
            "home" -> GLOBAL_ACTION_HOME
            "back" -> GLOBAL_ACTION_BACK
            "recents" -> GLOBAL_ACTION_RECENTS
            "power" -> GLOBAL_ACTION_POWER_DIALOG
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "lock" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                GLOBAL_ACTION_LOCK_SCREEN
            } else {
                return false
            }
            else -> return false
        }
        return performGlobalAction(action)
    }

    companion object {
        private const val MAX_QUEUED_GESTURES = 16

        @Volatile
        var instance: RemoteAccessibilityService? = null
            private set

        fun isRunning(): Boolean = instance != null
    }
}
