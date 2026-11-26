// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.camera.CameraUpdate
import org.maplibre.compose.desktop.*
import org.maplibre.compose.interaction.MapInteractions
import org.maplibre.compose.map.*
import org.maplibre.compose.style.BaseStyle
import org.maplibre.spatialk.geojson.Position
import java.util.Properties
import kotlin.math.*

private const val frameFraction=0.76f
private const val earthRadiusMiles=3958.7613
private enum class AreaPreset(val label:String,val miles:Double){
    FRAME("Custom map frame",0.0),
    REGIONAL("200 mile radius of current map center, all but two tightest zoom levels",200.0),
    LOCAL("5 mile radius of current map center, neighborhood detail",5.0)
}
private fun normalizedLongitude(degrees:Double)=((degrees+180)%360+360)%360-180
private fun rowLatitude(y:Int,n:Int)=atan(sinh(PI*(1-2.0*y/n)))

/** Widest longitude extent of the spherical cap inside each Mercator tile row. */
internal fun radiusTiles(lat:Double,lon:Double,miles:Double,low:Int,high:Int):List<TileBand>{
    val phi=Math.toRadians(lat)
    val arc=miles/earthRadiusMiles
    val north=(lat+Math.toDegrees(arc)).coerceAtMost(85.05113)
    val south=(lat-Math.toDegrees(arc)).coerceAtLeast(-85.05113)
    val widest=asin((sin(phi)/cos(arc)).coerceIn(-1.0,1.0))
    val rows=TilePlan.bands(south,0.0,north,0.0,low,high)
    return buildList {
        for(b in rows){
            val n=1 shl b.z
            for(y in b.y){
                val rowSouth=rowLatitude(y+1,n)
                val rowNorth=rowLatitude(y,n)
                val latitude=widest.coerceIn(rowSouth,rowNorth)
                val extent=acos(((cos(arc)-sin(phi)*sin(latitude))/(cos(phi)*cos(latitude))).coerceIn(-1.0,1.0))
                val degrees=Math.toDegrees(extent)
                val west=if(extent==PI) -180.0 else normalizedLongitude(lon-degrees)
                val east=if(extent==PI) 180.0 else normalizedLongitude(lon+degrees)
                val middle=Math.toDegrees((rowSouth+rowNorth)/2)
                addAll(TilePlan.bands(middle,west,middle,east,b.z,b.z))
            }
        }
    }
}

internal fun framedTiles(lat:Double,lon:Double,zoom:Double,width:Double,height:Double,low:Int,high:Int):List<TileBand>{
    val world=512*2.0.pow(zoom)
    val y=asinh(tan(Math.toRadians(lat.coerceIn(-85.05113,85.05113))))
    fun latitude(delta:Double)=Math.toDegrees(atan(sinh(y+delta*PI/world))).coerceIn(-85.05113,85.05113)
    fun longitude(value:Double)=((value+180)%360+360)%360-180
    val span=width*180/world
    val west=if(width>=world) -180.0 else longitude(lon-span)
    val east=if(width>=world) 180.0 else longitude(lon+span)
    return TilePlan.bands(latitude(-height),west,latitude(height),east,low,high)
}

internal data class DownloadEstimate(val total:Long,val saved:Long,val bytes:Long)
internal fun estimateDownload(bands:List<TileBand>,saved:Map<Tile,Long>,samples:Map<Int,Long>):DownloadEstimate {
    val byZoom=bands.groupBy {it.z}
    val counts=LongArray(19)
    val sizes=LongArray(19)
    val available=LongArray(19)
    for((tile,bytes) in saved){
        if(tile.z !in counts.indices) continue
        counts[tile.z]++
        sizes[tile.z]+=bytes
        val ranges=byZoom[tile.z] ?: continue
        // Radius plans have one or two longitude ranges per row, ordered north to south.
        var i=ranges.binarySearch {band->when {
            tile.y<band.y.first->1
            tile.y>band.y.last->-1
            else->0
        }}
        if(i>=0){
            while(i>0 && tile.y in ranges[i-1].y) i--
            while(i<ranges.size && tile.y in ranges[i].y){
                if(tile.x in ranges[i].x){available[tile.z]++;break}
                i++
            }
        }
    }
    val typical=if(counts.sum()>0) sizes.sum()/counts.sum() else if(samples.isNotEmpty()) samples.values.average().toLong() else 20L*1024
    val bytes=byZoom.entries.sumOf {(z,ranges)->
        val perTile=if(counts[z]>0) sizes[z]/counts[z] else samples[z] ?: typical
        (ranges.sumOf {it.count}-available[z])*perTile
    }
    return DownloadEstimate(bands.sumOf {it.count},available.sum(),bytes)
}

