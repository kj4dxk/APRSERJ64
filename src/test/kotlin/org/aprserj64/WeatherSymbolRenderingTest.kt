// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.ui.graphics.toPixelMap
import org.aprsfoundation.core.AprsProtocol
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.aprsfoundation.core.AprsStation
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.spatialk.geojson.Position
import kotlin.test.*

class WeatherSymbolRenderingTest {
    @Test fun weatherAndEarthquakePacketsKeepTheirDistinctSymbols() {
        val weather=requireNotNull(AprsProtocol.parse("WXTEST>APRS:!2832.20N/08114.58W_180/005g010t034r000p000P000h50b10132",1))
        val quake=requireNotNull(AprsProtocol.parse("QUAKE>APRS:!2832.20N\\08114.58WQEarthquake",1))
        val overlaid=requireNotNull(AprsProtocol.parse("WXTEST>APRS:!2832.20N208114.58W_Weather",1))
        assertEquals('/' to '_',weather.symbolTable to weather.symbol)
        assertEquals('\\' to 'Q',quake.symbolTable to quake.symbol)
        assertEquals('2' to '_',overlaid.symbolTable to overlaid.symbol)
    }

    @Test fun weatherIconShowsTwoLegibleLettersAtMapSizes() {
        for(size in listOf(24,32,48)) {
            val pixels=StationSymbols.bitmap('/','_',size).toPixelMap()
            val white=mutableSetOf<Pair<Int,Int>>()
            var blue=0
            for(y in 0 until size)for(x in 0 until size) {
                val p=pixels[x,y]
                if(p.alpha>.7f && p.red>.8f && p.green>.8f && p.blue>.8f)white.add(x to y)
                if(p.alpha>.7f && p.blue>.5f && p.red<.2f && p.green<.2f)blue++
            }
            assertTrue(blue>size*size/4,"Weather should retain its blue background at $size px")
            val letters=mutableListOf<Set<Pair<Int,Int>>>()
            while(white.isNotEmpty()) {
                val component=mutableSetOf<Pair<Int,Int>>()
                val pending=ArrayDeque<Pair<Int,Int>>();pending.add(white.first())
                while(pending.isNotEmpty()) {
                    val p=pending.removeFirst()
                    if(!white.remove(p))continue
                    component.add(p)
                    for(dx in -1..1)for(dy in -1..1)pending.add((p.first+dx) to (p.second+dy))
                }
                if(component.size>=4)letters.add(component)
            }
            assertEquals(2,letters.size,"Weather must show separate W and X letters, not one waveform, at $size px")
            val ordered=letters.sortedBy {letter->letter.minOf {it.first}}
            assertTrue(ordered[0].maxOf {it.first}<ordered[1].minOf {it.first},"WX letters must remain separate")
            assertTrue(ordered.all {letter->letter.maxOf {it.second}-letter.minOf {it.second}>=size/4},"Both letters must be readable")
            val alternate=StationSymbols.bitmap('\\','Q',size).toPixelMap()
            assertNotEquals(pixels[size/2,size/3],alternate[size/2,size/3],"Earthquake artwork must stay distinct")
        }
    }

    @Test fun basicAndFullMapForegroundKeepWeatherOverlayAndQuakeDistinct() {
        val camera = CameraPosition(center=Position(0.0,0.0),zoom=12.0)
        val symbols = listOf('/' to '_', '2' to '_', '\\' to 'Q')
        val stations = symbols.mapIndexed { i, (table, symbol) ->
            val lon = offsetPosition(camera.center,camera.zoom,(i-1)*64.0,0.0).longitude
            AprsStation("TEST-$i",0.0,lon,table,symbol,"",1)
        }
        for (size in listOf(24,32,48)) {
            val frame = ImageBitmap(192,64)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(frame), Size(192f,64f)) {
                drawStationForeground(camera,stations,emptyList(),true,size) { it.callsign }
            }
            val pixels = frame.toPixelMap()
            val images = stations.mapIndexed { i, station ->
                val expected = StationSymbols.bitmap(station.symbolTable,station.symbol,size).toPixelMap()
                List(size*size) { n ->
                    val x=n%size
                    val y=n/size
                    val pixel=pixels[32+64*i-size/2+x,32-size/2+y].toArgb()
                    assertEquals(expected[x,y].toArgb(),pixel,station.callsign)
                    pixel
                }
            }
            assertEquals(3,images.distinct().size)
        }
    }
}
