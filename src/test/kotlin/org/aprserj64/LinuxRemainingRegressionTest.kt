// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.nio.file.Files
import kotlin.test.*
import org.aprsfoundation.core.*

class LinuxRemainingRegressionTest {
    @Test fun inlineBrowserFindsWineAndOnlySupportedFiles() {
        val home=Files.createTempDirectory("linux-inline-files")
        Files.createDirectories(home.resolve(".wine/drive_c"))
        if (java.io.File.separatorChar == '\\') Files.setAttribute(home.resolve(".wine"),"dos:hidden",true)
        Files.writeString(home.resolve("stations.POS"),"")
        Files.writeString(home.resolve("ignore.txt"),"")
        assertEquals(listOf(".wine","stations.POS"),browserEntries(home,true,setOf("pos")).map {it.path.fileName.toString()})
        assertEquals(listOf("stations.POS"),browserEntries(home,false,setOf("pos")).map {it.path.fileName.toString()})
        assertTrue(browserEntries(home.resolve(".wine"),true,setOf("xml")).single().directory)
    }
    @Test fun wheelZoomKeepsTheLocationUnderThePointer() {
        val center=org.maplibre.spatialk.geojson.Position(-122.9,49.2)
        val target=offsetPosition(center,8.0,170.0,-95.0)
        for(zoom in listOf(7.0,9.0,12.0)) {
            val shifted=cursorZoomCenter(center,8.0,zoom,170.0,-95.0)
            val after=offsetPosition(shifted,zoom,170.0,-95.0)
            assertEquals(target.latitude,after.latitude,1e-8)
            assertEquals(target.longitude,after.longitude,1e-8)
        }
    }
    private fun settings()=SettingsStore(Files.createTempDirectory("linux-tester-regression")).values
    @Test fun gpsdStaysAnInterchangeableNmeaPortOnDisk() {
        val home=Files.createTempDirectory("gpsd-portable-settings")
        val store=SettingsStore(home)
        store.ports=listOf(PortPreferences.defaults("GPSD").apply {setProperty("name","GPSD review")})
        store.save()
        val table=org.tomlj.Toml.parse(home.resolve("settings.toml")).getArray("ports")!!.getTable(0)
        assertEquals("NMEA",table.getString("protocol"))
        assertEquals(true,table.getBoolean("gpsd_service"))
        assertEquals("GPSD",SettingsStore(home).ports.single().getProperty("protocol"))
        assertEquals("127.0.0.1:2947",table.getString("endpoint"))
        assertContains(table.getArray("open_commands")!!.getString(0),"?WATCH=")
    }
    @Test fun gpsdIsAnExplicitReadOnlyTcpProfileAndConversionRetainsIt() {
        val p=settings().apply {setProperty("position.source","gpsd");setProperty("position.gpsd_endpoint","127.0.0.1:2948")}
        val draft=PortWorkspaceDraft(p,emptyList(),emptyList())
        val id=draft.importLegacyGps();val port=draft.devices.single {it.id==id}
        assertEquals("GPSD",port.protocol)
        assertEquals("127.0.0.1:2948",port.values["endpoint"])
        assertContains(port.values.getValue("open_commands"),"nmea")
        assertEquals("port",draft.values["position.source"])
        assertEquals(emptyList(),draft.issues())
        assertFalse(port.radio);assertFalse(port.canTransmit)
        assertFalse(PortConfig(port.values.properties()).isRf)
    }
    @Test fun ownConfiguredPositionDoesNotWaitForAnEchoFromAprsIs() {
        val p=settings().apply {setProperty("position.source","fixed");setProperty("position.latitude","49.2");setProperty("position.longitude","-122.9");setProperty("position.altitude_meters","75")}
        val result=assertNotNull(stationDetailPosition("N0CALL-1","N0CALL-1",emptyList(),p,null,0))
        assertEquals(49.2,result.station.latitude);assertEquals(-122.9,result.station.longitude)
        assertEquals(75.0,result.station.altitudeMeters);assertEquals("Configured station position",result.description)
        p.setProperty("position.source","gpsd")
        assertNull(stationDetailPosition("N0CALL-1","N0CALL-1",emptyList(),p,null,0))
        val live=BeaconPosition(AprsFix(50.0,-123.0,0))
        assertEquals(50.0,stationDetailPosition("N0CALL-1","N0CALL-1",emptyList(),p,live,0)?.station?.latitude)
    }
    @Test fun weatherUsesConventionalTimestampAndExplicitMandatoryUnknowns() {
        val now=java.time.Instant.parse("2026-12-06T18:00:00Z").toEpochMilli()
        val weather=AprsWeather("N0CALL-1",now,null,null,null,null,70.0,null,null,null)
        val position=BeaconPosition(AprsFix(49.2,-122.9,now))
        val packet=weatherPacket("N0CALL-1",position,weather)
        assertTrue(packet.substringAfter(':').startsWith("@061800z"))
        assertContains(packet,"_.../...g...t...h70")
        assertEquals(70.0,AprsObservations.weather(packet.trimEnd(),now)?.humidity)
        val objectPacket=weatherPacket("N0CALL-1",position,weather,"LOCAL-WX")
        assertTrue(objectPacket.substringAfter(':').startsWith(";LOCAL-WX *061800z"))
        val full=weather.copy(temperatureC=20.0,windDegrees=90,windKph=16.09344,gustKph=32.18688,rainHourMm=.254,rainDayMm=.508,rainMidnightMm=.762,pressureHpa=1013.2)
        assertContains(weatherPacket("N0CALL-1",position,full),"_090/010g020t068r001p002P003h70b10132")
    }
}