private fun sizeText(bytes:Long):String=when {
    bytes>=1L shl 30 -> "%.1f GiB".format(bytes/1073741824.0)
    bytes>=1L shl 20 -> "%.1f MiB".format(bytes/1048576.0)
    else -> "%.0f KiB".format(bytes/1024.0)
}

@OptIn(ExperimentalMaterialApi::class,org.maplibre.compose.util.ExperimentalMaplibreComposeApi::class)
@Composable internal fun OfflineAreaChooser(model:AppModel,initial:CameraPosition?,openSettings:()->Unit,openLimits:()->Unit,close:()->Unit){
    val revision by model.settingsRevision.collectAsState()
    val p=remember(revision){Properties().apply {putAll(model.settings)}}
    val source=p.getProperty("map.tile_url")
    val min=p.getProperty("map.minimum_zoom").toInt().coerceIn(0,18)
    val max=p.getProperty("map.maximum_zoom").toInt().coerceIn(min,18)
    var levels by remember(min,max){mutableStateOf(10.coerceIn(min,max).toFloat()..13.coerceIn(min,max).toFloat())}
    var preset by remember {mutableStateOf(AreaPreset.FRAME)}
    val running by model.offline.running.collectAsState()
    val status by model.offline.status.collectAsState()
    val observed by model.offline.previewSizes.collectAsState()
    val preview=if(observed.first==source) observed.second else emptyMap()
    val saved by key(source){produceState<Map<Tile,Long>?>(null,running){
        value=withContext(Dispatchers.IO){model.offline.savedTileSizes(source)}
    }}
    val style=remember(revision){
        val settings=mapSettings(model,p).apply {
            if(!p.getProperty("offline.enabled").toBoolean()) setProperty("map.tile_url",model.offline.onlineTemplate(source))
            setProperty("map.overlay_enabled","false");setProperty("map.underlay_enabled","false")
        }
        BaseStyle.Json(ServicePreferences.style(settings))
    }
    val scope=rememberCoroutineScope()
    val bounds=remember {windowBounds(940,740)}
    Window(icon=AppIcon.window,title="Choose offline map area",onCloseRequest=close,state=rememberWindowState(
        position=bounds.composePosition,width=bounds.width.dp,height=bounds.height.dp)){
        MaterialTheme(colors=applicationColors(model)){Surface {Column(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            ProvideMapPresentationHost(host=rememberAwtComposeMapPresentationHost(window)){
                val state=rememberMapState(baseStyle=style,initialCameraPosition=initial ?: CameraPosition(
                    center=Position(p.getProperty("longitude").toDouble(),p.getProperty("latitude").toDouble()),
                    zoom=p.getProperty("map.initial_zoom").toDouble())){}
                var frame by remember {mutableStateOf(0.0 to 0.0)}
                ChoiceMenu("Download preset",preset.name,AreaPreset.entries.map {it.name to it.label}){
                    preset=AreaPreset.valueOf(it)
                    levels=when(preset){
                        AreaPreset.REGIONAL->min.toFloat()..(max-2).coerceAtLeast(min).toFloat()
                        AreaPreset.LOCAL->10.coerceIn(min,max).toFloat()..15.coerceIn(min,max).toFloat()
                        AreaPreset.FRAME->levels
                    }
                    if(preset.miles>0 && frame.first>0 && frame.second>0){
                        val center=state.cameraPosition.center
                        val span=4*PI*earthRadiusMiles*cos(Math.toRadians(center.latitude)).coerceAtLeast(0.01)
                        val fit=log2(kotlin.math.min(frame.first,frame.second)*span/(4*preset.miles*512))
                        scope.launch {state.animateCamera(CameraUpdate(zoom=fit.coerceIn(0.0,18.0)))}
                    }
                }
                HelpText(if(preset==AreaPreset.FRAME) "Pan and zoom to fit the area inside the frame." else "Pan to move the center of the ${preset.miles.toInt()}-mile download radius.")
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()){
                    val w=maxWidth.value*frameFraction;val h=maxHeight.value*frameFraction
                    SideEffect {frame=w.toDouble() to h.toDouble()}
                    MaplibreMap(state=state,interactions=MapInteractions {camera {rotate {enabled=false};pitch {enabled=false}}},
                        cameraConstraints=CameraConstraints {maxPitch=0.0},overlay={})
                    Canvas(Modifier.fillMaxSize()){
                        if(preset!=AreaPreset.FRAME){
                            val camera=state.cameraPosition
                            val phi=Math.toRadians(camera.center.latitude)
                            val arc=preset.miles/earthRadiusMiles
                            val world=(512*2.0.pow(camera.zoom)).dp.toPx()
                            val originY=asinh(tan(phi))
                            var previous:Offset?=null
                            for(segment in 0..180){
                                val angle=segment*PI/90
                                val lat=asin((sin(phi)*cos(arc)+cos(phi)*sin(arc)*cos(angle)).coerceIn(-1.0,1.0))
                                val dx=atan2(sin(angle)*sin(arc)*cos(phi),cos(arc)-sin(phi)*sin(lat))
                                val dy=originY-asinh(tan(lat.coerceIn(-1.48442223,1.48442223)))
                                val point=center+Offset((world*dx/(2*PI)).toFloat(),(world*dy/(2*PI)).toFloat())
                                previous?.let {if(abs(it.x-point.x)<world/2){
                                    drawLine(Color.Black,it,point,5.dp.toPx());drawLine(Color.White,it,point,2.dp.toPx())
                                }}
                                previous=point
                            }
                            drawCircle(Color.White,4.dp.toPx(),center)
                            return@Canvas
                        }
                        val fw=size.width*frameFraction;val fh=size.height*frameFraction
                        val x=(size.width-fw)/2;val y=(size.height-fh)/2
                        val shade=Color.Black.copy(alpha=0.45f)
                        drawRect(shade,size=Size(size.width,y));drawRect(shade,Offset(0f,y+fh),Size(size.width,y))
                        drawRect(shade,Offset(0f,y),Size(x,fh));drawRect(shade,Offset(x+fw,y),Size(x,fh))
                        drawRect(Color.White,Offset(x,y),Size(fw,fh),style=Stroke(3.dp.toPx()))
                    }
                    Row(Modifier.align(Alignment.TopStart).background(MaterialTheme.colors.surface)){
                        ActionIcon(AppIcons.Add,"Zoom in"){scope.launch {state.animateCamera(CameraUpdate(zoom=(state.cameraPosition.zoom+1).coerceAtMost(18.0)))}}
                        ActionIcon(AppIcons.Remove,"Zoom out"){scope.launch {state.animateCamera(CameraUpdate(zoom=(state.cameraPosition.zoom-1).coerceAtLeast(0.0)))}}
                    }
                    HelpText(p.getProperty("map.attribution"),Modifier.align(Alignment.BottomEnd).background(MaterialTheme.colors.surface).padding(3.dp))
                }
                val low=levels.start.roundToInt();val high=levels.endInclusive.roundToInt()
                HelpText("Download zoom levels  $low – $high")
                if(max>min) RangeSlider(value=levels,onValueChange={levels=it.start.roundToInt().toFloat()..it.endInclusive.roundToInt().toFloat()},
                    valueRange=min.toFloat()..max.toFloat(),steps=max-min-1)
                val camera=state.cameraPosition
                val bands=remember(camera,frame,low,high,preset){
                    if(preset==AreaPreset.FRAME) framedTiles(camera.center.latitude,camera.center.longitude,camera.zoom,frame.first,frame.second,low,high)
                    else radiusTiles(camera.center.latitude,camera.center.longitude,preset.miles,low,high)
                }
                val estimate=remember(bands,saved,preview){estimateDownload(bands,saved.orEmpty(),preview)}
                val limits=OfflineDownloadLimits.forStation(model.settings::getProperty)
                val limit=limits.tiles
                HelpText("Estimated download  "+sizeText(estimate.bytes)+"   ·   "+estimate.total+" tiles   ·   "+estimate.saved+" already downloaded")
                if(estimate.total>limit) HelpText("Selection exceeds the $limit tile limit. Reduce the area or zoom range, or change download limits.",color=MaterialTheme.colors.error)
                else if(saved==null) HelpText("Reading downloaded tiles…")
                else if(saved!!.isEmpty() && preview.isEmpty()) HelpText("Initial estimate uses 20 KiB per tile until provider samples are available.")
                if(estimate.bytes>limits.bytes)
                    HelpText("Estimated transfer exceeds the configured offline storage budget.",color=MaterialTheme.colors.error)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    HelpButton("Download the framed area",enabled=frame.first>0 && saved!=null && !running && estimate.total<=limit && estimate.total>estimate.saved,
                        onClick={model.offline.downloadArea(bands,camera.center.latitude,normalizedLongitude(camera.center.longitude))}){HelpText("Download area")}
                    if(running) HelpTextButton("Keep completed tiles and stop downloading",onClick=model.offline::cancel){HelpText("Cancel download")}
                    if(running || status!="Choose an area to download") HelpText(status)
                }
                Row {
                    HelpTextButton("Enter coordinates or select offline-only mode",onClick=openSettings){HelpText("Coordinates and offline settings…")}
                    if(limit==Long.MAX_VALUE) HelpText("No application download limit for this station")
                    else HelpTextButton("Set the maximum tiles and storage budget",onClick=openLimits){HelpText("Download limits…")}
                }
            }
        }}}
    }
}
