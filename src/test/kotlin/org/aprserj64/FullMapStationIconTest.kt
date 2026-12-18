package org.aprserj64

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.aprsfoundation.core.AprsStation
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.map.createMapRuntime
import java.nio.file.Files
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.GeoJsonSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.spatialk.geojson.Position
import kotlin.test.*

class FullMapStationIconTest {
    @Test fun snapshotForegroundKeepsEverySymbolAcrossFeedRefreshes() {
        val camera = CameraPosition(center=Position(0.0,0.0),zoom=12.0)
        val home = AprsStation("HOME",0.0,0.0,'/','-',"",1)
        fun atOffset(call:String,table:Char,symbol:Char,dx:Int) = home.copy(
            callsign=call,symbolTable=table,symbol=symbol,longitude=offsetPosition(camera.center,camera.zoom,dx.toDouble(),0.0).longitude)
        val digi=atOffset("DIGI",'D','z',-48)
        val repeater=atOffset("REPEATER",'S','#',48)
        val storm=atOffset("STORM",'\\','t',96)
        val stations=listOf(home,digi,repeater,storm)
        for (order in listOf(stations,stations.reversed(),listOf(storm,digi,home,repeater))) {
            val frame=androidx.compose.ui.graphics.ImageBitmap(256,128)
            androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
                androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr,
                androidx.compose.ui.graphics.Canvas(frame), androidx.compose.ui.geometry.Size(256f,128f)
            ) { drawStationForeground(camera,order,emptyList(),true) { it.callsign } }
            val pixels=frame.toPixelMap()
            for ((station,x) in stations.zip(listOf(128,80,176,224))) {
                val expected=StationSymbols.bitmap(station.symbolTable,station.symbol).toPixelMap()
                for (y in 0 until 24) for (dx in 0 until 24) {
                    assertEquals(expected[dx,y].toArgb(),pixels[x-12+dx,52+y].toArgb(),station.callsign)
                }
            }
        }
    }

    @Test fun stationKeepsItsIconWhenTheFeedChangesOrder() = runBlocking {
        // The independent foreground pixel test above still runs without a GPU.
        // Keep native integration enabled on developer machines with Vulkan.
        org.junit.Assume.assumeTrue("A Vulkan-capable graphics adapter is required",
            System.getenv("APRSERJ64_TEST_VULKAN") != "0")
        val home = AprsStation("HOME",0.0,0.0,'/','-',"",1)
        val storm = home.copy(callsign="STORM",longitude=0.02,symbolTable='\\',symbol='t')
        val points = mutableStateOf(listOf(home))
        val directory=Files.createTempDirectory("aprs-full-map-test")
        val runtime = createMapRuntime { cacheFile=kotlinx.io.files.Path(directory.resolve("tiles.db").toString()) }
        val map = runtime.createSnapshotter(
            BaseStyle.Json("""{"version":8,"sources":{},"layers":[]}""")
        ) {
            val stations = points.value
            val source = GeoJsonSource("aprs-station-points",GeoJsonData.JsonString(stationJson(stations)))
            StationIconLayer(source,stations) {}
        }
        suspend fun centerPixels(): List<Int> {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            val frame = map.capture(DpSize(256.dp,128.dp)) {
                cameraPosition=CameraPosition(center=Position(0.0,0.0),zoom=12.0)
            }.toPixelMap()
            return (-12 until 12).flatMap { y -> (-12 until 12).map { x ->
                frame[frame.width/2+x,frame.height/2+y].toArgb()
            } }
        }
        try {
            val house=centerPixels()
            assertTrue(house.any { (it ushr 16 and 255)>190 && (it ushr 8 and 255)>160 && (it and 255)<80 },"Expected the yellow house at the center")
            points.value=listOf(storm,home)
            assertEquals(house,centerPixels())
            points.value=listOf(home,storm)
            assertEquals(house,centerPixels())
            points.value=listOf(home.copy(symbolTable=storm.symbolTable,symbol=storm.symbol),storm)
            centerPixels()
            kotlinx.coroutines.delay(500)
            assertNotEquals(house,centerPixels())
        } finally {
            map.close()
            map.awaitClosed()
            runtime.close()
            runtime.awaitClosed()
            directory.toFile().deleteRecursively()
        }
    }
}
