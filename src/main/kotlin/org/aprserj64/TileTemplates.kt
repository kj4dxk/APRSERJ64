package org.aprserj64

import java.util.Properties

internal object TileTemplates {
    private val keys=setOf("tile_url","overlay_url","underlay_url","project_preset_url","project_preset_hidpi_url","osm_preset_url")
    fun normalize(value: String): String = value.trim().replace("&amp;","&",ignoreCase=true)
        .replace("%z","{z}",ignoreCase=true).replace("%x","{x}",ignoreCase=true).replace("%y","{y}",ignoreCase=true)
    fun normalize(values: Properties) {
        keys.forEach {key->values.getProperty("map.$key")?.let {values.setProperty("map.$key",normalize(it))}}
    }
}
