package app.pointb

import android.content.Context
import java.io.File

object StyleLoader {

    /**
     * The bundled style with the tile archive and the bundled fonts plugged in.
     * [fontsDir] null: glyphs are read straight from the APK assets; otherwise from that folder.
     */
    fun load(context: Context, tiles: File, fontsDir: File?): String {
        val json = context.assets.open("style.json").bufferedReader().use { it.readText() }
        val glyphs = if (fontsDir == null) {
            "asset://fonts/{fontstack}/{range}.pbf"
        } else {
            "file://" + fontsDir.absolutePath + "/{fontstack}/{range}.pbf"
        }
        return json
            .replace("__TILES__", "pmtiles://file://" + tiles.absolutePath)
            .replace("__GLYPHS__", glyphs)
    }

    /** Copy the bundled glyph files out of the APK (once per app version). Blocking. */
    fun extractFonts(context: Context): File {
        val dir = File(context.filesDir, "fonts")
        val marker = File(dir, "version-" + BuildConfig.VERSION_CODE)
        if (marker.exists()) return dir
        dir.deleteRecursively()
        for (font in context.assets.list("fonts") ?: emptyArray<String>()) {
            val out = File(dir, font).apply { mkdirs() }
            for (name in context.assets.list("fonts/$font") ?: emptyArray<String>()) {
                context.assets.open("fonts/$font/$name").use { input ->
                    File(out, name).outputStream().use { input.copyTo(it) }
                }
            }
        }
        marker.writeText("ok")
        return dir
    }
}
