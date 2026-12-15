// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import org.aprsfoundation.core.*
import java.util.Properties
import java.awt.geom.Rectangle2D
import kotlin.math.*

internal data class MapLabel(val station:AprsStation,val dx:Double,val dy:Double)

internal fun mapScreenPoint(latitude:Double,longitude:Double,centerLat:Double,centerLon:Double,
 zoom:Double,width:Double,height:Double):Pair<Double,Double> {
 val world=512.0*2.0.pow(zoom)
 fun mercator(lat:Double)=asinh(tan(Math.toRadians(lat.coerceIn(-85.05113,85.05113))))
 return width/2+(((longitude-centerLon+540)%360)-180)*world/360 to
  height/2+(mercator(centerLat)-mercator(latitude))*world/(2*PI)
}

/** Hit the actual label rectangles before testing the 18-pixel symbol radius. */
internal fun hitMapStation(stations:List<AprsStation>,labels:List<MapLabel>,x:Double,y:Double,
 centerLat:Double,centerLon:Double,zoom:Double,width:Double,height:Double,
 symbolPixels:Int=24,measure:(AprsStation)->Pair<Int,Int>):AprsStation? {
 if(width<=0 || height<=0 || x !in 0.0..width || y !in 0.0..height) return null
 fun point(s:AprsStation)=mapScreenPoint(s.latitude,s.longitude,centerLat,centerLon,zoom,width,height)
 for(label in labels) {
  val (px,py)=point(label.station);val (w,h)=measure(label.station)
  if(abs(x-px-label.dx)<=w/2.0+1 && abs(y-py-label.dy)<=h/2.0+1) return label.station
 }
 return stations.map {s->val (px,py)=point(s);s to hypot(x-px,y-py)}
  .minByOrNull {it.second}?.takeIf {it.second<=max(18.0,symbolPixels/2.0+6)}?.first
}

internal fun hitMapStations(stations:List<AprsStation>,labels:List<MapLabel>,x:Double,y:Double,
 centerLat:Double,centerLon:Double,zoom:Double,width:Double,height:Double,symbolPixels:Int=24,measure:(AprsStation)->Pair<Int,Int>):List<AprsStation> {
 val byCall=labels.groupBy {it.station.callsign}
 return stations.filter {
  hitMapStation(listOf(it),byCall[it.callsign].orEmpty(),x,y,centerLat,centerLon,zoom,width,height,symbolPixels,measure)!=null
 }.distinctBy {it.callsign}.sortedBy {it.callsign}
}

/** North-up Mercator layout, in the same logical pixels as the MapLibre camera. */
internal fun placeMapLabels(stations:List<AprsStation>,eligible:Set<String>,selected:String?,
 centerLat:Double,centerLon:Double,zoom:Double,width:Double,height:Double,limit:Int,
 symbolPixels:Int=24,measure:(AprsStation)->Pair<Int,Int>):List<MapLabel> {
 if(width<=0 || height<=0 || eligible.isEmpty()) return emptyList()
 val world=512.0*2.0.pow(zoom)
 fun mercator(lat:Double)=asinh(tan(Math.toRadians(lat.coerceIn(-85.05113,85.05113))))
 val centerY=mercator(centerLat)
 data class Point(val station:AprsStation,val x:Double,val y:Double)
 val points=stations.mapNotNull {s->
  val x=width/2+(((s.longitude-centerLon+540)%360)-180)*world/360
  val y=height/2+(centerY-mercator(s.latitude))*world/(2*PI)
  if(x in 0.0..width && y in 0.0..height) Point(s,x,y) else null
 }
 val occupied=points.mapTo(mutableListOf()){Rectangle2D.Double(it.x-symbolPixels/2.0,it.y-symbolPixels/2.0,symbolPixels.toDouble(),symbolPixels.toDouble())}
 val candidates=points.filter {it.station.callsign in eligible}.sortedWith(
  compareBy<Point>{it.station.callsign!=selected}.thenBy {hypot(it.x-width/2,it.y-height/2)}.thenBy {it.station.callsign})
 val placed=mutableListOf<MapLabel>()
 for(point in candidates){
  val (w,h)=measure(point.station)
  val horizontal=w/2.0+symbolPixels/2.0+3
  val vertical=h/2.0+symbolPixels/2.0+3
  for((dx,dy) in listOf(0.0 to vertical,0.0 to -vertical,horizontal to 0.0,-horizontal to 0.0)){
   val box=Rectangle2D.Double(point.x+dx-w/2.0-1,point.y+dy-h/2.0-1,w+2.0,h+2.0)
   if(box.minX<0 || box.maxX>width || box.minY<0 || box.maxY>height || occupied.any {it.intersects(box)}) continue
   occupied.add(box)
   placed.add(MapLabel(point.station,dx,dy))
   break
  }
  if(placed.size>=limit) break
 }
 return placed
}

internal fun stationLabel(s:AprsStation,p:Properties,weather:AprsWeather?):String {
 val nickname=TacticalPreferences.aliases(p)[s.callsign]
 val title=if(nickname.isNullOrBlank()) s.callsign else "$nickname (${s.callsign})"
 if(s.ambiguityDigits>0 && p.getProperty("tactical.label_ambiguity","false").toBoolean())return "$title\nApproximate (${s.ambiguityDigits}-digit ambiguity)"
 val details=AprsSpatial.details(s);val parts=mutableListOf<String>()
 val display=DisplayUnits.from(p)
 if(p.getProperty("tactical.label_speed").toBoolean())details.speedKnots?.let {parts.add(display.speed(it))}
 if(p.getProperty("tactical.label_altitude").toBoolean())details.altitudeMeters?.let {parts.add("${display.altitude(it)} MSL")}
 if(p.getProperty("tactical.label_weather").toBoolean()) weather?.takeIf {System.currentTimeMillis()-it.time in 0..p.getProperty("weather.label_age_minutes","30").toLong()*60000}?.temperatureC?.let {val units=WeatherDisplay.from(p);parts.add("${units.temperature(it)} ${units.temperatureUnit}")}
 return title+if(parts.isEmpty()) "" else "\n"+parts.joinToString(" · ")
}
