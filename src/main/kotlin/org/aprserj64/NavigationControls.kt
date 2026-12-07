// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun ActionIcon(icon:ImageVector,label:String,enabled:Boolean=true,onClick:()->Unit) {
 HelpArea(UiHelp.action(label)) {
  IconButton(onClick=onClick,enabled=enabled) {Icon(icon,contentDescription=label)}
 }
}

@Composable internal fun ChoiceMenu(label:String,value:String,choices:List<Pair<String,String>>,modifier:Modifier=Modifier,help:String=UiHelp.field(label),onSelect:(String)->Unit) {
 var expanded by remember {mutableStateOf(false)}
 Box(modifier) {
  HelpOutlinedButton(help,onClick={expanded=true},modifier=Modifier.fillMaxWidth(),fill=true) {
   Column(Modifier.weight(1f)) {HelpText(label,fontSize=10.sp,color=MaterialTheme.colors.onSurface.copy(alpha=.65f));HelpText(choices.firstOrNull {it.first==value}?.second?:value,fontSize=13.sp)}
   Icon(AppIcons.ArrowDropDown,contentDescription=null)
  }
  DropdownMenu(expanded=expanded,onDismissRequest={expanded=false},modifier=Modifier.heightIn(max=380.dp)) {
   choices.forEach {(key,title)->HelpMenuItem("Choose $title for ${label.lowercase()}. $help",onClick={onSelect(key);expanded=false}) {HelpText(title,fontWeight=if(key==value)FontWeight.Bold else FontWeight.Normal)}}
  }
 }
}

internal data class NavigationSection(val id:String,val title:String,val group:String,val keywords:String="")
private val fullFeedAliases=setOf("full feed","full-feed","is","aprs-is","aprs is","database","db","sqlite")
private val fullFeedSection=NavigationSection("FullFeed","APRS-IS full-feed recording","Files & services",fullFeedAliases.joinToString(" ")+" archive disk size storage growth rate GB per month SQLite query read only map archived stations callsigns radius everything")
internal val settingsSections=listOf(
 NavigationSection("Updates","Updates","Everyday","software update upgrade latest release installer download new version rollback GitHub check for updates"),
 NavigationSection("Position","My position","Everyday","GPS GNSS NMEA GPSD COM port receiver baud rate fixed location manual coordinates latitude longitude altitude elevation home QTH accuracy stale fix plus code"),NavigationSection("Beacon","Beaconing","Everyday","position report transmit timing GeniusBeaconing SmartBeaconing time only APRSIS32 corner pegging turn start stop forecast error interval Mic-E compression odometer mileage trip distance report reset choose symbol icon"),
 NavigationSection("Map","Map appearance","Everyday","basemap tiles OSM OpenStreetMap pdeffenb map provider tile server overlay underlay opacity transparency zoom magnification cache high DPI resolution rendering frame rate"),NavigationSection("Display","Station display","Everyday","station list sort filter trails callsign chat pane sidebar width light dark theme follow operating system restore remembered stations age expiry imperial metric units ribbon"),NavigationSection("Messaging","Messages","Everyday","QSO chat inbox away message autoresponder auto reply SMS text message telephone contacts email gateway acknowledgment"),
 NavigationSection("Operating","Receive area & filters","Everyday","receive area radius range kilometers footprint APRS-IS filter server subscription buddy moving viewport packet monitor buffer local TCP feed"),NavigationSection("Offline","Offline maps","Everyday","offline maps download tiles no internet airplane mode disk space size MB storage limit tile budget"),
 NavigationSection("Status","Station status","Station & objects","status report station text grid square Maidenhead locator timestamp interval send status now"),NavigationSection("Objects","Objects & items","Station & objects","object item marker waypoint shape polygon area line colour color vertices advertise publish kill remove symbol icon RF path frequency beacon schedule"),NavigationSection("Multitrack","Tracking windows","Station & objects","tracking window co-follow track multiple stations side by side saved views"),
 NavigationSection("Weather","Weather alerts","Weather & data","WX forecast watches warnings alerts radar precipitation layers temperature Fahrenheit Celsius imperial metric"),NavigationSection("Weatherstation","My weather station","Weather & data","personal weather station PWS wxnow.txt sensor file CWOP reporting interval freshness stale age local time UTC timezone weather object"),NavigationSection("Telemetry","Telemetry","Weather & data","sensor analog digital channels bits equations labels measurements T# PARM UNIT EQNS BITS sample input file transmit interval"),NavigationSection("Legacyweather","APRS weather","Weather & data","NWS National Weather Service advisories warning boundaries county zones shapefile SHP DBF UGC filter"),NavigationSection("Digital","Digital-mode imports","Weather & data","digital modes FT8 JS8 JS8Call JT65 WSJT-X decoder log file spots stations import age transmit"),
 NavigationSection("History","History storage","Files & services","station position history breadcrumb trail past track points archive export track length"),NavigationSection("Logging","Track logging","Files & services","GPX GPS tracks trip recording CSV spreadsheet files retention cleanup delete old logs"),fullFeedSection,NavigationSection("Imports","GPX imports","Files & services","load GPX tracks routes waypoints OpenStreetMap OSM file bundled map import points"),NavigationSection("Services","Service addresses","Files & services","URLs web endpoints server addresses routing geocoder address search server manual wiki source GitHub license passcode help"),NavigationSection("Connectivity","Network adapters & recovery","Files & services","network interface adapter NIC Wi-Fi wifi Ethernet failover reconnect fallback backup server test network adapters reachability automatic system default"),
 NavigationSection("Groups","Group messages","Advanced","ANSRVR chat room group membership announcements keepalive peer to peer IP relay encryption generate copy group key"),NavigationSection("Bulletins","Bulletins","Advanced","BLN announcement scheduled broadcast recurring bulletin interval publish text"),NavigationSection("Alerts","Notifications","Advanced","notification alarm desktop popup sound audible beep watchlist callsigns proximity nearby lost station disconnect cooldown"),NavigationSection("Tactical","Tactical overlays","Advanced","map callsign labels overlapping declutter nickname alias dead reckoning predicted course PHG range radio horizon direction finding bearings foxhunt DX packet paths"),NavigationSection("Qru","QRU server","Advanced","QRU nearby objects responder discovery advertisement broadcast interval RF route"),NavigationSection("Queries","Query replies","Advanced","automatic APRS query replies responder requests reply limit throttle rate limit"),NavigationSection("Satellites","Satellites","Advanced","orbit orbital elements TLE Keplerian passes prediction ISS space station tracking ephemeris"),NavigationSection("Platforms","Device identification","Advanced","device identification model manufacturer radio hardware APRS destination code TOCALL lookup database"),NavigationSection("Kiosk","Unattended operation","Advanced","unattended station automatic answers FAQ topics QRU responder minimum reply interval")
)
internal val toolSections=listOf(
 NavigationSection("Station","Selected station","Everyday"),NavigationSection("Weather","Weather reports","Everyday"),NavigationSection("Tracks","Export a track","Everyday","GPX CSV"),NavigationSection("Offline","Download maps","Everyday","tiles offline"),NavigationSection("Alerts","Notifications","Everyday"),
 NavigationSection("QRU","Find nearby objects","Messages & objects"),NavigationSection("Bulletins","Bulletins","Messages & objects"),NavigationSection("Email","Send APRS email","Messages & objects"),NavigationSection("Frequency","Repeater objects","Messages & objects"),
 NavigationSection("Telemetry","Telemetry charts","Measurements"),NavigationSection("GPS sky","GPS reception","Measurements"),NavigationSection("Local sensors","Local sensors","Measurements"),
 NavigationSection("GPX import","Import GPX","Advanced"),NavigationSection("Satellites","Satellite passes","Advanced"),NavigationSection("Weather boundaries","Weather boundaries","Advanced"),NavigationSection("Radio DX","Radio reach","Advanced"),NavigationSection("Direction finding","Direction finding","Advanced"),NavigationSection("Platforms","Device identification","Advanced")
)

