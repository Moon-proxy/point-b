package app.pointb

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Runs data pack installs one at a time for the whole process.
 *
 * The install must not belong to an Activity instance: Android recreates the activity
 * on configuration changes, and two instances downloading into the same files at once
 * corrupt each other's work. Activities only attach a listener to follow progress.
 */
object PackInstaller {

    interface Listener {
        fun onProgress(done: Long, total: Long, unpacking: Boolean)

        /** [error] is null on success. */
        fun onFinished(error: String?)
    }

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Everything below is touched on the main thread only.
    var running = false
        private set
    private var listener: Listener? = null
    private var lastDone = 0L
    private var lastTotal = 0L
    private var lastUnpacking = false

    fun attach(l: Listener) {
        listener = l
        if (running && lastTotal > 0) l.onProgress(lastDone, lastTotal, lastUnpacking)
    }

    fun detach(l: Listener) {
        if (listener === l) listener = null
    }

    /** Start an install unless one is already running. [known] is an already fetched manifest. */
    fun start(context: Context, known: JSONObject?) {
        if (running) return
        running = true
        lastTotal = 0L
        val app = context.applicationContext
        exec.execute {
            var error: String? = null
            try {
                val pack = DataPack(app)
                val manifest = known ?: pack.remoteManifest()
                val current = pack.installed()
                if (current == null || current.version != manifest.getString("version")) {
                    var lastUi = 0L
                    pack.install(manifest) { done, total, unpacking ->
                        val now = SystemClock.uptimeMillis()
                        if (unpacking || now - lastUi > 200) {
                            lastUi = now
                            main.post {
                                lastDone = done
                                lastTotal = total
                                lastUnpacking = unpacking
                                listener?.onProgress(done, total, unpacking)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("PointB", "install failed", e)
                error = e.message ?: e.javaClass.simpleName
            }
            main.post {
                running = false
                listener?.onFinished(error)
            }
        }
    }
}
