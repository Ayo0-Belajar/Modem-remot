package id.modemremote

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ModemRemote Host",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Menunjukkan Host ModemRemote sedang berjalan dan siap diremot."
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "modemremote_host"
    }
}
