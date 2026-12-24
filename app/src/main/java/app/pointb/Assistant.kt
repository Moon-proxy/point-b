package app.pointb

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * The voice of the app: speaks through the phone's own speech engine (no network needed when
 * the voice is installed) and plays two short signals of its own, one before a camera
 * warning and one for speeding.
 */
class Assistant(context: Context, private val settings: Settings) : TextToSpeech.OnInitListener {

    /** A voice the user can choose. [gender]: 'f', 'm' or '?' when the engine does not tell. */
    class Option(val name: String, val gender: Char, val number: Int)

    private val app = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ready = false
    private var failed = false
    private var waiting: String? = null
    private var onReady: (() -> Unit)? = null

    /** The offline neural voice; it speaks instead of the phone's engine once its model is downloaded. */
    var neural: NeuralVoice? = null

    /** The recorded voice (Russian and Ukrainian warnings put together from pieces); it comes with the app. */
    val phrases: PhraseVoice? by lazy {
        try {
            PhraseVoice(app)
        } catch (e: Exception) {
            Log.w(TAG, "recorded voice: $e")
            null
        }
    }

    /** When the signal that is playing now ends: speech waits for it. */
    @Volatile private var signalEnds = 0L

    /** The recorded voices that can be chosen in the language spoken now (none for English). */
    fun recordedKinds(): List<String> = phrases?.kinds(lang) ?: emptyList()

    /**
     * The recorded voice that speaks now, "" when none does: the one chosen for this language,
     * or the first one recorded in it when the choice was never made here.
     */
    val recorded: String
        get() {
            val kinds = recordedKinds()
            if (kinds.isEmpty()) return ""
            val want = settings.phraseVoice(lang)
            return if (want.isEmpty() || want in kinds) want else kinds[0]
        }

    /** The last phrase handed to the speech engine (also when the phone has no voice to say it). */
    var lastSaid = ""
        private set

