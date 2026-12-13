package org.aprserj64

import java.util.Properties

internal object MapHome {
    fun save(values:Properties,view:LastMapView) {
        values.setProperty("map.home_enabled","true")
        values.setProperty("map.home_latitude",view.latitude.toString())
        values.setProperty("map.home_longitude",view.longitude.toString())
        values.setProperty("map.home_zoom",view.zoom.toString())
    }
    fun view(values:Properties):LastMapView {
        val view=if(values.getProperty("map.home_enabled","false").toBoolean())
            LastMapView(values.getProperty("map.home_latitude").toDouble(),values.getProperty("map.home_longitude").toDouble(),values.getProperty("map.home_zoom").toDouble())
        else LastMapView(values.getProperty("position.latitude").toDouble(),values.getProperty("position.longitude").toDouble(),values.getProperty("map.initial_zoom").toDouble())
        return view.copy(zoom=view.zoom.coerceIn(values.getProperty("map.minimum_zoom").toDouble(),values.getProperty("map.maximum_zoom").toDouble()))
    }
}
