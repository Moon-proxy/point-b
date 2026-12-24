package app.pointb

import android.app.Application
import org.maplibre.android.MapLibre

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Must run before the first MapView is inflated.
        MapLibre.getInstance(this)
        // the map's requests go through a client that adds the user's TomTom key to traffic pictures
        TrafficFlow.install()
    }
}
