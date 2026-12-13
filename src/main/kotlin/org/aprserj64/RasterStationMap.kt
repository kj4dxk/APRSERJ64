// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import org.maplibre.compose.camera.CameraPosition
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.aprsfoundation.core.Tile
import org.aprsfoundation.core.AprsStation
import org.maplibre.compose.map.MapState
import org.maplibre.spatialk.geojson.Position
import java.net.URI
import javax.imageio.ImageIO
import kotlin.math.*

private fun rasterY(lat:Double)=(1-asinh(tan(Math.toRadians(lat.coerceIn(-85.05112878,85.05112878))))/PI)/2
private val tileReaders=Dispatchers.IO.limitedParallelism(4)

private fun DrawScope.drawAt(image:ImageBitmap,x:Double,y:Double,w:Double,h:Double){
    val ix=(x*density).roundToInt();val iy=(y*density).roundToInt()
    drawImage(image,dstOffset=IntOffset(ix,iy),dstSize=IntSize(max(1,((x+w)*density).roundToInt()-ix),max(1,((y+h)*density).roundToInt()-iy)))
}

@Composable internal fun StationMapForeground(camera:CameraPosition,stations:List<AprsStation>,labels:List<MapLabel>,symbols:Boolean,labelText:(AprsStation)->String, symbolPixels:Int=24) {
    Canvas(Modifier.fillMaxSize().clipToBounds()) { drawStationForeground(camera,stations,labels,symbols,symbolPixels,labelText) }
}

internal fun DrawScope.drawStationForeground(camera:CameraPosition,stations:List<AprsStation>,labels:List<MapLabel>,symbols:Boolean,symbolPixels:Int=24,labelText:(AprsStation)->String) {
    val width=size.width/density.toDouble()
    val height=size.height/density.toDouble()
    fun point(station:AprsStation):Offset {
        val (x,y)=mapScreenPoint(station.latitude,station.longitude,camera.center.latitude,camera.center.longitude,camera.zoom,width,height)
        return Offset(x.toFloat(),y.toFloat())
    }
    stations.forEach { station ->
        val p=point(station)
        if(p.x in -16f..width.toFloat()+16 && p.y in -16f..height.toFloat()+16) {
            if(symbols) drawAt(StationSymbols.bitmap(station.symbolTable,station.symbol,symbolPixels),p.x-symbolPixels/2.0,p.y-symbolPixels/2.0,symbolPixels.toDouble(),symbolPixels.toDouble())
            else drawCircle(Color(0xff008577),6*density,p*density)
        }
    }
    labels.forEach {(station,dx,dy)->
        val p=point(station)
        val image=StationSymbols.label(labelText(station))
        drawAt(image,p.x+dx-image.width/2.0,p.y+dy-image.height/2.0,image.width.toDouble(),image.height.toDouble())
    }
}

/** Draw each tile independently so a missing tile or native map surface cannot hide RF stations. */
@Composable internal fun RasterStationMap(state:MapState, template:String?, tileSize:Int, maxZoom:Int,
    stations:List<AprsStation>, labels:List<MapLabel>, symbols:Boolean, labelText:(AprsStation)->String, select:(String)->Unit,symbolPixels:Int=24) {
    val camera=state.cameraPosition
    val world=512.0*2.0.pow(camera.zoom)
    val center=camera.center
    val z=floor(log2(world/tileSize)).toInt().coerceIn(0,maxZoom.coerceIn(0,24))
    val count=1 shl z
    val span=world/count
    val density=LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width=maxWidth.value.toDouble()
        val height=maxHeight.value.toDouble()
        val left=(center.longitude+180)/360*world-width/2
        val top=rasterY(center.latitude)*world-height/2
        val images=remember(template,z){mutableStateMapOf<Tile,ImageBitmap>()}
        val failures=remember(template,z){mutableStateMapOf<Tile,String>()}
        val placements=buildList {
            for(y in max(0,floor(top/span).toInt())..min(count-1,floor((top+height)/span).toInt()))
                for(x in floor(left/span).toInt()..floor((left+width)/span).toInt())
                    add(Triple(Tile(z,Math.floorMod(x,count),y),x*span-left,y*span-top))
        }
        if(template!=null) for(tile in placements.map {it.first}.distinct()) key(template,tile) {
            DisposableEffect(tile){onDispose {images.remove(tile);failures.remove(tile)}}
            LaunchedEffect(tile){
                val url=template.replace("{z}",tile.z.toString()).replace("{x}",tile.x.toString()).replace("{y}",tile.y.toString())
                while(isActive) {
                    try {
                        images[tile]=withContext(tileReaders){
                            val conn=URI(url).toURL().openConnection().apply {connectTimeout=8000;readTimeout=18000}
                            conn.getInputStream().use {requireNotNull(ImageIO.read(it)){"Unreadable tile image"}.toComposeImageBitmap()}
                        }
                        failures.remove(tile)
                        break
                    } catch(e:java.io.IOException){failures[tile]=e.message.orEmpty()}
                    catch(e:IllegalArgumentException){failures[tile]=e.message.orEmpty()}
                    delay(15000)
                }
            }
        }
        Canvas(Modifier.fillMaxSize().pointerInput(state,density){
            detectDragGestures {change,delta->
                change.consume()
                val c=state.cameraPosition
                val w=512.0*2.0.pow(c.zoom)
                val lon=((c.center.longitude-delta.x/density/w*360+540)%360+360)%360-180
                val y=(rasterY(c.center.latitude)-delta.y/density/w).coerceIn(0.0,1.0)
                state.setCameraPosition(c.copy(center=Position(lon,Math.toDegrees(atan(sinh(PI*(1-2*y)))))))
            }
        }.pointerInput(stations,labels,density){detectTapGestures {tap->
            hitMapStation(stations,labels,tap.x/density.toDouble(),tap.y/density.toDouble(),
                center.latitude,center.longitude,camera.zoom,width,height,symbolPixels) {
                StationSymbols.label(labelText(it)).let {image->image.width to image.height}
            }?.let {select(it.callsign)}
        }}.pointerInput(state,maxZoom){
            awaitPointerEventScope {
                while(true){
                    val event=awaitPointerEvent()
                    if(event.type==PointerEventType.Scroll){
                        val change=event.changes.first();val c=state.cameraPosition
                        val zoom=(c.zoom-change.scrollDelta.y).coerceIn(0.0,maxZoom.toDouble())
                        val center=cursorZoomCenter(c.center,c.zoom,zoom,(change.position.x-size.width/2)/density.toDouble(),(change.position.y-size.height/2)/density.toDouble())
                        state.setCameraPosition(c.copy(center=center,zoom=zoom))
                        change.consume()
                    }
                }
            }
        }) {
            placements.forEach {(tile,x,y)->images[tile]?.let {drawAt(it,x,y,span,span)}}
        }
        StationMapForeground(camera,stations,labels,symbols,labelText,symbolPixels)
        if(failures.isNotEmpty() && images.isEmpty()) HelpText("Map tiles unavailable · "+failures.values.first().substringBefore(" for URL"),Modifier.align(Alignment.BottomStart))
    }
}
