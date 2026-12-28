// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import java.util.Properties
import java.net.URI
import org.aprsfoundation.core.*

object FeaturePreferences {
 val fields=DesktopDisplayPreferences.fields+AdvancedPreferences.fields+AdditionalPreferences.fields+TacticalPreferences.fields+listOf(
  BeaconField("weather.label_age_minutes","Weather label maximum age (minutes)","30",SettingKind.INTEGER),
  BeaconField("connectivity.failover","Try other saved APRS-IS presets on failure","false",SettingKind.BOOLEAN),
  BeaconField("connectivity.aprs_is_adapter","APRS-IS adapter","auto"),
  BeaconField("connectivity.tcp_device_adapter","TCP devices adapter","auto"),
  BeaconField("connectivity.map_tile_adapter","Map tiles adapter","auto"),
  BeaconField("connectivity.web_service_adapter","Web services adapter","auto"),
  BeaconField("display.ribbon_expanded","Show ribbon commands","true",SettingKind.BOOLEAN),
  BeaconField("display.stations_visible","Show stations list","true",SettingKind.BOOLEAN),
  BeaconField("display.chat_visible","Show messages pane","true",SettingKind.BOOLEAN),
  BeaconField("display.theme","Window color theme","system",choices=listOf("system","dark","light")),
  BeaconField("display.stations_width","Stations pane width (dp)","225",SettingKind.INTEGER),
  BeaconField("display.chat_width","Messages pane width (dp)","350",SettingKind.INTEGER),
  BeaconField("display.messaged_calls","Receive positions for messaged callsigns and SSIDs","[]",SettingKind.STRINGS),
  BeaconField("messaging.sms_contacts","Saved SMS numbers","[]",SettingKind.STRINGS),
  BeaconField("display.search","Station search",""),
  BeaconField("display.units","Display units","imperial",choices=listOf("imperial","metric")),
  BeaconField(MapSymbols.key,"Map symbol filter","*"),
  BeaconField("display.kind","Station type","all",choices=listOf("all","weather","moving","objects","rf","message-capable","frequency","frequency-issues","telemetry","status","altitude","direct-rf","igates","ambiguous","mic-e")),
  BeaconField("display.sort","Station sorting","callsign",choices=listOf("callsign","recent","distance")),
  BeaconField("display.maximum_age_minutes","Station age limit (minutes)","30",SettingKind.INTEGER),
  BeaconField("display.restore_stations","Restore station positions on startup","true",SettingKind.BOOLEAN),
  BeaconField("display.symbols","Show APRS symbols","true",SettingKind.BOOLEAN),
  BeaconField("display.trails","Show selected station trail","true",SettingKind.BOOLEAN),
  BeaconField("display.tracking_calls","Saved tracking windows (up to 8)","[]",SettingKind.STRINGS),
  BeaconField("display.follow_call","Followed station callsign",""),
  BeaconField("display.follow","Follow selected station","false",SettingKind.BOOLEAN),
  BeaconField("history.enabled","Record position history","true",SettingKind.BOOLEAN),
  BeaconField("history.maximum_points","Total stored track points","100000",SettingKind.INTEGER),
  BeaconField("display.cleared_before_millis","Hide received positions at or before this time (Unix milliseconds)","0",SettingKind.INTEGER),
  BeaconField("history.trail_gap_km","Break map trails across gaps larger than (km, 0 for unlimited)","500",SettingKind.INTEGER),
  BeaconField("history.track_points","Points per displayed/exported track","1000",SettingKind.INTEGER),
  BeaconField("offline.enabled","Use downloaded base map only","false",SettingKind.BOOLEAN),
  BeaconField("offline.maximum_tiles","Maximum tiles per download","1000",SettingKind.INTEGER),
  BeaconField("offline.maximum_megabytes","Offline tile storage budget (MB)","1024",SettingKind.INTEGER),
  BeaconField("weather.units","Weather units","display",choices=listOf("display","metric","us")),
  BeaconField("weather.enabled","Fetch weather alerts","false",SettingKind.BOOLEAN),
  BeaconField("weather.alerts_url","GeoJSON alert service URL","https://api.weather.gov/alerts/active?point={lat},{lon}"),
  BeaconField("weather.refresh_seconds","Alert refresh interval (seconds)","300",SettingKind.INTEGER),
  BeaconField("weather.radar_enabled","Show radar overlay","false",SettingKind.BOOLEAN),
  BeaconField("weather.radar_url","Radar XYZ tile URL",""),
  BeaconField("weather.radar_opacity","Radar opacity","0.6",SettingKind.DECIMAL),
  BeaconField("groups.server","Announcement server","ANSRVR"),
  BeaconField("groups.peer_enabled","Enable independently hosted IP group","false",SettingKind.BOOLEAN),
  BeaconField("groups.peer_name","Independent group name","LOCAL"),
  BeaconField("groups.peer_addresses","Group seats (CALL=host:UDP-port, including this station)","[]",SettingKind.STRINGS),
  BeaconField("groups.peer_key","Shared independent-group encryption key (32 bytes, Base64)",""),
  BeaconField("groups.relay_eligible","Volunteer as an independent group relay","true",SettingKind.BOOLEAN),
  BeaconField("groups.names","Saved announcement groups","[]",SettingKind.STRINGS),
  BeaconField("groups.keepalive","Keep joined groups active","false",SettingKind.BOOLEAN),
  BeaconField("groups.keepalive_minutes","Group keepalive interval (minutes)","120",SettingKind.INTEGER),
  BeaconField("kiosk.server","QRU query destination","QRU"),
  BeaconField("kiosk.enabled","Answer queries to my callsign","false",SettingKind.BOOLEAN),
  BeaconField("kiosk.entries","Kiosk entries: TOPIC=response, one per line","[]",SettingKind.STRINGS),
  BeaconField("kiosk.minimum_seconds","Minimum reply interval per sender","60",SettingKind.INTEGER),
  BeaconField("alerts.messages","New message alerts","true",SettingKind.BOOLEAN),
  BeaconField("alerts.watch_calls","Alert on callsigns (one per line)","[]",SettingKind.STRINGS),
  BeaconField("alerts.desktop","Show desktop tray notifications","false",SettingKind.BOOLEAN),
  BeaconField("alerts.sound","Play alert sound","false",SettingKind.BOOLEAN),
  BeaconField("alerts.minimum_seconds","Minimum sound interval","30",SettingKind.INTEGER)
 )
 fun validate(p: Properties) {
  require(p.getProperty("weather.label_age_minutes").toLong() in 1..1440) {"Weather label age must be between 1 and 1440 minutes."}
  NetworkResource.entries.forEach { resource ->
   val selection=p.getProperty(resource.key,AUTO_ADAPTER)
   require(selection in listOf(AUTO_ADAPTER,SYSTEM_ADAPTER) || selection.startsWith("nic:") && selection.length in 5..128)
  }
  DesktopDisplayPreferences.validate(p);AdvancedPreferences.validate(p)
  TacticalPreferences.validate(p)
  AdditionalPreferences.validate(p)
  fun n(k:String)=p.getProperty(k).toInt()
  require(p.getProperty("display.cleared_before_millis","0").toLong()>=0)
  require(n("display.maximum_age_minutes") in 1..1440 && n("history.maximum_points") in 1000..1000000 && n("history.track_points") in 2..10000 && n("history.trail_gap_km") in 0..21000)
  require(n("offline.maximum_tiles")>0 && n("offline.maximum_megabytes")>=16)
  require(n("weather.refresh_seconds") in 60..86400 && p.getProperty("weather.radar_opacity").toDouble() in 0.0..1.0)
  require(n("groups.keepalive_minutes") in 10..720 && n("kiosk.minimum_seconds") in 10..86400 && n("alerts.minimum_seconds") in 1..3600)
  require(AprsProtocol.validCallsign(p.getProperty("groups.server")) && AprsProtocol.validCallsign(p.getProperty("kiosk.server")))
  require(names(p.getProperty("groups.names")).all {it.matches(Regex("[A-Za-z0-9_-]{1,20}"))})
  if(p.getProperty("groups.peer_enabled").toBoolean()) PeerGroupConfig.parse(p,p.getProperty("callsign"))
  require(names(p.getProperty("display.tracking_calls")).size<=8 && names(p.getProperty("display.tracking_calls")).all {it.length in 1..9 && it.all {c->c.code in 32..126}})
  require(names(p.getProperty("alerts.watch_calls")).all {AprsProtocol.validCallsign(it)})
  require(names(p.getProperty("kiosk.entries")).size<=50)
  names(p.getProperty("kiosk.entries")).forEach {require('=' in it && it.substringBefore('=').matches(Regex("[A-Z0-9_-]{1,20}")) && AprsMessages.validText(it.substringAfter('=')))}
  for(key in listOf("weather.alerts_url","weather.radar_url")) {
   val text=p.getProperty(key);if(text.isBlank()) {require(key=="weather.radar_url" && !p.getProperty("weather.radar_enabled").toBoolean());continue}
   val uri=URI(text.replace("{lat}","0").replace("{lon}","0").replace("{z}","0").replace("{x}","0").replace("{y}","0"))
   require(uri.scheme in listOf("http","https") && uri.host!=null)
  }
  if(p.getProperty("weather.radar_enabled").toBoolean()) require(listOf("{x}","{y}","{z}").all {it in p.getProperty("weather.radar_url")})
 }
}
