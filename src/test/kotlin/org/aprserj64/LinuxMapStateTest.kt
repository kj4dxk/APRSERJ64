package org.aprserj64

import java.nio.file.Files
import kotlin.test.*
import kotlinx.coroutines.*
import org.aprsfoundation.core.Tile

class LinuxMapStateTest {
    @Test fun closingStoresLastViewportAndRestartRestoresItWithoutMovingStation() {
        val home=Files.createTempDirectory("map-view-restart")
        Files.writeString(home.resolve("settings.toml"),"[aprs]\nconnect_on_startup=false\n[map]\nlatitude=28.5\nlongitude=-81.3\n")
        val initial=SettingsStore(home).values
        val stationKeys=listOf("latitude","longitude","position.latitude","position.longitude")
        val station=stationKeys.associateWith {initial.getProperty(it)}
        AppModel(home).use {model->
            model.recordMapView(49.205,-122.911,9.75)
            // Camera movement remains in memory until shutdown.
            assertNull(LastMapView.saved(SettingsStore(home).values))
        }
        val restored=SettingsStore(home).values
        assertEquals(LastMapView(49.205,-122.911,9.75),LastMapView.initial(restored))
        assertEquals(station,stationKeys.associateWith {restored.getProperty(it)})
        assertContains(Files.readString(home.resolve("settings.toml")),"last_zoom")
        AppModel(home).use {model->assertEquals(LastMapView(49.205,-122.911,9.75),LastMapView.initial(model.settings))}
    }

    @Test fun missingAndInvalidSavedViewsFallBackToExistingStartingPosition() {
        val p=SettingsStore(Files.createTempDirectory("map-view-fallback")).values
        val expected=LastMapView(p.getProperty("latitude").toDouble(),p.getProperty("longitude").toDouble(),p.getProperty("map.initial_zoom").toDouble())
        assertEquals(expected,LastMapView.initial(p))
        p.setProperty("map.last_latitude","NaN");p.setProperty("map.last_longitude","-123");p.setProperty("map.last_zoom","10")
        assertEquals(expected,LastMapView.initial(p))
        LastMapView(0.0,0.0,0.0).write(p)
        assertEquals(LastMapView(0.0,0.0,0.0),LastMapView.initial(p))
    }

    @Test fun wrappedWorldCameraIsStoredAsGeographicLongitude() {
        val home=Files.createTempDirectory("map-view-wrap")
        AppModel(home).use {model->model.recordMapView(10.0,238.0,8.0)}
        assertEquals(-122.0,LastMapView.initial(SettingsStore(home).values).longitude)
    }

    @Test fun legacyCachingTileTemplatesAcceptEmailAmpersandsAndKeepPercentEscapes() {
        val source="https://maps.example/tiles.php?r=standard&amp;z=%z&amp;x=%x&amp;y=%y.png&amp;token=a%2Fb"
        val expected="https://maps.example/tiles.php?r=standard&z={z}&x={x}&y={y}.png&token=a%2Fb"
        val home=Files.createTempDirectory("legacy-tile-url")
        val store=SettingsStore(home);store.values.setProperty("map.tile_url",source);store.save()
        assertEquals(expected,SettingsStore(home).values.getProperty("map.tile_url"))
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        try {
            OfflineMaps(home,scope,setting=store.values::getProperty).use {maps->
                assertEquals("https://maps.example/tiles.php?r=standard&z=3&x=4&y=2.png&token=a%2Fb",maps.tileRequest(source,Tile(3,4,2)).uri().toString())
            }
        } finally {scope.cancel()}
    }
}
