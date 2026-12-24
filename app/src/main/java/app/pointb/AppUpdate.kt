package app.pointb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Updates of the app itself: the newest release on GitHub is found, its APK downloaded, checked
 * (the same app, signed with the same key) and handed to Android's installer. Android asks the
 * user to confirm the installation; settings and favourites stay.
 */
class AppUpdate(private val context: Context) {

    class Release(val version: String, val url: String, val size: Long, val notes: String)

    /** The newest release when it is newer than [current], otherwise null. Blocks. */
    fun newer(current: String): Release? {
        val newest = try {
            described()
        } catch (e: Exception) {
            // a release from before that file existed, or the file could not be read: ask GitHub's API
            Log.i(TAG, "app update: no description of the newest release ($e), asking the API")
            listed()
        }
        return newest?.takeIf { compare(it.version, current) > 0 }
    }

    private fun get(address: String, accept: String?): String {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        c.instanceFollowRedirects = true
        if (accept != null) c.setRequestProperty("Accept", accept)
        c.setRequestProperty("User-Agent", "PointB/" + BuildConfig.VERSION_NAME)
        try {
            if (c.responseCode != 200) throw IOException("GitHub answered " + c.responseCode)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /**
     * The newest release as its own small file says: every release carries update.json with its
     * version, the name and size of the APK and what is new. Reading it is an ordinary download,
     * so it does not run into the limits of GitHub's API.
     */
    private fun described(): Release? {
        val o = JSONObject(get(LATEST + "update.json", null))
        val version = o.getString("version")
        if (!TAG_RE.matches("v$version")) throw IOException("an odd version: $version")
        val apk = o.getString("apk")
        if (!APK_RE.matches(apk)) throw IOException("an odd file name: $apk")
        return Release(version, DOWNLOAD + "v$version/$apk", o.optLong("size"), o.optString("notes").trim())
    }

    /** The newest release with an APK among those GitHub's API lists. */
    private fun listed(): Release? {
        val text = get(RELEASES, "application/vnd.github+json")
        var best: Release? = null
        val all = JSONArray(text)
        for (i in 0 until all.length()) {
            val r = all.getJSONObject(i)
            if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue
            val tag = r.optString("tag_name")
            if (!TAG_RE.matches(tag)) continue
            val version = tag.removePrefix("v")
            val assets = r.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                if (!a.optString("name").endsWith(".apk")) continue
                if (best == null || compare(version, best.version) > 0) {
                    best = Release(version, a.getString("browser_download_url"), a.optLong("size"), r.optString("body").trim())
                }
            }
        }
        return best
    }

    /** The APK of [r] in the app's cache, downloaded or continued where it stopped. Blocks. */
    fun download(r: Release, onBytes: (Long) -> Unit): File {
        val dir = File(context.cacheDir, "update")
        dir.mkdirs()
        // older downloads are of no use any more
        dir.listFiles()?.forEach { if (!it.name.startsWith("point-b-" + r.version)) it.delete() }
        val done = File(dir, "point-b-" + r.version + ".apk")
        if (done.exists() && (r.size <= 0 || done.length() == r.size)) {
            onBytes(done.length())
            return done
        }
        val part = File(dir, "point-b-" + r.version + ".part")
        var attempt = 0
        while (true) {
            val have = if (part.exists()) part.length() else 0L
            val c = URL(r.url).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000
            c.readTimeout = 40_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "PointB/" + BuildConfig.VERSION_NAME)
            c.setRequestProperty("Accept-Encoding", "identity")
            if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
            try {
                val code = c.responseCode
                if (code != 200 && code != 206) throw IOException("HTTP $code")
                val append = code == 206 && have > 0
                var got = if (append) have else 0L
                c.inputStream.use { input ->
                    FileOutputStream(part, append).use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            got += n
                            onBytes(got)
                        }
                    }
                }
                if (r.size > 0 && part.length() != r.size) throw IOException("got " + part.length() + " of " + r.size + " bytes")
                if (!part.renameTo(done)) throw IOException("cannot keep the download")
                return done
            } catch (e: IOException) {
                if (++attempt >= 4) throw e
                Log.i(TAG, "app update: download interrupted ($e), again")
                Thread.sleep(2000L * attempt)
            } finally {
                c.disconnect()
            }
        }
    }

    /** Null when [apk] is this app in version [version] signed like this one; otherwise why not. */
    @Suppress("DEPRECATION")
    fun verify(apk: File, version: String): String? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = pm.getPackageArchiveInfo(apk.path, flags) ?: return "the file is not an app"
        if (info.packageName != context.packageName) return "another app: " + info.packageName
        if (info.versionName != version) return "version " + info.versionName + " instead of " + version
        val theirs = signers(info)
        val mine = signers(pm.getPackageInfo(context.packageName, flags))
        // (Android's installer refuses another key too; this only says so before the download is offered)
        if (theirs.isEmpty()) Log.i(TAG, "app update: the file's key could not be read; the installer will check it")
        else if (theirs != mine) return "signed with another key"
        return null
    }

    @Suppress("DEPRECATION")
    private fun signers(p: android.content.pm.PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val s = p.signingInfo ?: return emptySet()
            if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory
        } else {
            p.signatures
        } ?: return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig -> md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    /** Whether Android lets this app install apps (the user allows it once in the settings). */
    fun allowed(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Hands [apk] to Android's installer; the answer comes to [Status]. */
    fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        if (Build.VERSION.SDK_INT >= 31) {
            // once this app is the one that installed itself, Android may update it without asking
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("point-b.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 1 shl 16) }
                session.fsync(out)
            }
            val intent = Intent(context, Status::class.java).setAction(ACTION_STATUS)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
        Log.i(TAG, "app update: handed to the installer (session $id)")
    }

    /** The installer's answers: ask the user to confirm, or say what went wrong. */
    class Status : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    Log.i(TAG, "app update: waiting for the user to confirm")
                    @Suppress("DEPRECATION")
                    val confirm = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else intent.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirm)
                    } catch (e: Exception) {
                        Log.w(TAG, "app update: cannot show the confirmation: $e")
                    }
                }
                PackageInstaller.STATUS_SUCCESS -> Log.i(TAG, "app update: installed")
                else -> {
                    Log.w(TAG, "app update: installer answered $status $message")
                    if (status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                        Toast.makeText(context, Lang.text(context, R.string.app_update_failed, message.ifEmpty { "$status" }), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "PointB"
        private const val RELEASES = "https://api.github.com/repos/Moon-proxy/point-b/releases?per_page=15"
        private const val LATEST = "https://github.com/Moon-proxy/point-b/releases/latest/download/"
        private const val DOWNLOAD = "https://github.com/Moon-proxy/point-b/releases/download/"
        private val APK_RE = Regex("^[A-Za-z0-9._-]+\\.apk$")
        const val ACTION_STATUS = "app.pointb.UPDATE_STATUS"
        private val TAG_RE = Regex("^v\\d+\\.\\d+\\.\\d+$")

        /** Compares versions like 0.1.44 part by part. */
        fun compare(a: String, b: String): Int {
            val x = a.split('.').map { it.toIntOrNull() ?: 0 }
            val y = b.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
                if (d != 0) return d
            }
            return 0
        }
    }
}
