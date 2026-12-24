package app.pointb

import android.app.Application
import android.content.Context
import org.maplibre.android.MapLibre

class App : Application() {
    // texts asked for outside a screen (a notice from the installer) come in the app's language too
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Lang.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        // Must run before the first MapView is inflated.
        MapLibre.getInstance(this)
        // the map's requests go through a client that adds the user's TomTom key to traffic pictures
        TrafficFlow.install()
    }
}