internal val navigationActions=listOf(
 NavigationSection("action:connection","My callsign & passcode","Connection","my call callsign call sign ssid password pass code login account change edit server connect"),
 NavigationSection("action:ports","Radio & GPS ports","Menu","radio GPS TNC modem KISS BLE Bluetooth serial USB COM baud bitrate parity stop bits 8N1 AGWPE Dire Wolf TCP SPP wiring PTT digipeater iGate preset diagnostics"),
 NavigationSection("action:packets","Packet monitor","Menu","diagnostics raw traffic server responses"),
 NavigationSection("action:update","Check for updates","Menu","update updates updater updating upgrade release version install download GitHub help about"),
 NavigationSection("action:about","About & license","Menu","version credits attribution manual help"),
 NavigationSection("action:alltools","All tools","Menu","station details"),
 NavigationSection("action:practice","Practice with local demo","Menu","sample simulated offline"),
 NavigationSection("action:disconnect","Disconnect APRS-IS / Stop practice","Menu","disconnect stop connection")
)

// Keep static schema text out of the per-keystroke path. Never index saved settings or secrets.
internal val receiveRadiusField=BeaconField("radiusKm","APRS-IS radius (km)","100",SettingKind.INTEGER)

internal fun searchFieldsFor(section:String):List<BeaconField> = when(section) {
 "action:ports" -> PortPreferences.fields+PortPreferences.global
 "Objects" -> BeaconPreferences.entityFields
 "Operating" -> OperatingPreferences.fields.filter {it.key.startsWith("operating.")}+receiveRadiusField
 "FullFeed" -> FeaturePreferences.fields.filter {it.key.startsWith("logging.full_feed_")}
 else -> (BeaconPreferences.fields+FeaturePreferences.fields+OperatingPreferences.fields+ServicePreferences.fields)
  .filter {it.key.substringBefore('.').equals(section,true) || section=="Beacon" && it.key.startsWith("odometer.")}
}

private val separators=Regex("[^\\p{L}\\p{N}]+")
private fun searchText(value:String)=value.lowercase().replace(separators," ").trim()

