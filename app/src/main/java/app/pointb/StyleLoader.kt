package app.pointb

import android.content.Context
import java.io.File

object StyleLoader {
    /** The bundled style with the tile archive and the bundled fonts plugged in. */
    fun load(context: Context, tiles: File, dark: Boolean = false, satellite: Boolean = false): String {
        val name = if (satellite) "style-sat.json" else if (dark) "style-dark.json" else "style.json"
        val json = context.assets.open(name).bufferedReader().use { it.readText() }
        return json
            .replace("__TILES__", "pmtiles://file://" + tiles.absolutePath)
            .replace("__GLYPHS__", "asset://fonts/{fontstack}/{range}.pbf")
    }
}
