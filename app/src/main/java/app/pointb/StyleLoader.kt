package app.pointb

import android.content.Context
import java.io.File

object StyleLoader {
    /** The bundled style with the tile archive and the bundled fonts plugged in. */
    fun load(context: Context, tiles: File, dark: Boolean = false): String {
        val json = context.assets.open(if (dark) "style-dark.json" else "style.json").bufferedReader().use { it.readText() }
        return json
            .replace("__TILES__", "pmtiles://file://" + tiles.absolutePath)
            .replace("__GLYPHS__", "asset://fonts/{fontstack}/{range}.pbf")
    }
}
