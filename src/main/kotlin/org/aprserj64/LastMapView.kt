package org.aprserj64

import java.util.Properties

internal data class LastMapView(val latitude: Double, val longitude: Double, val zoom: Double) {
    init {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
        require(zoom.isFinite() && zoom in 0.0..24.0)
    }
    fun write(values: Properties) {
        values.setProperty("map.last_latitude",latitude.toString())
        values.setProperty("map.last_longitude",longitude.toString())
        values.setProperty("map.last_zoom",zoom.toString())
    }
    companion object {
        fun saved(values: Properties): LastMapView? = runCatching {
            LastMapView(values.getProperty("map.last_latitude").toDouble(),
                values.getProperty("map.last_longitude").toDouble(),
                values.getProperty("map.last_zoom").toDouble())
        }.getOrNull()
        fun initial(values: Properties): LastMapView = saved(values)?.let {
            it.copy(zoom=it.zoom.coerceIn(values.getProperty("map.minimum_zoom").toDouble(),values.getProperty("map.maximum_zoom").toDouble()))
        } ?: LastMapView(values.getProperty("latitude").toDouble(),values.getProperty("longitude").toDouble(),values.getProperty("map.initial_zoom").toDouble())
    }
}
