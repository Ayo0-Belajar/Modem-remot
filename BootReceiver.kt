package id.modemremote.features.host

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import id.modemremote.core.Prefs

/** Menyalakan Host lagi setelah HP restart, bila sebelumnya diaktifkan pemilik. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            if (Prefs.hostEnabled(context)) {
                HostService.start(context)
            }
        }
    }
}
