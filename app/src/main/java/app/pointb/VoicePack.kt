package app.pointb

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The offline voice model (Supertonic 3: one model speaks Russian and English, five women's
 * and five men's voices). It is downloaded once, about 145 MB, and then works without a network.
 */
class VoicePack(private val context: Context) {
    val dir = File(context.filesDir, "voice").apply { mkdirs() }
    private val manifestFile = File(dir, "voice.json")

    fun file(name: String): File = File(dir, name)

    /** True when every file of the model is on the phone, whole. */
    fun installed(): Boolean {
        return try {
            if (!manifestFile.isFile) return false
            val files = JSONObject(manifestFile.readText()).getJSONArray("files")
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                if (File(dir, f.getString("name")).length() != f.getLong("size")) return false
            }
            files.length() > 0
        } catch (e: Exception) {
            false
        }
    }

    /** Downloads what is missing; an interrupted download goes on from where it stopped. */
    fun install(progress: (done: Long, total: Long) -> Unit) {
        val manifest = JSONObject(String(fetch(BASE_URL + "voice.json")))
        val files = manifest.getJSONArray("files")
        var total = 0L
        for (i in 0 until files.length()) total += files.getJSONObject(i).getLong("size")
        var done = 0L
        for (i in 0 until files.length()) {
            val f = files.getJSONObject(i)
            val name = f.getString("name")
            val size = f.getLong("size")
            val target = File(dir, name)
            if (target.length() != size) {
                val part = File(dir, "$name.part")
                if (part.length() > size) part.delete()
                download(BASE_URL + name, part, size) { got -> progress(done + got, total) }
                val sha = f.optString("sha256", "")
                if (sha.isNotEmpty() && !sha.equals(sha256(part), ignoreCase = true)) {
                    part.delete()
                    throw IOException(Lang.text(context, R.string.err_file_damaged, name))
                }
                target.delete()
                if (!part.renameTo(target)) throw IOException(Lang.text(context, R.string.err_save, name))
            }
            done += size
            progress(done, total)
        }
        manifestFile.writeText(manifest.toString())
    }

    private fun open(url: String, from: Long): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        return c
    }

    private fun fetch(url: String): ByteArray {
        val c = open(url, 0)
        try {
            if (c.responseCode != 200) throw IOException(Lang.text(context, R.string.err_server, c.responseCode.toString()))
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private fun download(url: String, part: File, size: Long, onBytes: (Long) -> Unit) {
        var have = part.length()
        if (have == size) return
        val c = open(url, have)
        try {
            val code = c.responseCode
            if (code == 200) {
                have = 0                       // the server sent the whole file again
            } else if (code != 206) {
                throw IOException(Lang.text(context, R.string.err_server, code.toString()))
            }
            FileOutputStream(part, have > 0).use { out ->
                c.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16)
                    var last = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        have += n
                        if (have - last > 400_000) {
                            last = have
                            onBytes(have)
                        }
                    }
                }
            }
            if (have != size) throw IOException(Lang.text(context, R.string.err_download_cut))
        } finally {
            c.disconnect()
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val BASE_URL = "https://github.com/Moon-proxy/point-b/releases/download/voice/"
        const val SIZE_MB = 145
    }
}
