package app.pointb

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * The language of the app: Russian, English or Ukrainian. One choice (in "Settings") sets both
 * what is written on the screen and what the assistant says.
 */
object Lang {
    /** The languages the app has, with their own names. */
    val ALL = listOf("ru" to "Русский", "en" to "English", "uk" to "Українська")

    fun code(context: Context): String {
        val saved = context.getSharedPreferences("pointb", Context.MODE_PRIVATE).getString("voice_lang", "ru") ?: "ru"
        return if (ALL.any { it.first == saved }) saved else "ru"
    }

    fun locale(code: String): Locale = when (code) {
        "en" -> Locale.US
        "uk" -> Locale("uk", "UA")
        else -> Locale("ru", "RU")
    }

    /** The language tag the routing engine writes its instructions in. */
    fun routing(code: String): String = when (code) {
        "en" -> "en-US"
        "uk" -> "uk-UA"
        else -> "ru-RU"
    }

    /** [base] with the app's language: its texts, plurals and dates come out in that language. */
    fun wrap(base: Context): Context {
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale(code(base)))
        return base.createConfigurationContext(config)
    }

    /** A text in the app's language from any context (a service, the application). */
    fun text(context: Context, res: Int, vararg args: Any): String = wrap(context).getString(res, *args)

    /**
     * The part of a release's notes written in [code]. The notes hold one part per language, each
     * after a line "[ru]", "[en]" or "[uk]"; notes without such lines are taken as Russian.
     */
    fun notes(all: String, code: String): String {
        val parts = HashMap<String, StringBuilder>()
        var current = "ru"
        for (line in all.lines()) {
            val tag = line.trim().lowercase(Locale.ROOT)
            if (tag.length == 4 && tag.startsWith("[") && tag.endsWith("]") && ALL.any { it.first == tag.substring(1, 3) }) {
                current = tag.substring(1, 3)
                continue
            }
            parts.getOrPut(current) { StringBuilder() }.append(line).append('\n')
        }
        return (parts[code] ?: StringBuilder()).toString().trim()
    }
}
