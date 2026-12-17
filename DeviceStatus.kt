package id.modemremote.features.host

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import org.json.JSONObject

object DeviceStatus {

    fun collect(context: Context): JSONObject {
        val json = JSONObject()
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (battery != null) {
            val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0 && scale > 0) json.put("batteryPercent", level * 100 / scale)
            val tempTenths = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            if (tempTenths != Int.MIN_VALUE) json.put("batteryTempC", tempTenths / 10.0)
            val status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            json.put(
                "charging",
                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL,
            )
        }

        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        if (caps != null) {
            json.put(
                "network",
                when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Seluler"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                    else -> "Lainnya"
                },
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val strength = caps.signalStrength
                if (strength != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) {
                    json.put("signalDbm", strength)
                }
            }
            json.put("internet", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        } else {
            json.put("network", "Tidak ada jaringan")
            json.put("internet", false)
        }

        json.put("hotspot", hotspotState(context))

        val mobileBytes = TrafficStats.getMobileRxBytes() + TrafficStats.getMobileTxBytes()
        if (mobileBytes > 0) json.put("mobileDataSinceBootMb", mobileBytes / (1024 * 1024))

        json.put("uptimeMinutes", SystemClock.elapsedRealtime() / 60_000)
        json.put("androidVersion", Build.VERSION.RELEASE ?: "")
        json.put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
        json.put("accessibilityOn", RemoteAccessibilityService.isRunning())
        RemoteAccessibilityService.instance?.let { service ->
            val (screenW, screenH) = service.screenSize()
            json.put("screenW", screenW)
            json.put("screenH", screenH)
        }
        return json
    }

    /** Status hotspot tidak ada API publik; coba refleksi, jujur bila tidak diketahui. */
    private fun hotspotState(context: Context): String {
        return try {
            val wifi = context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as WifiManager
            val method = wifi.javaClass.getDeclaredMethod("isWifiApEnabled")
            method.isAccessible = true
            if (method.invoke(wifi) as Boolean) "Menyala" else "Mati"
        } catch (e: Exception) {
            "Tidak diketahui"
        }
    }
}
