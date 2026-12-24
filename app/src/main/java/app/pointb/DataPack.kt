package app.pointb

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * The offline data pack: vector tiles of the city (PMTiles), the search database and
 * the road graph for routing (a Valhalla tile archive with its configuration).
 *
 * It is built by the "data" workflow of this repository and published as assets of
 * the GitHub release tagged `data`. Files are stored under versioned names so that an
 * update never rewrites a file the map engine may still have open.
 */
class DataPack(private val context: Context) {

    class Info(
        val version: String,
        val tiles: File,
        val searchDb: File,
        val bbox: DoubleArray,
        val center: DoubleArray,
        /** Road graph and engine configuration; null in packs built before routing existed. */
        val routing: File?,
        val routingConfig: File?,
    )

    private val dir = File(context.filesDir, "pack").apply { mkdirs() }
    private val manifestFile = File(dir, "manifest.json")

    /** The installed pack, or null when nothing usable is on the device yet. */
    fun installed(): Info? {
        if (!manifestFile.exists()) return null
        return try {
            val info = toInfo(JSONObject(manifestFile.readText()))
            if (info.tiles.length() > 0 && info.searchDb.length() > 0) info else null
        } catch (e: Exception) {
            null
        }
    }

    fun remoteManifest(): JSONObject {
        val c = open(BASE_URL + "manifest.json", 0)
        try {
            if (c.responseCode != 200) throw IOException("manifest: HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    /**
     * Download and install the pack described by [manifest]. Blocking; call off the main thread.
     * [progress] receives (bytes done, bytes total, unpacking?).
     */
    fun install(manifest: JSONObject, progress: (Long, Long, Boolean) -> Unit) {
        val version = manifest.getString("version")
        val files = manifest.getJSONArray("files")
        var total = 0L
        for (i in 0 until files.length()) total += files.getJSONObject(i).getLong("size")
        var doneBefore = 0L

        for (i in 0 until files.length()) {
            val f = files.getJSONObject(i)
            val name = f.getString("name")
            val size = f.getLong("size")
            val sha = f.optString("sha256", "")
            val part = File(dir, "$name.$version.part")
            val base = doneBefore
            download(BASE_URL + name, part, size) { got -> progress(base + got, total, false) }
            if (part.length() != size) {
                part.delete()
                throw IOException(Lang.text(context, R.string.err_size, name))
            }
            if (sha.isNotEmpty() && !sha.equals(sha256(part), ignoreCase = true)) {
                part.delete()
                throw IOException(Lang.text(context, R.string.err_checksum, name))
            }
            doneBefore += size

            val target = File(dir, localName(name, version))
            if (name.endsWith(".gz")) {
                progress(doneBefore, total, true)
                val tmp = File(dir, target.name + ".tmp")
                GZIPInputStream(FileInputStream(part), 1 shl 16).use { input ->
                    FileOutputStream(tmp).use { out -> input.copyTo(out, 1 shl 16) }
                }
                part.delete()
                if (!tmp.renameTo(target)) throw IOException(Lang.text(context, R.string.err_save, target.name))
            } else {
                target.delete()
                if (!part.renameTo(target)) throw IOException(Lang.text(context, R.string.err_save, target.name))
            }
        }

        val tmp = File(dir, "manifest.json.tmp")
        tmp.writeText(manifest.toString())
        manifestFile.delete()
        if (!tmp.renameTo(manifestFile)) throw IOException(Lang.text(context, R.string.err_save, "manifest.json"))
        cleanup(version)
    }

    /** Remove files left over from older versions and interrupted downloads of them. */
    private fun cleanup(keepVersion: String) {
        dir.listFiles()?.forEach { f ->
            if (f.name != "manifest.json" && !f.name.contains(keepVersion)) f.delete()
        }
    }

    private fun toInfo(m: JSONObject): Info {
        val version = m.getString("version")
        val b = m.getJSONArray("bbox")
        val c = m.getJSONArray("center")
        val names = HashSet<String>()
        val files = m.getJSONArray("files")
        for (i in 0 until files.length()) names.add(files.getJSONObject(i).getString("name"))
        fun optional(remote: String): File? =
            if (names.contains(remote)) File(dir, localName(remote, version)).takeIf { it.length() > 0 } else null
        return Info(
            version,
            File(dir, localName("calgary.pmtiles", version)),
            File(dir, localName("search.db.gz", version)),
            doubleArrayOf(b.getDouble(0), b.getDouble(1), b.getDouble(2), b.getDouble(3)),
            doubleArrayOf(c.getDouble(0), c.getDouble(1)),
            optional("routing.tar.gz"),
            optional("valhalla.json"),
        )
    }

    private fun localName(remote: String, version: String): String {
        val n = remote.removeSuffix(".gz")
        val dot = n.lastIndexOf('.')
        return n.substring(0, dot) + "-" + version + n.substring(dot)
    }

    private fun open(url: String, from: Long): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 40_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "PointB/" + BuildConfig.VERSION_NAME)
        c.setRequestProperty("Accept-Encoding", "identity")
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        return c
    }

    /** Download with resume: an existing partial file is continued with an HTTP Range request. */
    private fun download(url: String, part: File, size: Long, onBytes: (Long) -> Unit) {
        var attempt = 0
        while (true) {
            var have = if (part.exists()) part.length() else 0L
            if (have > size) {
                part.delete()
                have = 0
            }
            if (have == size) {
                onBytes(have)
                return
            }
            val c = open(url, have)
            try {
                val code = c.responseCode
                val append = code == 206 && have > 0
                if (code != 200 && code != 206) throw IOException("HTTP $code")
                var got = if (append) have else 0L
                c.inputStream.use { input ->
                    FileOutputStream(part, append).use { out ->
                        val buf = ByteArray(1 shl 16)
                        var last = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            got += n
                            val now = System.currentTimeMillis()
                            if (now - last > 150) {
                                last = now
                                onBytes(got)
                            }
                        }
                    }
                }
                onBytes(got)
                if (got >= size) return
                throw IOException(Lang.text(context, R.string.err_connection))
            } catch (e: IOException) {
                attempt++
                if (attempt >= 4) throw e
                Thread.sleep(1500L * attempt)
            } finally {
                c.disconnect()
            }
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { input ->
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
        const val BASE_URL = "https://github.com/Moon-proxy/point-b/releases/download/data/"
    }
}
