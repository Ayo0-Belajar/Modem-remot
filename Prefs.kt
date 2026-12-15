package id.modemremote.core

import android.content.Context
import java.security.SecureRandom
import java.util.UUID

object Prefs {
    private const val NAME = "modemremote"
    private const val KEY_PIN = "host_pin"
    private const val KEY_SECRET = "host_secret"
    private const val KEY_RELAY = "relay_url"
    private const val KEY_ENABLED = "host_enabled"
    const val DEFAULT_RELAY = "wss://modemremote-relay.contoh.workers.dev/ws"

    private fun prefs(context: Context) =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun hostPin(context: Context): String {
        val p = prefs(context)
        var pin = p.getString(KEY_PIN, null)
        if (pin == null) {
            pin = String.format("%06d", SecureRandom().nextInt(1_000_000))
            p.edit().putString(KEY_PIN, pin).apply()
        }
        return pin
    }

    fun hostSecret(context: Context): String {
        val p = prefs(context)
        var secret = p.getString(KEY_SECRET, null)
        if (secret == null) {
            secret = UUID.randomUUID().toString() + UUID.randomUUID().toString()
            p.edit().putString(KEY_SECRET, secret).apply()
        }
        return secret
    }

    fun relayUrl(context: Context): String =
        prefs(context).getString(KEY_RELAY, DEFAULT_RELAY) ?: DEFAULT_RELAY

    fun setRelayUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_RELAY, url.trim()).apply()
    }

    fun hostEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    fun setHostEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }
}
