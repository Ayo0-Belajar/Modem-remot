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

/**
 * Kirim file dua arah Viewer <-> Host lewat relay yang sama.
 * Protokol: file_start (id, name, size, mime), file_chunk (id, index,
 * data base64), file_end (id); penerima membalas file_ack / file_error.
 * Chunk mentah 192 KB -> base64 ~256 KB, aman di bawah batas relay 1,5 MB.
 * File diterima disimpan ke Downloads/ModemRemote lewat MediaStore
 * (Android 10+) atau folder eksternal aplikasi (Android di bawah 10),
 * tanpa izin storage luas.
 */
object FileTransfer {
    const val MAX_FILE_BYTES = 50L * 1024 * 1024
    private const val CHUNK_BYTES = 192 * 1024

    fun isFileType(type: String): Boolean =
        type == "file_start" || type == "file_chunk" || type == "file_end" ||
            type == "file_ack" || type == "file_error"

    /** Mengirim file dari URI SAF. Panggil dari thread latar. */
    fun sendFile(
        context: android.content.Context,
        uri: android.net.Uri,
        send: (String) -> Boolean,
        onProgress: (String) -> Unit,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        try {
            val resolver = context.contentResolver
            var name = "file"
            var size = -1L
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (nameIdx >= 0) cursor.getString(nameIdx)?.let { name = it }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
            if (size > MAX_FILE_BYTES) {
                onError("File $name terlalu besar (${size / (1024 * 1024)} MB). Batas kirim 50 MB.")
                return
            }
            val input = resolver.openInputStream(uri)
                ?: run { onError("File $name tidak bisa dibuka."); return }
            val id = UUID.randomUUID().toString()
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val start = org.json.JSONObject()
                .put("type", "file_start").put("id", id).put("name", name)
                .put("size", size).put("mime", mime)
            if (!send(start.toString())) {
                input.close()
                onError("Koneksi relay belum siap, file $name belum terkirim.")
                return
            }
            val buffer = ByteArray(CHUNK_BYTES)
            var index = 0
            var sent = 0L
            input.use { stream ->
                while (true) {
                    var filled = 0
                    while (filled < buffer.size) {
                        val read = stream.read(buffer, filled, buffer.size - filled)
                        if (read < 0) break
                        filled += read
                    }
                    if (filled == 0) break
                    sent += filled
                    if (sent > MAX_FILE_BYTES) {
                        send(org.json.JSONObject().put("type", "file_error").put("id", id)
                            .put("message", "File melebihi batas 50 MB, pengiriman dibatalkan.").toString())
                        onError("File $name melebihi batas 50 MB, pengiriman dibatalkan.")
                        return
                    }
                    val chunk = org.json.JSONObject()
                        .put("type", "file_chunk").put("id", id).put("index", index)
                        .put("data", android.util.Base64.encodeToString(buffer, 0, filled, android.util.Base64.NO_WRAP))
                    if (!send(chunk.toString())) {
                        onError("Koneksi terputus saat mengirim $name.")
                        return
                    }
                    index++
                    val pct = if (size > 0) " ${sent * 100 / size}%" else ""
                    onProgress("Mengirim $name…$pct")
                }
            }
            val end = org.json.JSONObject().put("type", "file_end").put("id", id)
                .put("size", sent)
            if (!send(end.toString())) {
                onError("Koneksi terputus saat menyelesaikan kiriman $name.")
                return
            }
            onDone("File $name terkirim (${sent / 1024} KB). Menunggu tanda terima…")
        } catch (e: Exception) {
            onError("Gagal mengirim file: ${e.message ?: "kesalahan tidak diketahui"}")
        }
    }

