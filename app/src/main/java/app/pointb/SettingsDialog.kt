package app.pointb

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.TextViewCompat
import com.google.android.material.button.MaterialButton
import java.util.Locale

/** The "Settings" window: the language, the theme of the map, the voice assistant, what the map shows. Every change applies at once. */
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
    /** The language was changed (the window is already closed): the screen has to be made again. */
    private val onLanguage: () -> Unit,
    /** The area the map shows now: DataPack.CALGARY or DataPack.ALBERTA. */
    private val areaNow: String,
    /** The day the data on the phone was built, "" when not known. */
    private val dataDate: String,
    /** Megabytes the map of Alberta takes on the phone while the map shown is Calgary's; 0 when it is not there. */
    private val albertaKeptMb: Int,
    /** Another area was chosen (the window is already closed). */
    private val onArea: (String) -> Unit,
    private val onCheckData: () -> Unit,
    private val onDeleteAlberta: () -> Unit,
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

    private var dialog: AlertDialog? = null

    fun show() {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22), dp(4), dp(22), dp(4))

        // ---- the language of the texts and of the voice; the screen is made again in the new one
        box.addView(row(R.string.assistant_language, spinner(Lang.ALL.map { it.second }, Lang.ALL.indexOfFirst { it.first == settings.language }) { i ->
            val code = Lang.ALL[i].first
            if (settings.language != code) {
                settings.language = code
                settings.voiceName = ""
                assistant.applyVoice()
                dialog?.dismiss()
                onLanguage()
            }
        }))

        // ---- theme
        val themes = listOf("light" to R.string.theme_light, "dark" to R.string.theme_dark, "time" to R.string.theme_time, "sensor" to R.string.theme_sensor)
        val range = TextView(ctx)
        range.setPadding(0, 0, 0, dp(6))
        range.textSize = 14f
        range.gravity = Gravity.END
        range.setTextColor(Palette.accent)
        fun showRange() {
            range.visibility = if (settings.theme == "time") View.VISIBLE else View.GONE
            range.text = host.getString(R.string.theme_time_range, clock(settings.darkFrom), clock(settings.darkTo))
        }
        box.addView(row(R.string.settings_theme, spinner(themes.map { host.getString(it.second) }, themes.indexOfFirst { it.first == settings.theme }) { i ->
            val chosen = themes[i].first
            if (chosen == "sensor") {
                val sm = host.getSystemService(Context.SENSOR_SERVICE) as SensorManager
                if (sm.getDefaultSensor(Sensor.TYPE_LIGHT) == null) {
                    Toast.makeText(host, R.string.theme_no_sensor, Toast.LENGTH_LONG).show()
                }
            }
            settings.theme = chosen
            showRange()
            onTheme()
        }))
        box.addView(range, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        showRange()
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
        voiceSpinner = Spinner(ctx)
        box.addView(row(R.string.assistant_voice, voiceSpinner))
        // two buttons of one size on one line, whatever the language
        val buttons = LinearLayout(ctx)
        buttons.orientation = LinearLayout.HORIZONTAL
        buttons.setPadding(0, dp(2), 0, dp(2))
        val test = button(R.string.assistant_test)
        test.setOnClickListener {
            assistant.applyVoice()
            assistant.chime()
            // a real warning: it shows how the chosen voice will sound on the road
            assistant.say(assistant.sample(), force = true)
            showVoiceHint()
        }
        buttons.addView(test, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val install = button(R.string.assistant_install)
        install.setOnClickListener {
            try {
                host.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                Toast.makeText(host, R.string.assistant_no_voice, Toast.LENGTH_LONG).show()
            }
        }
        val second = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        second.marginStart = dp(10)
        buttons.addView(install, second)
        box.addView(buttons)
        downloadRow = TextView(ctx)
        downloadRow.textSize = 14f
        downloadRow.setTextColor(Palette.accent)
        downloadRow.setPadding(0, dp(6), 0, dp(6))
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
        voiceHint.textSize = 13f
        voiceHint.setText(R.string.assistant_no_voice)
        voiceHint.setTextColor(0xFFE8590C.toInt())
        voiceHint.visibility = View.GONE
        box.addView(voiceHint)

        // ---- cameras and speed
        box.addView(switch(R.string.settings_cameras, settings.cameraWarn) { settings.cameraWarn = it })
        box.addView(slider(R.string.camera_distance, 100, 1000, 50, settings.cameraDistance,
            { host.getString(R.string.meters_value, it) }) { settings.cameraDistance = it })
        box.addView(switch(R.string.settings_speed, settings.speedAlert) { settings.speedAlert = it })
        box.addView(switch(R.string.speed_only_cameras, settings.speedOnlyNearCameras) { settings.speedOnlyNearCameras = it })
        box.addView(slider(R.string.speed_tolerance, 0, 30, 1, settings.speedTolerance,
            { host.getString(R.string.kmh_over, it) }) { settings.speedTolerance = it })

        // ---- the area of the map and its data
        box.addView(header(R.string.area_header))
        val areas = listOf(DataPack.CALGARY to R.string.area_calgary, DataPack.ALBERTA to R.string.area_alberta)
        box.addView(row(R.string.area_label, spinner(areas.map { host.getString(it.second) }, areas.indexOfFirst { it.first == areaNow }) { i ->
            dialog?.dismiss()
            onArea(areas[i].first)
        }))
        if (dataDate.isNotEmpty()) {
            box.addView(link(host.getString(R.string.area_data, dataDate)) {
                dialog?.dismiss()
                onCheckData()
            })
        }
        if (albertaKeptMb > 0) {
            box.addView(link(host.getString(R.string.area_delete, albertaKeptMb)) {
                dialog?.dismiss()
                onDeleteAlberta()
            })
        }

        // ---- what the map shows
        box.addView(header(R.string.settings_map))
        val layers = TextView(ctx)
        layers.textSize = 15f
        layers.setTextColor(Palette.accent)
        layers.setPadding(0, dp(6), 0, dp(6))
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
        box.addView(switch(R.string.map_road_works, settings.roadWorks) {
            settings.roadWorks = it
            onLayers()
        })

        val scroll = ScrollView(ctx)
        scroll.addView(box)
        dialog = AlertDialog.Builder(ctx)
            .setTitle(R.string.settings_title)
            .setView(scroll)
            .setPositiveButton(R.string.done, null)
            .setNeutralButton(R.string.about_title) { _, _ -> onAbout() }
            .show()
        assistant.start { fillVoices() }
    }

    /** A line of text that is tapped like a link. */
    private fun link(text: String, tapped: () -> Unit): TextView {
        val v = TextView(ctx)
        v.text = text
        v.textSize = 14f
        v.setTextColor(Palette.accent)
        v.setPadding(0, dp(6), 0, dp(6))
        v.setOnClickListener { tapped() }
        return v
    }

    /** An outlined button that keeps to one line: a long label gets smaller letters instead of a second line. */
    private fun button(text: Int): MaterialButton {
        val b = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        b.setText(text)
        b.isAllCaps = false
        b.maxLines = 1
        b.ellipsize = android.text.TextUtils.TruncateAt.END
        b.insetTop = dp(2)
        b.insetBottom = dp(2)
        b.minHeight = dp(42)
        b.minimumHeight = dp(42)
        b.setPadding(dp(8), 0, dp(8), 0)
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(b, 11, 14, 1, TypedValue.COMPLEX_UNIT_SP)
        return b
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
        val recorded = names.indexOf("r" + assistant.recorded)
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
                    settings.setPhraseVoice(assistant.lang, name.substring(1))
                    showVoiceHint()
                    return
                }
                settings.setPhraseVoice(assistant.lang, "")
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
            assistant.recorded.isNotEmpty()) View.GONE else View.VISIBLE
    }

    private fun header(text: Int): TextView {
        val v = TextView(ctx)
        v.setText(text)
        v.textSize = 13f
        v.setTypeface(v.typeface, android.graphics.Typeface.BOLD)
        v.isAllCaps = true
        v.letterSpacing = 0.04f
        v.setTextColor(Palette.accent)
        v.setPadding(0, dp(14), 0, dp(4))
        return v
    }

    private fun switch(text: Int, on: Boolean, changed: (Boolean) -> Unit): View {
        val v = SwitchCompat(ctx)
        v.setText(text)
        v.textSize = 15f
        v.isChecked = on
        v.setPadding(0, dp(5), 0, dp(5))
        v.setOnCheckedChangeListener { _, value -> changed(value) }
        return v
    }

    /** A slider with its value written above it. */
    private fun slider(label: Int, min: Int, max: Int, step: Int, value: Int, format: (Int) -> String, changed: (Int) -> Unit): View {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, dp(4), 0, dp(2))
        val title = TextView(ctx)
        title.textSize = 15f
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
        line.gravity = Gravity.CENTER_VERTICAL
        line.setPadding(0, dp(1), 0, dp(1))
        val t = TextView(ctx)
        t.setText(label)
        t.textSize = 15f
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
