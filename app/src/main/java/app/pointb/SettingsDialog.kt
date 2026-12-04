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
) {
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
            assistant.say(if (assistant.isRussian) "Через 400 метров камера. Контроль скорости." else "Camera in 400 meters. Speed enforcement.", force = true)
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
        val distances = listOf(200, 300, 400, 500, 700, 1000)
        box.addView(row(R.string.camera_distance, spinner(distances.map { host.getString(R.string.meters_value, it) },
            distances.indexOf(settings.cameraDistance)) { settings.cameraDistance = distances[it] }))
        box.addView(switch(R.string.settings_speed, settings.speedAlert) { settings.speedAlert = it })
        val margins = listOf(0, 3, 5, 10, 15, 20)
        box.addView(row(R.string.speed_tolerance, spinner(margins.map { host.getString(R.string.kmh_over, it) },
            margins.indexOf(settings.speedTolerance)) { settings.speedTolerance = margins[it] }))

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
        val options = assistant.voices()
        val labels = ArrayList<String>()
        val names = ArrayList<String>()
        labels.add(host.getString(R.string.voice_default))
        names.add("")
        for (o in options) {
            labels.add(host.getString(when (o.gender) {
                'f' -> R.string.voice_female
                'm' -> R.string.voice_male
                else -> R.string.voice_other
            }, o.number))
            names.add(o.name)
        }
        voiceNames = names
        val adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, labels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        voiceSpinner.onItemSelectedListener = null
        voiceSpinner.adapter = adapter
        voiceSpinner.setSelection(names.indexOf(settings.voiceName).coerceAtLeast(0), false)
        voiceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val name = voiceNames.getOrNull(position) ?: return
                if (name == settings.voiceName) return
                settings.voiceName = name
                assistant.applyVoice()
            }
        }
        showVoiceHint()
    }

    private fun showVoiceHint() {
        voiceHint.visibility = if (assistant.languageAvailable) View.GONE else View.VISIBLE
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

    private fun row(label: Int, control: View): View {
        val line = LinearLayout(ctx)
        line.orientation = LinearLayout.HORIZONTAL
        line.gravity = android.view.Gravity.CENTER_VERTICAL
        line.setPadding(0, dp(4), 0, dp(4))
        val t = TextView(ctx)
        t.setText(label)
        t.textSize = 16f
        line.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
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
