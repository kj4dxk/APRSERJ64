// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Properties
import kotlin.math.*
import org.aprsfoundation.core.*
import org.maplibre.compose.camera.CameraPosition

internal fun locationReadout(lat:Double,lon:Double):String = "%.5f, %.5f · %s".format(java.util.Locale.US,lat,lon,
 BeaconPackets.grid(AprsFix(lat,((lon+180)%360+360)%360-180,0)))

internal fun gridSpacing(zoom:Double)=when {zoom>=12->1.0/12 to 1.0/24;zoom>=7->2.0 to 1.0;else->20.0 to 10.0}

internal fun readoutPosition(p:Properties,position:BeaconPosition?,now:Long):AprsFix? =
 position?.takeIf {it.current}?.fix ?: if(p.getProperty("position.source")=="fixed")runCatching {
  AprsFix(p.getProperty("position.latitude").toDouble(),p.getProperty("position.longitude").toDouble(),now)
 }.getOrNull() else null

@Composable internal fun MapReadout(camera:CameraPosition,p:Properties,position:BeaconPosition?,now:Long) {
 val color=MaterialTheme.colors.primary
 BoxWithConstraints(Modifier.fillMaxSize()) {
  val width=maxWidth.value.toDouble();val height=maxHeight.value.toDouble()
  if(p.getProperty("display.crosshairs","true").toBoolean() || p.getProperty("display.grid_lines","false").toBoolean()) Canvas(Modifier.fillMaxSize()) {
   if(p.getProperty("display.grid_lines","false").toBoolean()) {
    val (lonStep,latStep)=gridSpacing(camera.zoom)
    val lonRadius=width/(512.0*2.0.pow(camera.zoom))*180
    val start=floor((camera.center.longitude-lonRadius)/lonStep).toInt()
    val stop=ceil((camera.center.longitude+lonRadius)/lonStep).toInt().coerceAtMost(start+200)
    for(index in start..stop) {
     val lon=((index*lonStep+180)%360+360)%360-180
     val x=mapScreenPoint(camera.center.latitude,lon,camera.center.latitude,camera.center.longitude,camera.zoom,width,height).first
     if(x in 0.0..width)drawLine(color.copy(alpha=.5f),Offset((x/width*size.width).toFloat(),0f),Offset((x/width*size.width).toFloat(),size.height),1.dp.toPx())
    }
    val bottom=offsetPosition(camera.center,camera.zoom,0.0,height/2).latitude
    val top=offsetPosition(camera.center,camera.zoom,0.0,-height/2).latitude
    val first=floor(bottom/latStep).toInt();val last=ceil(top/latStep).toInt().coerceAtMost(first+200)
    for(index in first..last) {
     val y=mapScreenPoint(index*latStep,camera.center.longitude,camera.center.latitude,camera.center.longitude,camera.zoom,width,height).second
     if(y in 0.0..height)drawLine(color.copy(alpha=.5f),Offset(0f,(y/height*size.height).toFloat()),Offset(size.width,(y/height*size.height).toFloat()),1.dp.toPx())
    }
   }
   if(p.getProperty("display.crosshairs","true").toBoolean()) {
    val c=center;val r=12.dp.toPx()
    for((a,b) in listOf(Offset(c.x-r,c.y) to Offset(c.x+r,c.y),Offset(c.x,c.y-r) to Offset(c.x,c.y+r))) {
     drawLine(Color.Black,a,b,4.dp.toPx());drawLine(Color.White,a,b,2.dp.toPx())
    }
   }
  }
  Column(Modifier.align(Alignment.BottomStart).padding(4.dp).background(MaterialTheme.colors.surface.copy(alpha=.94f)).padding(5.dp)) {
   if(p.getProperty("display.map_position","true").toBoolean()) HelpText("Center: "+locationReadout(camera.center.latitude,camera.center.longitude))
   if(p.getProperty("display.utc_grid","true").toBoolean()) {
    val utc=DateTimeFormatter.ofPattern("HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(now))
    val fix=readoutPosition(p,position,now)
    HelpText(utc+" · "+if(fix==null) "Waiting for current position" else {
     (if(p.getProperty("position.source")=="fixed")"Station " else "GPS ")+BeaconPackets.grid(fix)
    })
   }
  }
 }
}
