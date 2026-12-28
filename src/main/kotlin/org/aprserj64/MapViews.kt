// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import org.maplibre.compose.desktop.*
import org.maplibre.compose.camera.CameraPosition
import kotlinx.serialization.json.*
import org.aprsfoundation.core.*
import java.util.Properties
import kotlin.math.*

internal fun mapSettings(model:AppModel,values:Properties=model.settings)=Properties().apply {
 putAll(values)
 if(getProperty("offline.enabled").toBoolean()) {
  setProperty("map.tile_url",model.offline.template());setProperty("map.online_enabled","true")
  setProperty("map.overlay_enabled","false");setProperty("map.underlay_enabled","false")
 } else if(getProperty("weather.radar_enabled").toBoolean()) {
  setProperty("map.overlay_enabled","true");setProperty("map.overlay_url",getProperty("weather.radar_url"));setProperty("map.overlay_opacity",getProperty("weather.radar_opacity"))
 }
 if(!getProperty("offline.enabled").toBoolean()) {
  val routeViaApp=getProperty(NetworkResource.MAP_TILES.key)!=SYSTEM_ADAPTER
  for(key in listOf("map.tile_url","map.overlay_url","map.underlay_url")) {
   val standard=getProperty(key)?.takeIf {it.isNotBlank()} ?: continue
   if(routeViaApp) setProperty(key,model.offline.onlineTemplate(standard))
  }
 }
}
internal fun mapConfigurationKey(model:AppModel,values:Properties=model.settings)=mapSettings(model,values).let {p->
 p.stringPropertyNames().filter {
  (it.startsWith("map.") && it!=ServicePreferences.TILE_RESOLUTION_KEY && it!="map.basic_renderer" && !it.startsWith("map.home_") && !it.startsWith("map.last_")) || it in setOf("latitude","longitude",NetworkResource.MAP_TILES.key)
 }.associateWith {p.getProperty(it)}
}
internal fun trailJson(points:List<AprsFix>,maximumGapKm:Int):String {
 val segments=mutableListOf<MutableList<AprsFix>>()
 for(point in points) {
  val previous=segments.lastOrNull()?.lastOrNull()
  if(previous==null || abs(previous.longitude-point.longitude)>180 ||
      (maximumGapKm>0 && AdaptiveBeaconPolicy.distance(previous,point)>maximumGapKm*1000.0)) {
   segments.add(mutableListOf())
  }
  segments.last().add(point)
 }
 return buildJsonObject {put("type","FeatureCollection");putJsonArray("features") {segments.filter {it.size>1}.forEach {segment->addJsonObject {
  put("type","Feature");putJsonObject("properties"){};putJsonObject("geometry"){put("type","LineString");putJsonArray("coordinates"){segment.forEach {p->addJsonArray {add(p.longitude);add(p.latitude)}}}}
 }}}}.toString()
}
internal fun navigationSummary(model:AppModel,station:AprsStation):String {
 val own=model.beaconState.value.position?.fix ?: AprsFix(model.settings.getProperty("position.latitude").toDouble(),model.settings.getProperty("position.longitude").toDouble(),0)
 val destination=AprsFix(station.latitude,station.longitude,0)
 val lat1=own.latitude*PI/180;val lat2=destination.latitude*PI/180;val lon=(destination.longitude-own.longitude)*PI/180
 val bearing=(atan2(sin(lon)*cos(lat2),cos(lat1)*sin(lat2)-sin(lat1)*cos(lat2)*cos(lon))*180/PI+360)%360
 val distance=DisplayUnits.from(model.settings).distance(AdaptiveBeaconPolicy.distance(own,destination))
 return "%s · %s · %.0f° from your position".format(station.callsign,distance,bearing)
}
@Composable fun TrackingWindow(model:AppModel,call:String,stationMenu:(String)->List<androidx.compose.foundation.ContextMenuItem> = {emptyList()},dismiss:()->Unit) {
 val revision by model.settingsRevision.collectAsState()
 val dock=remember {org.aprserjui.DockState<String>()}
 var location by dock.flag("Location")
 var sources by dock.flag("Sources")
 var details by dock.flag("Details")
 var detail by remember {mutableStateOf("" to "")}
 var camera by remember {mutableStateOf<CameraPosition?>(null)}
 var request by remember {mutableStateOf<StationMapRequest?>(null)}
 val draft=remember {LocationSearchDraft()}
 val sourceDraft=remember {MapSourceDraft()}
 var editing by remember {mutableStateOf(false)}
 val preferences=remember(call,revision) {ViewOverrides.settings(model,call)}
 val age=preferences.getProperty("display.maximum_age_minutes").toLong()
 val stations by remember(model,age){model.stationsForAge(age)}.collectAsState(emptyList())
 var source by remember {mutableStateOf(preferences.getProperty("map.tile_url"))}
 var zoom by remember {mutableStateOf(preferences.getProperty("map.initial_zoom"))}
 var search by remember {mutableStateOf(preferences.getProperty("display.search"))}
 var trails by remember {mutableStateOf(preferences.getProperty("display.trails").toBoolean())}
 var prediction by remember {mutableStateOf(preferences.getProperty("tactical.dead_reckoning").toBoolean())}
 var error by remember {mutableStateOf("")}
 Window(icon=AppIcon.window,onCloseRequest=dismiss,title=call,state=rememberWindowState(width=900.dp,height=700.dp)) {
  ApplicationTheme(model) {androidx.compose.material.Surface {Column(Modifier.fillMaxSize()) {
   Row {HelpTextButton(UiHelp.action("View settings"),onClick={editing=!editing}){HelpText("View settings")};HelpText(call,Modifier.padding(12.dp))}
   if(stations.none {it.callsign==call}) HelpText("Waiting for a position from "+call)
   if(editing) {
    HelpField(UiHelp.field("Map tile URL"),source,{source=it},label={HelpText("Map tile URL")},modifier=Modifier.fillMaxWidth(),fill=true)
    Row {HelpField(UiHelp.field("Initial zoom"),zoom,{zoom=it},Modifier.weight(1f),label={HelpText("Initial zoom")},fill=true);HelpField(UiHelp.field("Station search"),search,{search=it},Modifier.weight(1f),label={HelpText("Station search")},fill=true)}
    Row {HelpCheckbox(UiHelp.action("Trails"),trails,{trails=it});HelpText("Trails");HelpCheckbox(UiHelp.action("Dead reckoning"),prediction,{prediction=it});HelpText("Dead reckoning")}
    HelpTextButton(UiHelp.action("Save this view"),onClick={runCatching {
     val next=Properties().apply {putAll(preferences);setProperty("map.tile_url",source);setProperty("map.initial_zoom",zoom);setProperty("display.search",search);setProperty("display.trails",trails.toString());setProperty("tactical.dead_reckoning",prediction.toString())}
     ServicePreferences.validate(next)
     val encoded=call+"|"+ViewOverrides.keys.joinToString("|"){"$it=${next.getProperty(it)}"};ViewOverrides.parse(encoded)
     val entries=names(model.settings.getProperty("multitrack.views")).filterNot {it.substringBefore('|')==call}+encoded
     check(model.updateFeature("multitrack.views",encodedNames(entries)));editing=false;error=""
    }.onFailure {error=it.message?:"Check view settings"}}){HelpText("Save this view")}
    if(error.isNotEmpty())HelpText(error,color=MaterialTheme.colors.error)
   }
   DesktopMapHost(window) {
    val symbols=remember(model.settingsRevision.collectAsState().value) {MapSymbols.decode(model.settings.getProperty(MapSymbols.key))}
    val visible=stations.filter {it.callsign==call || MapSymbols.allows(symbols,it) && it.callsign.contains(preferences.getProperty("display.search"),true) && stationKind(it,preferences.getProperty("display.kind"),model.views.stations.value,model.archive.objects.value)}
    Row(Modifier.weight(1f).fillMaxWidth()) {
     key(mapConfigurationKey(model,preferences)) {MapPanel(visible,call,model,null,Modifier.weight(1f).fillMaxHeight(),forceFollow=true,viewSettings=preferences,stationMenu=stationMenu,request=request,onCamera={camera=it},openLocation={location=true},onDetail={title,text->detail=title to text;details=true},openSources={sources=!sources}) {}}
     if(sources) MapSourceManager(model,Modifier.width(350.dp).fillMaxHeight(),sourceDraft){sources=false}
     if(location) LocationSearchPanel(model,Modifier.width(350.dp).fillMaxHeight(),draft,{camera?.center?.let {MapLocation(it.latitude,it.longitude)}},{point->request=StationMapRequest("","coordinates",(request?.id?:0)+1,point)}){location=false}
     if(details) MapDetailPanel(detail,Modifier.width(350.dp).fillMaxHeight()){details=false}
    }
   }
  }}}
 }
}
