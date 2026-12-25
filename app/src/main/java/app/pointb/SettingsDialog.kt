package app.pointb

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.text.SpannableString
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.TextViewCompat
import com.google.android.material.button.MaterialButton
import java.util.Locale

/**
 * The "Settings" window: the language, the theme of the map, the voice assistant, the area of
 * the map, what the map shows. Every change applies at once.
 *
 * Every line is built the same way, so the window reads as one list: a setting with a few
 * values is its name with the chosen value under it (a tap opens the list of values), a switch
 * is its name with the switch at the right edge, an action is one line in the accent colour.
 * All of them begin at the same left edge as the title and end at the same right edge; nothing
 * is sized by its text, so no text can push a control out of the window.
 */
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
    /** What to say under the switches of public transport: how long the timetable holds, or that the data has none. */
    private val transitNote: String,
    /** The data on the phone has public transport in it. */
    private val transitReady: Boolean,
    private val onTransit: () -> Unit,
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
    private lateinit var voiceRow: Choice
    private lateinit var voiceHint: TextView
    private var voiceNames: List<String> = emptyList()

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()

    /** The left and right edge of every line: the same as the title of the window has. */
    private val side = dp(24)

    private var dialog: AlertDialog? = null

    fun show() {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, dp(2), 0, dp(8))

        // ---- the language of the texts and of the voice; the screen is made again in the new one
        box.addView(header(R.string.settings_general, first = true))
        val language = Choice(R.string.assistant_language) { i ->
            val code = Lang.ALL[i].first
            if (settings.language != code) {
                settings.language = code
                settings.voiceName = ""
                assistant.applyVoice()
                dialog?.dismiss()
                onLanguage()
            }
        }
        language.set(Lang.ALL.map { it.second }, Lang.ALL.indexOfFirst { it.first == settings.language })
        box.addView(language.view)

        // ---- theme
        val themes = listOf("light" to R.string.theme_light, "dark" to R.string.theme_dark, "time" to R.string.theme_time, "sensor" to R.string.theme_sensor)
        val range = action("") {}
        fun showRange() {
            range.visibility = if (settings.theme == "time") View.VISIBLE else View.GONE
            range.text = host.getString(R.string.theme_time_range, clock(settings.darkFrom), clock(settings.darkTo))
        }
        val theme = Choice(R.string.settings_theme) { i ->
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
        }
        theme.set(themes.map { host.getString(it.second) }, themes.indexOfFirst { it.first == settings.theme })
        box.addView(theme.view)
        box.addView(range)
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
        voiceRow = Choice(R.string.assistant_voice) { position -> voiceChosen(position) }
        box.addView(voiceRow.view)
        // two buttons of one size on one line, whatever the language
        val buttons = LinearLayout(ctx)
        buttons.orientation = LinearLayout.HORIZONTAL
        buttons.setPadding(side, dp(4), side, dp(6))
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
        second.marginStart = dp(12)
        buttons.addView(install, second)
        box.addView(buttons)
        downloadRow = action("") {
            if (downloading || voiceHost.neuralReady) return@action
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
        voiceHint.setPadding(side, dp(2), side, dp(6))
        voiceHint.visibility = View.GONE
        box.addView(voiceHint)

        // ---- cameras and speed
        box.addView(header(R.string.settings_warnings))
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
        val area = Choice(R.string.area_label) { i ->
            dialog?.dismiss()
            onArea(areas[i].first)
        }
        area.set(areas.map { host.getString(it.second) }, areas.indexOfFirst { it.first == areaNow })
        box.addView(area.view)
        if (dataDate.isNotEmpty()) {
            box.addView(action(host.getString(R.string.area_data, dataDate)) {
                dialog?.dismiss()
                onCheckData()
            })
        }
        if (albertaKeptMb > 0) {
            box.addView(action(host.getString(R.string.area_delete, albertaKeptMb)) {
                dialog?.dismiss()
                onDeleteAlberta()
            })
        }

        // ---- public transport
        box.addView(header(R.string.settings_transit))
        box.addView(switch(R.string.transit_stops, settings.transitStops) {
            settings.transitStops = it
            onTransit()
        })
        box.addView(switch(R.string.transit_live, settings.transitLive) {
            settings.transitLive = it
            onTransit()
        })
        if (transitReady) {
            if (transitNote.isNotEmpty()) box.addView(note(transitNote))
        } else {
            // the data on the phone is older than this part of the app: a tap looks for newer data
            box.addView(action(transitNote) {
                dialog?.dismiss()
                onCheckData()
            })
        }

        // ---- what the map shows
        box.addView(header(R.string.settings_map))
        fun layersText(): String {
            val n = settings.poiGroups.size
            return if (n == 0) host.getString(R.string.map_places_none) else host.getString(R.string.map_places_some, n)
        }
        val layers = Line(R.string.map_places_label) { line ->
            val chosen = HashSet(settings.poiGroups)
            val checked = BooleanArray(groups.size) { groups[it].first in chosen }
            AlertDialog.Builder(ctx)
                .setTitle(R.string.map_places_title)
                .setMultiChoiceItems(groups.map { it.second }.toTypedArray(), checked) { _, which, on ->
                    if (on) chosen.add(groups[which].first) else chosen.remove(groups[which].first)
                }
                .setPositiveButton(R.string.done) { _, _ ->
                    settings.poiGroups = chosen
                    line.text = layersText()
                    onLayers()
                }
                .setNeutralButton(R.string.map_places_clear) { _, _ ->
                    settings.poiGroups = emptySet()
                    line.text = layersText()
                    onLayers()
                }
                .show()
        }
        layers.text = layersText()
        box.addView(layers.view)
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

    /** A line of two: the name of a setting and, under it in grey, what it is set to. A tap does [tapped]. */
    private inner class Line(title: Int, tapped: (Line) -> Unit) {
        val view = LinearLayout(ctx)
        private val value = TextView(ctx)

        var text: String
            get() = value.text.toString()
            set(v) {
                value.text = v
            }

        init {
            view.orientation = LinearLayout.VERTICAL
            view.gravity = Gravity.CENTER_VERTICAL
            view.minimumHeight = dp(60)
            view.setPadding(side, dp(9), side, dp(9))
            val name = TextView(ctx)
            name.setText(title)
            name.textSize = 16f
            name.setTextColor(Palette.text)
            value.textSize = 14f
            value.setTextColor(Palette.text2)
            value.setPadding(0, dp(2), 0, 0)
            view.addView(name)
            view.addView(value)
            tappable(view)
            view.setOnClickListener { tapped(this@Line) }
        }
    }

    /**
     * A setting with a few values to choose from: its name and, under it, the value chosen.
     * A tap on the line opens the list of the values.
     */
    private inner class Choice(private val title: Int, private val changed: (Int) -> Unit) {
        private val line = Line(title) { open() }
        val view: View get() = line.view
        private var labels: List<String> = emptyList()
        private var selected = 0

        fun set(all: List<String>, chosen: Int) {
            labels = all
            selected = if (all.isEmpty()) 0 else chosen.coerceIn(0, all.size - 1)
            line.text = all.getOrNull(selected) ?: ""
        }

        private fun open() {
            if (labels.isEmpty()) return
            AlertDialog.Builder(ctx)
                .setTitle(title)
                .setSingleChoiceItems(labels.toTypedArray(), selected) { d, which ->
                    d.dismiss()
                    if (which != selected) {
                        selected = which
                        line.text = labels[which]
                        changed(which)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    /** The line answers a touch the way a list item does. */
    private fun tappable(v: View) {
        val out = TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)
        if (out.resourceId != 0) v.setBackgroundResource(out.resourceId)
        v.isClickable = true
        v.isFocusable = true
    }

    /** One line in the accent colour that does something when tapped. */
    private fun action(text: String, tapped: () -> Unit): TextView {
        val v = TextView(ctx)
        v.text = text
        v.textSize = 15f
        v.setTextColor(Palette.accent)
        v.gravity = Gravity.CENTER_VERTICAL
        v.minHeight = dp(46)
        v.setPadding(side, dp(8), side, dp(8))
        tappable(v)
        v.setOnClickListener { tapped() }
        return v
    }

    /** A line of small grey text that explains the setting above it. */
    private fun note(text: String): TextView {
        val v = TextView(ctx)
        v.text = text
        v.textSize = 13f
        v.setTextColor(Palette.text2)
        v.setPadding(side, dp(2), side, dp(8))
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
        b.minHeight = dp(44)
        b.minimumHeight = dp(44)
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
        val recorded = names.indexOf("r" + assistant.recorded)
        val chosen = when {
            recorded >= 0 -> recorded
            neural -> names.indexOf("n" + settings.neuralVoice.coerceIn(0, 9)).coerceAtLeast(0)
            else -> names.indexOf(settings.voiceName).coerceAtLeast(0)
        }
        voiceRow.set(labels, chosen)
        showVoiceHint()
    }

    /** A voice was picked in the list: a recorded one, one of the offline model, or one of the phone. */
    private fun voiceChosen(position: Int) {
        val name = voiceNames.getOrNull(position) ?: return
        if (name.startsWith("r") && name.length == 3) {
            settings.setPhraseVoice(assistant.lang, name.substring(1))
            showVoiceHint()
            return
        }
        settings.setPhraseVoice(assistant.lang, "")
        if (name.startsWith("n") && name.length == 2) {
            settings.neuralVoice = name.substring(1).toInt()
            showVoiceHint()
            return
        }
        if (name != settings.voiceName) {
            settings.voiceName = name
            assistant.applyVoice()
        }
        showVoiceHint()
    }

    private fun showVoiceHint() {
        voiceHint.visibility = if (assistant.languageAvailable || voiceHost.neuralReady ||
            assistant.recorded.isNotEmpty()) View.GONE else View.VISIBLE
    }

    /** The name of a group of settings, with a thin line over it that parts it from the group before. */
    private fun header(text: Int, first: Boolean = false): View {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        if (!first) {
            val line = View(ctx)
            line.setBackgroundColor(Palette.line)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            lp.topMargin = dp(10)
            box.addView(line, lp)
        }
        val v = TextView(ctx)
        v.setText(text)
        v.textSize = 12f
        v.setTypeface(v.typeface, android.graphics.Typeface.BOLD)
        v.isAllCaps = true
        v.letterSpacing = 0.08f
        v.setTextColor(Palette.accent)
        v.setPadding(side, dp(if (first) 6 else 18), side, dp(4))
        box.addView(v)
        return box
    }

    private fun switch(text: Int, on: Boolean, changed: (Boolean) -> Unit): View {
        val v = SwitchCompat(ctx)
        v.setText(text)
        v.textSize = 16f
        v.setTextColor(Palette.text)
        v.isChecked = on
        v.minHeight = dp(52)
        v.switchPadding = dp(16)
        v.setPadding(side, dp(6), side, dp(6))
        v.setOnCheckedChangeListener { _, value -> changed(value) }
        return v
    }

    /** A slider: its name with the value, in the accent colour, at the end of the line; the bar under it. */
    private fun slider(label: Int, min: Int, max: Int, step: Int, value: Int, format: (Int) -> String, changed: (Int) -> Unit): View {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, dp(10), 0, dp(4))
        val title = TextView(ctx)
        title.textSize = 16f
        title.setTextColor(Palette.text)
        title.setPadding(side, 0, side, 0)
        val start = value.coerceIn(min, max)
        fun write(v: Int) {
            val name = host.getString(label)
            val text = SpannableString(name + " " + format(v))
            text.setSpan(ForegroundColorSpan(Palette.accent), name.length + 1, text.length, 0)
            title.text = text
        }
        write(start)
        val bar = SeekBar(ctx)
        bar.max = (max - min) / step
        bar.progress = (start - min) / step
        // the bar begins and ends where the texts do; the room for the knob at its ends is beyond that
        val knob = dp(16)
        bar.setPadding(knob, dp(10), knob, dp(8))
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = min + progress * step
                write(v)
                if (fromUser) changed(v)
            }
        })
        box.addView(title)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.marginStart = side - knob
        lp.marginEnd = side - knob
        box.addView(bar, lp)
        return box
    }

    private fun clock(minutes: Int): String = String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)

    private fun pickTime(minutes: Int, picked: (Int) -> Unit) {
        TimePickerDialog(ctx, { _, h, m -> picked(h * 60 + m) }, minutes / 60, minutes % 60, DateFormat.is24HourFormat(host)).show()
    }
}