// Expand field vocabulary using whole words so, for example, "port" doesn't match "report".
private val relatedTerms=listOf(
 "latitude longitude coordinates lat lon lng location GPS",
 "symbol icon marker pictogram", "timestamp time date UTC clock",
 "interval period frequency cadence timer schedule", "maximum max limit cap ceiling",
 "minimum min threshold floor", "age freshness stale expiration expiry timeout",
 "speed velocity knots mph kph", "altitude elevation height",
 "course heading bearing direction", "distance range radius miles kilometers",
 "opacity alpha transparency transparent", "labels names callsigns captions",
 "overlap overlapping declutter collision", "precision ambiguity rounding privacy",
 "sound audible audio chime beep", "alerts notifications warnings",
 "retention cleanup purge expiration", "reconnect retry recovery restart",
 "adapter interface NIC network", "serial COM USB UART", "baud bitrate bps",
 "transmit TX send outgoing", "receive RX incoming", "path via hops digipeaters",
 "route routing output destination", "file filename filepath disk",
 "URL endpoint address host server", "password passcode credential login",
 "ack acknowledgment acknowledgement receipt", "duplicate dupe deduplication",
 "telemetry measurements sensors", "weather WX meteorological", "enabled enable disable toggle"
).map(::searchText).map {it.split(' ').toSet()}

private data class NavigationIndexEntry(val entry:NavigationSection,val text:String,val fieldNames:Set<String>)
private val ignoredSearchWords=setOf("", "my", "the", "where", "to", "set", "change", "edit")
private val navigationIndex by lazy {
 val entries=navigationActions+settingsSections.map {it.copy(id="settings:${it.id}",group="Settings")}+
  toolSections.map {it.copy(id="tools:${it.id}",group="Menu & tools")}
 entries.map { entry ->
  val fields=if(entry.id.startsWith("settings:") || entry.id=="action:ports") searchFieldsFor(entry.id.removePrefix("settings:")) else emptyList()
  val names=fields.flatMap {listOf(searchText(it.key),searchText(it.label))}.toSet()
  val fieldText=searchText(fields.joinToString(" ") {field->field.key+" "+field.label+" "+field.choices.joinToString(" ") {it+" "+settingChoiceLabel(field,it)}})
  val vocabulary=fieldText.split(' ').toSet()
  val synonyms=relatedTerms.filter {group->group.any(vocabulary::contains)}.flatten().distinct()
  NavigationIndexEntry(entry,searchText(entry.title+" "+entry.keywords)+" "+fieldText+" "+synonyms.joinToString(" "),names)
 }
}

internal fun navigationResults(query:String,ownCall:String=""):List<NavigationSection> {
 val words=searchText(query).split(' ').filterNot(ignoredSearchWords::contains)
 val phrase=words.joinToString(" ")
 val matches=navigationIndex.filter { item ->
  val text=if(item.entry.id=="action:connection") item.text+" "+searchText(ownCall) else item.text
  words.all {it in text}
 }
 return matches.sortedByDescending {item-> when {
  item.entry.id=="settings:FullFeed" && phrase in fullFeedAliases -> 3
  item.entry.id=="action:connection" && (phrase==searchText(ownCall) || phrase in listOf("call","callsign","call sign","passcode","pass code","password","ssid")) -> 3
  phrase==searchText(item.entry.title) -> 2
  phrase in item.fieldNames -> 2
  phrase.isNotEmpty() && phrase in searchText(item.entry.keywords) -> 1
  else -> 0
 }}.map {it.entry}
}

@Composable internal fun SectionNavigator(sections:List<NavigationSection>,selected:String,modifier:Modifier=Modifier,ownCall:String="",onNavigate:(String)->Unit={},onSelect:(String)->Unit) {
 var query by remember {mutableStateOf("")}
 Column(modifier.padding(end=14.dp)) {
  HelpField("Search all settings, menu items and tools, including your callsign and passcode.",query,{query=it},label={HelpText("Search settings & tools")},singleLine=true,modifier=Modifier.fillMaxWidth(),fill=true)
  val matches=if(query.isBlank()) sections else navigationResults(query,ownCall)
  ScrollableForm(Modifier.weight(1f).padding(top=8.dp)) {
   if(matches.isEmpty()) HelpText("No matching section. Try position, map or messages.",fontSize=12.sp)
   matches.groupBy {it.group}.forEach {(group,entries)->
    HelpText(group,Modifier.padding(top=12.dp,bottom=4.dp),fontSize=11.sp,color=MaterialTheme.colors.onSurface.copy(alpha=.6f))
    entries.forEach {entry->
     val active=entry.id==selected
     Surface(color=if(active)MaterialTheme.colors.primary.copy(alpha=.18f) else Color.Transparent,shape=RoundedCornerShape(6.dp)) {
      HelpText(entry.title,Modifier.fillMaxWidth().clickable {if(query.isBlank()) onSelect(entry.id) else onNavigate(entry.id)}.padding(horizontal=10.dp,vertical=11.dp),fontSize=13.sp,fontWeight=if(active)FontWeight.Bold else FontWeight.Normal,color=if(active)MaterialTheme.colors.primary else MaterialTheme.colors.onSurface,help=UiHelp.section(entry.title,entry.keywords))
     }
    }
   }
  }
 }
}