    fun start(whenReady: (() -> Unit)? = null) {
        if (ready) {
            whenReady?.invoke()
            return
        }
        onReady = whenReady
        if (tts != null) return
        try {
            tts = TextToSpeech(app, this)
        } catch (e: Exception) {
            failed = true
            Log.w(TAG, "speech engine: $e")
        }
    }

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        failed = !ready
        Log.i(TAG, "speech engine " + (if (ready) "ready" else "is not available") + ", " + (tts?.defaultEngine ?: "-"))
        if (!ready) return
        try {
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
        } catch (e: Exception) {
        }
        applyVoice()
        waiting?.let { speak(it) }
        waiting = null
        onReady?.invoke()
        onReady = null
    }

    /** "ru", "en" or "uk". */
    val lang: String get() = settings.language

    val locale: Locale get() = Lang.locale(lang)

    val isRussian: Boolean get() = lang == "ru"

    /** A camera warning as it sounds on the road: for trying a voice out. */
    fun sample(): String = when (lang) {
        "en" -> "Speed camera, limit sixty, in four hundred metres, it photographs from behind."
        "uk" -> "Камера контролю швидкості, обмеження шістдесят, через чотириста метрів, знімає ззаду."
        else -> "Камера на шестьдесят, четыреста метров, направлена в спину."
    }

    /** False when the phone has no voice for the chosen language. */
    var languageAvailable = true
        private set

    /** Applies the chosen language and voice. */
    fun applyVoice() {
        val t = tts ?: return
        if (!ready) return
        try {
            val result = t.setLanguage(locale)
            languageAvailable = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            val want = settings.voiceName
            if (want.isNotEmpty()) {
                val v = usable(t).firstOrNull { it.name == want }
                if (v != null) t.voice = v
            }
            Log.i(TAG, "voice: " + locale + " " + (t.voice?.name ?: "-") + (if (languageAvailable) "" else " (no voice for this language)"))
        } catch (e: Exception) {
            Log.w(TAG, "voice: $e")
        }
    }

    private fun usable(t: TextToSpeech): List<Voice> {
        val all: Set<Voice> = try {
            t.voices ?: emptySet()
        } catch (e: Exception) {
            emptySet()
        }
        val lang = locale.language
        return all.filter { v ->
            v.locale.language == lang && !v.isNetworkConnectionRequired &&
                !(v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) ?: false)
        }.sortedWith(compareBy<Voice>({ if ((it.locale.country ?: "") == locale.country) 0 else 1 }, { it.name }))
    }

    /** The voices of the chosen language, women first, numbered within each kind. */
    fun voices(): List<Option> {
        val t = tts ?: return emptyList()
        if (!ready) return emptyList()
        val counts = HashMap<Char, Int>()
        val out = ArrayList<Option>()
        for (v in usable(t).take(24)) {
            val g = genderOf(v.name)
            val n = (counts[g] ?: 0) + 1
            counts[g] = n
            out.add(Option(v.name, g, n))
        }
        return out.sortedBy { if (it.gender == 'f') 0 else if (it.gender == 'm') 1 else 2 }
    }

    /** [force]: speak even when the voice is switched off (the "try it" button). */
    fun say(text: String, force: Boolean = false) {
        lastSaid = text
        Log.i(TAG, "say: $text")
        if (!settings.voiceOn && !force) return
        val kind = recorded
        if (kind.isNotEmpty()) {
            val wait = (signalEnds - SystemClock.uptimeMillis() + 60).coerceAtLeast(0)
            if (phrases!!.speak(lang, kind, text, wait) { engineSay(text) }) return
        }
        engineSay(text)
    }

    /** The neural voice when it is on the phone, otherwise the phone's own speech engine. */
    private fun engineSay(text: String) {
        val nv = neural
        if (nv != null && nv.ready) {
            nv.speak(text, lang, settings.neuralVoice) { system(text) }
            return
        }
        system(text)
    }

    /** Phrases that will be needed soon are synthesised ahead (the neural voice takes a moment). */
    fun prepare(texts: List<String>) {
        val nv = neural ?: return
        // what the recorded voice will say needs no synthesis
        val kind = recorded
        val left = if (kind.isNotEmpty()) texts.filter { phrases?.cover(lang, kind, it) == null } else texts
        if (settings.voiceOn && nv.ready && left.isNotEmpty()) nv.prepare(left, lang, settings.neuralVoice)
    }

    /** The phone's own speech engine. */
    private fun system(text: String) {
        if (!ready) {
            if (!failed) {
                waiting = text
                start()
            }
            return
        }
        speak(text)
    }

    private fun speak(text: String) {
        try {
            val params = Bundle()
            params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            tts?.speak(text, TextToSpeech.QUEUE_ADD, params, "pointb-" + System.nanoTime())
        } catch (e: Exception) {
            Log.w(TAG, "speak: $e")
        }
    }

    /** Two soft notes: a camera is ahead. */
    fun chime() = play(doubleArrayOf(880.0, 0.13, 0.0, 0.04, 660.0, 0.2), 0.55)

    /** Three sharp beeps: faster than the limit allows. */
    fun alarm() = play(doubleArrayOf(1900.0, 0.09, 0.0, 0.06, 1900.0, 0.09, 0.0, 0.06, 1900.0, 0.16), 0.8)

    /** [notes]: pairs of frequency in Hz (0 = silence) and length in seconds. */
    private fun play(notes: DoubleArray, volume: Double) {
        Log.i(TAG, if (volume > 0.7) "signal: speeding" else "signal: camera")
        var seconds = 0.0
        for (i in notes.indices step 2) seconds += notes[i + 1]
        signalEnds = SystemClock.uptimeMillis() + (seconds * 1000).toLong()
        Thread {
            try {
                val rate = 22050
                var total = 0
                for (i in notes.indices step 2) total += (notes[i + 1] * rate).toInt()
                val pcm = ShortArray(total)
                var at = 0
                for (i in notes.indices step 2) {
                    val n = (notes[i + 1] * rate).toInt()
                    val f = notes[i]
                    for (j in 0 until n) {
                        // a short fade at both ends of a note keeps it from clicking
                        val edge = min(1.0, min(j, n - j) / (rate * 0.008))
                        pcm[at++] = if (f <= 0.0) 0.toShort() else (sin(2.0 * PI * f * j / rate) * edge * volume * 32000).toInt().toShort()
                    }
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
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
                Thread.sleep(total * 1000L / rate + 150)
                track.release()
            } catch (e: Exception) {
                Log.w(TAG, "signal: $e")
            }
        }.start()
    }

    fun shutdown() {
        try {
            tts?.shutdown()
        } catch (e: Exception) {
        }
        tts = null
        ready = false
    }

    companion object {
        private const val TAG = "PointB"

        // Android does not say whether a voice is a woman's or a man's. These are the codes of
        // the voices of Google's speech engine, the one most phones have.
        private val FEMALE = setOf("ruc", "rue", "dfc", "sfg", "iob", "iog", "tpc", "tpf", "gba", "gbc", "gbg", "fis", "aua", "auc")
        private val MALE = setOf("rud", "ruf", "iol", "iom", "tpd", "gbb", "gbd", "rjs", "aub", "aud")

        fun genderOf(name: String): Char {
            val n = name.lowercase(Locale.ROOT)
            if (n.contains("female")) return 'f'
            if (n.contains("male")) return 'm'
            val code = n.substringAfter("-x-", "").substringBefore("-").substringBefore("#")
            return when {
                code in FEMALE -> 'f'
                code in MALE -> 'm'
                else -> '?'
            }
        }
    }
}
