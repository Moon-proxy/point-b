package app.pointb

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.text.format.DateFormat
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.button.MaterialButton
import java.util.Locale

/** The "Settings" window: the theme of the map and the voice assistant. Every change applies at once. */
class SettingsDialog(
    private val host: Context,
    private val settings: Settings,
    private val assistant: Assistant,
    private val onTheme: () -> Unit,
    private val onAbout: () -> Unit,
    private val voiceHost: VoiceHost,
    /** The groups of places that can be drawn on the map: id and name. */
    private val groups: List<Pair<String, String>>,
    private val onLayers: () -> Unit,
) {
    /** The offline voice model: whether it is on the phone, and how to get it. */
    interface VoiceHost {
        val neuralReady: Boolean

        /** [progress] gets megabytes done and in all; [done] gets null or the reason of a failure. */
        fun downloadVoice(progress: (Int, Int) -> Unit, done: (String?) -> Unit)
    }

    private lateinit var downloadRow: TextView
    private var downloading = false

    private val ctx = ContextThemeWrapper(host, if (Palette.dark) R.style.Theme_PointB_Dark else R.style.Theme_PointB)
    private val density = host.resources.displayMetrics.density
    private lateinit var voiceSpinner: Spinner
    private lateinit var voiceHint: TextView
    private var voiceNames: List<String> = emptyList()

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()

    fun show() {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22), dp(8), dp(22), dp(8))

        // ---- theme
        box.addView(header(R.string.settings_theme))
        val themes = listOf("light" to R.string.theme_light, "dark" to R.string.theme_dark, "time" to R.string.theme_time, "sensor" to R.string.theme_sensor)
        val group = RadioGroup(ctx)
        val range = TextView(ctx)
        range.setPadding(dp(32), dp(4), 0, dp(10))
        range.textSize = 15f
        range.setTextColor(Palette.accent)
        for ((i, t) in themes.withIndex()) {
            val b = RadioButton(ctx)
            b.id = 100 + i
            b.setText(t.second)
            b.textSize = 16f
            group.addView(b)
            if (settings.theme == t.first) group.check(b.id)
        }
        if (group.checkedRadioButtonId == View.NO_ID) group.check(100)
        box.addView(group)
        box.addView(range)
        fun showRange() {
            range.visibility = if (settings.theme == "time") View.VISIBLE else View.GONE
            range.text = host.getString(R.string.theme_time_range, clock(settings.darkFrom), clock(settings.darkTo))
        }
        showRange()
        group.setOnCheckedChangeListener { _, id ->
            val chosen = themes[(id - 100).coerceIn(0, themes.size - 1)].first
            if (chosen == "sensor") {
                val sm = host.getSystemService(Context.SENSOR_SERVICE) as SensorManager
                if (sm.getDefaultSensor(Sensor.TYPE_LIGHT) == null) {
                    Toast.makeText(host, R.string.theme_no_sensor, Toast.LENGTH_LONG).show()
                }
            }
            settings.theme = chosen
            showRange()
            onTheme()
        }
        range.setOnClickListener {
            pickTime(settings.darkFrom) { from ->
                settings.darkFrom = from
                pickTime(settings.darkTo) { to ->
                    settings.darkTo = to
                    showRange()
                    onTheme()
                }
            }
        }

        // ---- assistant
        box.addView(header(R.string.settings_assistant))
        box.addView(switch(R.string.assistant_on, settings.voiceOn) { settings.voiceOn = it })
        val langs = listOf("ru" to "Русский", "en" to "English")
        box.addView(row(R.string.assistant_language, spinner(langs.map { it.second }, langs.indexOfFirst { it.first == settings.language }) { i ->
            if (settings.language != langs[i].first) {
                settings.language = langs[i].first
                settings.voiceName = ""
                assistant.applyVoice()
                fillVoices()
            }
        }))
        voiceSpinner = Spinner(ctx)
        box.addView(row(R.string.assistant_voice, voiceSpinner))
        downloadRow = TextView(ctx)
        downloadRow.textSize = 15f
        downloadRow.setTextColor(Palette.accent)
        downloadRow.setPadding(0, dp(8), 0, dp(8))
        downloadRow.setOnClickListener {
            if (downloading || voiceHost.neuralReady) return@setOnClickListener
            downloading = true
            downloadRow.text = host.getString(R.string.voice_downloading, 0, VoicePack.SIZE_MB)
            voiceHost.downloadVoice(
                { done, total -> downloadRow.text = host.getString(R.string.voice_downloading, done, total) },
                { error ->
                    downloading = false
                    if (error != null) Toast.makeText(host, host.getString(R.string.voice_failed, error), Toast.LENGTH_LONG).show()
                    fillVoices()
                },
            )
        }
        box.addView(downloadRow)
        voiceHint = TextView(ctx)
        voiceHint.textSize = 14f
        voiceHint.setText(R.string.assistant_no_voice)
        voiceHint.setTextColor(0xFFE8590C.toInt())
        voiceHint.visibility = View.GONE
        box.addView(voiceHint)
        val buttons = LinearLayout(ctx)
        buttons.orientation = LinearLayout.HORIZONTAL
        val test = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        test.setText(R.string.assistant_test)
        test.setOnClickListener {
            assistant.applyVoice()
            assistant.chime()
            assistant.say(
                if (assistant.isRussian) {
                    // a real warning: it shows how the chosen voice will sound on the road
                    "Камера на шестьдесят, четыреста метров, направлена в спину."
                } else {
                    "Camera in four hundred metres, facing your direction. It enforces speed."
                },
                force = true,
            )
            showVoiceHint()
        }
        buttons.addView(test)
        val install = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        install.setText(R.string.assistant_install)
        install.setOnClickListener {
            try {
                host.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                Toast.makeText(host, R.string.assistant_no_voice, Toast.LENGTH_LONG).show()
            }
        }
        val gap = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        gap.marginStart = dp(10)
        buttons.addView(install, gap)
        box.addView(buttons)

        // ---- cameras and speed
        box.addView(switch(R.string.settings_cameras, settings.cameraWarn) { settings.cameraWarn = it })
        box.addView(slider(R.string.camera_distance, 100, 1000, 50, settings.cameraDistance,
            { host.getString(R.string.meters_value, it) }) { settings.cameraDistance = it })
        box.addView(switch(R.string.settings_speed, settings.speedAlert) { settings.speedAlert = it })
        box.addView(switch(R.string.speed_only_cameras, settings.speedOnlyNearCameras) { settings.speedOnlyNearCameras = it })
        box.addView(slider(R.string.speed_tolerance, 0, 30, 1, settings.speedTolerance,
            { host.getString(R.string.kmh_over, it) }) { settings.speedTolerance = it })

        // ---- what the map shows
        box.addView(header(R.string.settings_map))
        val layers = TextView(ctx)
        layers.textSize = 16f
        layers.setTextColor(Palette.accent)
        layers.setPadding(0, dp(8), 0, dp(8))
        fun showLayers() {
            val n = settings.poiGroups.size
            layers.text = if (n == 0) host.getString(R.string.map_places_none) else host.getString(R.string.map_places_some, n)
        }
        showLayers()
        layers.setOnClickListener {
            val chosen = HashSet(settings.poiGroups)
            val checked = BooleanArray(groups.size) { groups[it].first in chosen }
            AlertDialog.Builder(ctx)
                .setTitle(R.string.map_places_title)
                .setMultiChoiceItems(groups.map { it.second }.toTypedArray(), checked) { _, which, on ->
                    if (on) chosen.add(groups[which].first) else chosen.remove(groups[which].first)
                }
                .setPositiveButton(R.string.done) { _, _ ->
                    settings.poiGroups = chosen
                    showLayers()
                    onLayers()
                }
                .setNeutralButton(R.string.map_places_clear) { _, _ ->
                    settings.poiGroups = emptySet()
                    showLayers()
                    onLayers()
                }
                .show()
        }
        box.addView(layers)
        box.addView(switch(R.string.map_traffic_cams, settings.trafficCams) {
            settings.trafficCams = it
            onLayers()
        })

        val scroll = ScrollView(ctx)
        scroll.addView(box)
        AlertDialog.Builder(ctx)
            .setTitle(R.string.settings_title)
            .setView(scroll)
            .setPositiveButton(R.string.done, null)
            .setNeutralButton(R.string.about_title) { _, _ -> onAbout() }
            .show()
        assistant.start { fillVoices() }
    }

    private fun fillVoices() {
        val neural = voiceHost.neuralReady
        downloadRow.visibility = if (neural) View.GONE else View.VISIBLE
        if (!downloading) downloadRow.text = host.getString(R.string.voice_download, VoicePack.SIZE_MB)
        val labels = ArrayList<String>()
        val names = ArrayList<String>()
        // the recorded voices come first: the warnings sound best in them
        for (kind in assistant.recordedKinds()) {
            val n = kind.drop(1).toIntOrNull() ?: 1
            val label = host.getString(if (kind.startsWith("f")) R.string.voice_recorded_f else R.string.voice_recorded_m, n)
            labels.add(label)
            names.add("r$kind")
        }
        if (neural) {
            // the offline model: voices 0..4 are women, 5..9 men
            for (i in 0 until 10) {
                labels.add(host.getString(if (i < 5) R.string.voice_female else R.string.voice_male, i % 5 + 1))
                names.add("n$i")
            }
        } else {
            labels.add(host.getString(R.string.voice_default))
            names.add("")
            for (o in assistant.voices()) {
                labels.add(host.getString(when (o.gender) {
                    'f' -> R.string.voice_female
                    'm' -> R.string.voice_male
                    else -> R.string.voice_other
                }, o.number))
                names.add(o.name)
            }
        }
        voiceNames = names
        val adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, labels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        voiceSpinner.onItemSelectedListener = null
        voiceSpinner.adapter = adapter
        val recorded = names.indexOf("r" + settings.phraseVoice)
        val chosen = when {
            recorded >= 0 -> recorded
            neural -> names.indexOf("n" + settings.neuralVoice.coerceIn(0, 9)).coerceAtLeast(0)
            else -> names.indexOf(settings.voiceName).coerceAtLeast(0)
        }
        voiceSpinner.setSelection(chosen, false)
        voiceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val name = voiceNames.getOrNull(position) ?: return
                if (name.startsWith("r") && name.length == 3) {
                    settings.phraseVoice = name.substring(1)
                    showVoiceHint()
                    return
                }
                if (assistant.isRussian) settings.phraseVoice = ""
                if (name.startsWith("n") && name.length == 2) {
                    settings.neuralVoice = name.substring(1).toInt()
                    return
                }
                if (name == settings.voiceName) return
                settings.voiceName = name
                assistant.applyVoice()
            }
        }
        showVoiceHint()
    }

    private fun showVoiceHint() {
        voiceHint.visibility = if (assistant.languageAvailable || voiceHost.neuralReady ||
            assistant.hasRecorded(settings.phraseVoice)) View.GONE else View.VISIBLE
    }

    private fun header(text: Int): TextView {
        val v = TextView(ctx)
        v.setText(text)
        v.textSize = 14f
        v.setTypeface(v.typeface, android.graphics.Typeface.BOLD)
        v.setTextColor(Palette.accent)
        v.setPadding(0, dp(16), 0, dp(6))
        return v
    }

    private fun switch(text: Int, on: Boolean, changed: (Boolean) -> Unit): View {
        val v = SwitchCompat(ctx)
        v.setText(text)
        v.textSize = 16f
        v.isChecked = on
        v.setPadding(0, dp(8), 0, dp(8))
        v.setOnCheckedChangeListener { _, value -> changed(value) }
        return v
    }

    /** A slider with its value written above it. */
    private fun slider(label: Int, min: Int, max: Int, step: Int, value: Int, format: (Int) -> String, changed: (Int) -> Unit): View {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, dp(6), 0, dp(6))
        val title = TextView(ctx)
        title.textSize = 16f
        val start = value.coerceIn(min, max)
        title.text = host.getString(label) + " " + format(start)
        val bar = SeekBar(ctx)
        bar.max = (max - min) / step
        bar.progress = (start - min) / step
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = min + progress * step
                title.text = host.getString(label) + " " + format(v)
                if (fromUser) changed(v)
            }
        })
        box.addView(title)
        box.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return box
    }

    private fun row(label: Int, control: View): View {
        val line = LinearLayout(ctx)
        line.orientation = LinearLayout.HORIZONTAL
        line.gravity = android.view.Gravity.CENTER_VERTICAL
        line.setPadding(0, dp(4), 0, dp(4))
        val t = TextView(ctx)
        t.setText(label)
        t.textSize = 16f
        // the label keeps its width; a long choice is cut short instead of squeezing the label
        line.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        line.addView(View(ctx), LinearLayout.LayoutParams(dp(12), 1, 1f))
        line.addView(control, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return line
    }

    private fun spinner(labels: List<String>, selected: Int, changed: (Int) -> Unit): Spinner {
        val s = Spinner(ctx)
        val adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, labels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        s.adapter = adapter
        val start = selected.coerceAtLeast(0)
        s.setSelection(start, false)
        s.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            private var last = start
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position == last) return
                last = position
                changed(position)
            }
        }
        return s
    }

    private fun clock(minutes: Int): String = String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)

    private fun pickTime(minutes: Int, picked: (Int) -> Unit) {
        TimePickerDialog(ctx, { _, h, m -> picked(h * 60 + m) }, minutes / 60, minutes % 60, DateFormat.is24HourFormat(host)).show()
    }
}
