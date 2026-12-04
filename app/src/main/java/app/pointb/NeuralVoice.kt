package app.pointb

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Speech from the offline neural model. A phrase is synthesised once and kept, so the next
 * time it sounds at once; phrases that are known to be needed soon can be prepared ahead.
 */
class NeuralVoice(context: Context, val pack: VoicePack) {
    private val cache = File(context.cacheDir, "voice").apply { mkdirs() }
    private val worker = Executors.newSingleThreadExecutor()
    private val urgent = AtomicInteger()
    private var engine: OfflineTts? = null
    @Volatile private var broken = false

    /** True when the model is on the phone and the engine has not failed. */
    val ready: Boolean get() = !broken && pack.installed()

    private fun engine(): OfflineTts? {
        engine?.let { return it }
        if (broken) return null
        return try {
            val d = pack.dir.absolutePath
            val started = System.currentTimeMillis()
            val made = OfflineTts(
                config = OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        supertonic = OfflineTtsSupertonicModelConfig(
                            durationPredictor = "$d/duration_predictor.int8.onnx",
                            textEncoder = "$d/text_encoder.int8.onnx",
                            vectorEstimator = "$d/vector_estimator.int8.onnx",
                            vocoder = "$d/vocoder.int8.onnx",
                            ttsJson = "$d/tts.json",
                            unicodeIndexer = "$d/unicode_indexer.bin",
                            voiceStyle = "$d/voice.bin",
                        ),
                        numThreads = THREADS,
                    ),
                ),
            )
            Log.i(TAG, "neural voice: engine loaded in " + (System.currentTimeMillis() - started) + " ms, " +
                made.numSpeakers() + " voices, " + made.sampleRate() + " Hz")
            engine = made
            made
        } catch (e: Throwable) {
            broken = true
            Log.w(TAG, "neural voice: engine failed: $e")
            null
        }
    }

    private fun key(text: String, lang: String, voice: Int): File {
        val md = MessageDigest.getInstance("SHA-1").digest("$lang|$voice|$STEPS|$text".toByteArray())
        return File(cache, md.joinToString("") { "%02x".format(it) } + ".pcm")
    }

    /** 16-bit sound of a phrase: from the store, or synthesised now. The first four bytes are the rate. */
    private fun sound(text: String, lang: String, voice: Int): ByteArray? {
        val f = key(text, lang, voice)
        if (f.length() > 8) return f.readBytes()
        val tts = engine() ?: return null
        return try {
            val started = System.currentTimeMillis()
            val audio = tts.generateWithConfig(
                text,
                GenerationConfig(sid = voice.coerceIn(0, 9), speed = 1.05f, numSteps = STEPS, extra = mapOf("lang" to lang)),
            )
            val samples = audio.samples
            if (samples.isEmpty()) return null
            val buf = ByteBuffer.allocate(4 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(audio.sampleRate)
            for (s in samples) buf.putShort((s.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
            val bytes = buf.array()
            f.writeBytes(bytes)
            Log.i(TAG, String.format(java.util.Locale.ROOT, "neural voice: %.1f s of speech in %d ms",
                samples.size / audio.sampleRate.toFloat(), System.currentTimeMillis() - started))
            bytes
        } catch (e: Throwable) {
            Log.w(TAG, "neural voice: synthesis failed: $e")
            null
        }
    }

    /** Says a phrase; [fallback] runs when this voice cannot. */
    fun speak(text: String, lang: String, voice: Int, fallback: () -> Unit) {
        urgent.incrementAndGet()
        worker.execute {
            try {
                val bytes = sound(text, lang, voice)
                if (bytes == null) fallback() else play(bytes)
            } finally {
                urgent.decrementAndGet()
            }
        }
    }

    /** Synthesises phrases that will be needed soon, unless something has to be said right now. */
    fun prepare(texts: List<String>, lang: String, voice: Int) {
        for (t in texts) {
            worker.execute {
                if (urgent.get() == 0 && key(t, lang, voice).length() <= 8) sound(t, lang, voice)
            }
        }
    }

    private fun play(bytes: ByteArray) {
        try {
            val rate = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val size = bytes.size - 4
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(size)
                .build()
            track.write(bytes, 4, size)
            track.play()
            Thread.sleep(size * 500L / rate + 200)
            track.release()
        } catch (e: Exception) {
            Log.w(TAG, "neural voice: playback failed: $e")
        }
    }

    fun release() {
        worker.execute {
            try {
                engine?.release()
            } catch (e: Throwable) {
            }
            engine = null
        }
    }

    companion object {
        private const val TAG = "PointB"
        private const val STEPS = 6
        private val THREADS = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    }
}