    /** Penerima file; satu transfer aktif pada satu waktu. */
    class Receiver(
        private val context: android.content.Context,
        private val send: (String) -> Boolean,
        private val onProgress: (String) -> Unit,
        private val onDone: (String) -> Unit,
        private val onError: (String) -> Unit,
    ) {
        private var id: String? = null
        private var name: String = "file"
        private var expectedSize: Long = -1
        private var received: Long = 0
        private var nextIndex: Int = 0
        private var output: java.io.OutputStream? = null
        private var mediaUri: android.net.Uri? = null
        private var fallbackFile: java.io.File? = null

        /** Mengembalikan true bila pesan adalah pesan file dan sudah ditangani. */
        fun handle(json: org.json.JSONObject): Boolean {
            when (json.optString("type")) {
                "file_start" -> start(json)
                "file_chunk" -> chunk(json)
                "file_end" -> end(json)
                "file_ack" -> onDone("Tanda terima: ${json.optString("message", "file diterima.")}")
                "file_error" -> {
                    cleanup()
                    onError(json.optString("message", "Pengiriman file gagal."))
                }
                else -> return false
            }
            return true
        }

        private fun start(json: org.json.JSONObject) {
            cleanup()
            id = json.optString("id")
            name = sanitize(json.optString("name", "file"))
            expectedSize = json.optLong("size", -1)
            received = 0
            nextIndex = 0
            if (expectedSize > MAX_FILE_BYTES) {
                fail("File $name ditolak: ukurannya melebihi batas 50 MB.")
                return
            }
            try {
                openOutput(json.optString("mime", "application/octet-stream"))
                onProgress("Menerima $name… 0%")
            } catch (e: Exception) {
                fail("Tidak bisa menyimpan $name: ${e.message ?: "kesalahan penyimpanan"}")
            }
        }

        private fun chunk(json: org.json.JSONObject) {
            if (json.optString("id") != id || output == null) return
            val index = json.optInt("index", -1)
            if (index != nextIndex) {
                fail("Kiriman $name rusak (potongan $index, seharusnya $nextIndex). Minta kirim ulang.")
                return
            }
            try {
                val bytes = android.util.Base64.decode(json.optString("data"), android.util.Base64.DEFAULT)
                received += bytes.size
                if (received > MAX_FILE_BYTES) {
                    fail("Kiriman $name melebihi batas 50 MB, dibatalkan.")
                    return
                }
                output?.write(bytes)
                nextIndex++
                val pct = if (expectedSize > 0) " ${received * 100 / expectedSize}%" else ""
                onProgress("Menerima $name…$pct")
            } catch (e: Exception) {
                fail("Gagal menulis $name: ${e.message ?: "kesalahan penyimpanan"}")
            }
        }

        private fun end(json: org.json.JSONObject) {
            if (json.optString("id") != id) return
            val declared = json.optLong("size", -1)
            try {
                output?.flush()
                output?.close()
                output = null
                if (declared >= 0 && declared != received) {
                    fail("Kiriman $name tidak lengkap ($received dari $declared byte). Minta kirim ulang.")
                    return
                }
                val location = finalizeOutput()
                val doneId = id
                id = null
                mediaUri = null
                fallbackFile = null
                send(org.json.JSONObject().put("type", "file_ack").put("id", doneId)
                    .put("message", "$name diterima dan disimpan di $location").toString())
                onDone("File diterima: $name tersimpan di $location")
            } catch (e: Exception) {
                fail("Gagal menyelesaikan $name: ${e.message ?: "kesalahan penyimpanan"}")
            }
        }

        private fun openOutput(mime: String) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, mime)
                    put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/ModemRemote")
                    put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values,
                ) ?: throw IllegalStateException("MediaStore menolak membuat file")
                mediaUri = uri
                output = context.contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("tidak bisa membuka file tujuan")
            } else {
                val dir = java.io.File(
                    context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS),
                    "ModemRemote",
                )
                dir.mkdirs()
                var file = java.io.File(dir, name)
                var counter = 1
                while (file.exists()) {
                    val dot = name.lastIndexOf('.')
                    val base = if (dot > 0) name.substring(0, dot) else name
                    val ext = if (dot > 0) name.substring(dot) else ""
                    file = java.io.File(dir, "$base ($counter)$ext")
                    counter++
                }
                fallbackFile = file
                output = java.io.FileOutputStream(file)
            }
        }

        private fun finalizeOutput(): String {
            val uri = mediaUri
            if (uri != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
                }
                context.contentResolver.update(uri, values, null, null)
                return "Downloads/ModemRemote/$name"
            }
            return fallbackFile?.absolutePath ?: "Downloads/ModemRemote/$name"
        }

        private fun fail(message: String) {
            val failedId = id
            cleanup()
            if (failedId != null) {
                send(org.json.JSONObject().put("type", "file_error").put("id", failedId)
                    .put("message", message).toString())
            }
            onError(message)
        }

        private fun cleanup() {
            try { output?.close() } catch (_: Exception) { }
            output = null
            mediaUri?.let { try { context.contentResolver.delete(it, null, null) } catch (_: Exception) { } }
            fallbackFile?.let { try { it.delete() } catch (_: Exception) { } }
            mediaUri = null
            fallbackFile = null
            id = null
        }

        private fun sanitize(raw: String): String {
            val clean = raw.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[\\u0000-\\u001f]"), "_").trim()
            return clean.ifEmpty { "file" }.take(120)
        }
    }
}
