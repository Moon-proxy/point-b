package app.pointb

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import org.json.JSONObject
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The recorded voice: the warnings about cameras and speed are put together from pieces
 * recorded in advance (assets/phrases for Russian, assets/phrases-uk for Ukrainian, made by
 * tools/make_phrases.py). The stress of every word
 * was set by hand, so it is always right. A phrase that some piece is missing for is left to
 * the speech engine.
 */
class PhraseVoice(context: Context) {

    class Clip(val text: String, val file: String)

    private class Pack(val dir: String, val clips: List<Clip>, val commaMs: Int, val stopMs: Int)

    private val assets = context.assets
    private val packs = HashMap<String, Pack>()
    private val sounds = HashMap<String, ShortArray>()
    private var rate = 48000
    private val worker = Executors.newSingleThreadExecutor()

    private val byLang = HashMap<String, List<String>>()

    init {
        // one folder of packs per language; a language without a folder has no recorded voice
        for ((lang, root) in ROOTS) {
            val dirs = try {
                assets.list(root)?.sorted() ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
            val found = ArrayList<String>()
            for (kind in dirs) {
                try {
                    val o = JSONObject(assets.open("$root/$kind/index.json").bufferedReader().use { it.readText() })
                    val a = o.getJSONArray("clips")
                    val clips = ArrayList<Clip>(a.length())
                    for (i in 0 until a.length()) clips.add(Clip(a.getJSONObject(i).getString("t"), a.getJSONObject(i).getString("f")))
                    // the longest pieces first: a phrase is then covered with as few joins as possible
                    clips.sortByDescending { it.text.length }
                    packs["$lang/$kind"] = Pack("$root/$kind", clips, o.optInt("pause_comma_ms", 150), o.optInt("pause_stop_ms", 350))
                    found.add(kind)
                } catch (e: Exception) {
                    Log.i(TAG, "recorded voice $lang $kind: none ($e)")
                }
            }
            byLang[lang] = found
        }
        Log.i(TAG, "recorded voices: " + ROOTS.filter { !byLang[it.first].isNullOrEmpty() }.joinToString("; ") { (lang, _) ->
            (if (lang == "ru") "" else "$lang ") + byLang[lang]!!.joinToString(" ") { it + ":" + packs["$lang/$it"]!!.clips.size }
        })
    }

    /** The recorded voices of a language: "f1", "f2" (women's), "m1", "m2" (men's). */
    fun kinds(lang: String): List<String> = byLang[lang] ?: emptyList()

    fun has(lang: String, kind: String): Boolean = packs.containsKey("$lang/$kind")

    /** The pieces that say [text] one after another, or null when some part of it is not recorded. */
    fun cover(lang: String, kind: String, text: String): List<Clip>? {
        val pack = packs["$lang/$kind"] ?: return null
        val s = text.trim().replace(WHITESPACE, " ")
        val dead = HashSet<Int>()
        fun from(i: Int): List<Clip>? {
            if (i == s.length) return emptyList()
            if (i in dead) return null
            for (c in pack.clips) {
                if (!s.regionMatches(i, c.text, 0, c.text.length)) continue
                val end = i + c.text.length
                if (end != s.length && s[end] != ' ') continue
                val rest = from(if (end == s.length) end else end + 1) ?: continue
                return listOf(c) + rest
            }
            dead.add(i)
            return null
        }
        return from(0)
    }

    /** Says [text] after [delayMs], when every part of it is recorded; false when it is not. */
    fun speak(lang: String, kind: String, text: String, delayMs: Long, fallback: () -> Unit): Boolean {
        val pack = packs["$lang/$kind"] ?: return false
        val parts = cover(lang, kind, text) ?: return false
        worker.execute {
            val started = System.currentTimeMillis()
            val pcm = join(pack, parts)
            if (pcm == null) {
                fallback()
                return@execute
            }
            val wait = delayMs - (System.currentTimeMillis() - started)
            if (wait > 0) Thread.sleep(wait)
            Log.i(TAG, String.format(Locale.ROOT, "recorded voice: %d pieces, %.1f s: %s",
                parts.size, pcm.size / rate.toFloat(), text))
            play(pcm)
        }
        return true
    }

    private fun join(pack: Pack, parts: List<Clip>): ShortArray? {
        val pieces = ArrayList<ShortArray>()
        var total = 0
        for ((i, c) in parts.withIndex()) {
            val s = sound(pack, c) ?: return null
            pieces.add(s)
            total += s.size
            if (i < parts.size - 1) {
                val gap = ShortArray(rate * (if (c.text.endsWith(",")) pack.commaMs else pack.stopMs) / 1000)
                pieces.add(gap)
                total += gap.size
            }
        }
        val out = ShortArray(total)
        var at = 0
        for (p in pieces) {
            System.arraycopy(p, 0, out, at, p.size)
            at += p.size
        }
        return out
    }

    private fun sound(pack: Pack, c: Clip): ShortArray? {
        val key = pack.dir + "/" + c.file
        sounds[key]?.let { return it }
        val pcm = try {
            decode(assets.open(key).use { it.readBytes() })
        } catch (e: Exception) {
            Log.w(TAG, "recorded voice: $key: $e")
            null
        } ?: return null
        if (sounds.size > 400) sounds.clear()
        sounds[key] = pcm
        return pcm
    }

    /** Opus in Ogg to 16-bit samples, with the phone's own decoder. */
    private fun decode(bytes: ByteArray): ShortArray? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(object : MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position >= bytes.size) return -1
                    val n = minOf(size.toLong(), bytes.size - position).toInt()
                    System.arraycopy(bytes, position.toInt(), buffer, offset, n)
                    return n
                }

                override fun getSize(): Long = bytes.size.toLong()
                override fun close() {}
            })
            if (ex.trackCount < 1) return null
            ex.selectTrack(0)
            val format = ex.getTrackFormat(0)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val dec = MediaCodec.createDecoderByType(mime)
            codec = dec
            dec.configure(format, null, null, 0)
            dec.start()
            val info = MediaCodec.BufferInfo()
            val out = java.io.ByteArrayOutputStream(bytes.size * 12)
            var inputDone = false
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var outRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var idle = 0
            while (idle < 200) {
                if (!inputDone) {
                    val i = dec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val buf = dec.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = dec.dequeueOutputBuffer(info, 5_000)
                when {
                    o >= 0 -> {
                        idle = 0
                        val buf = dec.getOutputBuffer(o)!!
                        if (info.size > 0) {
                            val chunk = ByteArray(info.size)
                            buf.position(info.offset)
                            buf.get(chunk)
                            out.write(chunk)
                        }
                        dec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = dec.outputFormat
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        outRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    else -> idle++
                }
            }
            val raw = out.toByteArray()
            val all = ShortArray(raw.size / 2)
            java.nio.ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(all)
            rate = outRate
            if (channels <= 1) return all
            // the pieces are mono; keep the first channel should a decoder give more
            return ShortArray(all.size / channels) { all[it * channels] }
        } finally {
            try {
                codec?.stop()
            } catch (e: Exception) {
            }
            codec?.release()
            ex.release()
        }
    }

    private fun play(pcm: ShortArray) {
        try {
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
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep(pcm.size * 1000L / rate + 200)
            track.release()
        } catch (e: Exception) {
            Log.w(TAG, "recorded voice: playback failed: $e")
        }
    }

    companion object {
        private const val TAG = "PointB"
        private val WHITESPACE = Regex("\\s+")

        /** Where the packs of each language lie in the assets. */
        private val ROOTS = listOf("ru" to "phrases", "uk" to "phrases-uk")
    }
}
