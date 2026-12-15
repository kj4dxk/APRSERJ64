// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.util.Properties
import androidx.compose.runtime.collectAsState
import org.aprsfoundation.core.*
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

internal object DesktopDisplayPreferences {
 val fields=listOf(
  BeaconField("display.window_width","Main window width","1480",SettingKind.INTEGER),
  BeaconField("display.window_height","Main window height","900",SettingKind.INTEGER),
  BeaconField("display.window_maximized","Main window maximized","false",SettingKind.BOOLEAN),
  BeaconField("display.window_position_saved","Restore saved window position","false",SettingKind.BOOLEAN),
  BeaconField("display.window_x","Main window left","0",SettingKind.INTEGER),
  BeaconField("display.window_y","Main window top","0",SettingKind.INTEGER),
  BeaconField("display.port_status_details","Show full port status lines in the main sidebar","false",SettingKind.BOOLEAN),
  BeaconField("display.compact","Compact controls and station rows","true",SettingKind.BOOLEAN),
  BeaconField("display.ui_scale","Interface scale (0.7–1.3)","1.0",SettingKind.DECIMAL),
  BeaconField("display.high_contrast","High contrast text","false",SettingKind.BOOLEAN),
  BeaconField("display.symbol_pixels","Station icon size (pixels)","24",SettingKind.INTEGER),
  BeaconField("display.station_secondary","Station list second line","time",choices=listOf("time","path","coordinates","comment","none")),
  BeaconField("display.recent_auto_scroll","Keep newest station visible when sorted by recent","true",SettingKind.BOOLEAN),
  BeaconField("display.ribbon_hide_seconds","Auto-hide ribbon after seconds (0: keep open)","0",SettingKind.INTEGER),
  BeaconField("display.map_focus","Map focus mode","false",SettingKind.BOOLEAN),
  BeaconField("display.crosshairs","Map center crosshairs","true",SettingKind.BOOLEAN),
  BeaconField("display.grid_lines","Maidenhead grid lines","false",SettingKind.BOOLEAN),
  BeaconField("display.map_position","Show map center coordinates and grid","true",SettingKind.BOOLEAN),
  BeaconField("display.utc_grid","Show UTC and current position grid","true",SettingKind.BOOLEAN),
  BeaconField("display.custom_map_sources","Named tile sources: name | URL | attribution | attribution link","[]",SettingKind.STRINGS)
 )
 fun validate(p:Properties) {
  require(p.getProperty("display.window_width").toInt() in 200..32768 && p.getProperty("display.window_height").toInt() in 200..32768)
  require(p.getProperty("display.ui_scale").toDouble() in .7..1.3)
  require(p.getProperty("display.symbol_pixels").toInt() in 16..64)
  require(p.getProperty("display.ribbon_hide_seconds").toInt() in 0..300)
  require(p.getProperty("display.station_secondary") in listOf("time","path","coordinates","comment","none"))
  val sources=names(p.getProperty("display.custom_map_sources")).map(NamedMapSource::parse)
  require(sources.size<=32 && sources.map {it.name.lowercase()}.distinct().size==sources.size)
 }
}

internal fun stationSubtitle(station:AprsStation,mode:String,path:String=""):String=when(mode) {
 "coordinates"->"%.3f, %.3f".format(java.util.Locale.US,station.latitude,station.longitude)
 "comment"->station.comment
 "path"->path.ifBlank {"No received path"}
 "none"->""
 else->DateTimeFormatter.ofPattern("HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(station.heardAtMillis))
}

internal val LocalCompact=androidx.compose.runtime.staticCompositionLocalOf {false}
internal val LocalHighContrast=androidx.compose.runtime.staticCompositionLocalOf {false}
@androidx.compose.runtime.Composable internal fun DesktopInterface(model:AppModel,content:@androidx.compose.runtime.Composable ()->Unit) {
 val revision=model.settingsRevision.collectAsState().value
 val original=androidx.compose.ui.platform.LocalDensity.current
 val scale=androidx.compose.runtime.remember(revision){model.settings.getProperty("display.ui_scale","1.0").toFloat()}
 androidx.compose.runtime.CompositionLocalProvider(
  androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(original.density*scale,original.fontScale),
  LocalCompact provides model.settings.getProperty("display.compact","true").toBoolean(),
  LocalHighContrast provides model.settings.getProperty("display.high_contrast","false").toBoolean(),content=content)
}
