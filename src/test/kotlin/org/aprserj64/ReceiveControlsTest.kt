// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.util.Properties
import kotlin.test.*
import org.aprsfoundation.core.*

class ReceiveControlsTest {
    @Test fun nearestUsesLiveGpsThenMapCenterAndRespectsFixedMode() {
        val settings=Properties().apply {
            setProperty("position.source","port")
            setProperty("position.latitude","0")
            setProperty("position.longitude","10")
            setProperty("position.fixed_confirmed","true")
            setProperty("latitude","12")
            setProperty("longitude","13")
        }
        val gps=BeaconState(source="GPS",position=BeaconPosition(AprsFix(0.0,179.99,10)))
        val map=AprsFix(0.0,9.99,0)
        val stations=listOf("Z" to -179.99,"B" to 10.0,"A" to -179.99).map {
            AprsStation(it.first,0.0,it.second,'/','>',"",0)
        }
        fun order(b:BeaconState):List<String> {
            val reference=stationDistanceOrigin(b,settings){map}
            return nearestStations(stations,stationDistances(stations,reference.fix)).map {it.callsign}
        }
        assertEquals(listOf("A","Z","B"),order(gps))
        val stale=gps.copy(position=gps.position!!.copy(current=false))
        assertEquals("B",order(stale).first())
        assertEquals(map,stationDistanceOrigin(stale,settings){map}.fix)
        assertEquals(12.0,stationDistanceOrigin(stale,settings){null}.fix.latitude)
        settings.setProperty("position.source","fixed")
        assertEquals(10.0,stationDistanceOrigin(gps,settings){map}.fix.longitude)
        assertEquals("B",order(gps).first())
    }

    @Test fun radiusConversionAndBounds() {
        assertEquals(161,milesToRadius("100"))
        assertEquals(500,milesToRadius("310.7"))
        assertEquals(1,milesToRadius("0,6"))
        listOf("NaN","0","311","-1","").forEach {assertNull(milesToRadius(it))}
        for(km in 1..500) assertEquals(km,milesToRadius(java.lang.String.format(java.util.Locale.ROOT,"%.1f",km/1.609344)))
    }

    @Test fun symbolGroupsAndOverlays() {
        fun visible(set:Set<String>,code:String)=MapSymbols.allows(set,AprsStation("N0CALL",0.0,0.0,code[0],code[1],"",0))
        assertEquals(188,MapSymbols.all.size)
        val wx=MapSymbols.toggle(MapSymbols.all,MapSymbols.groups.getValue("WX"))
        assertTrue(visible(wx,"/_"))
        assertTrue(visible(wx,"2_"))
        assertFalse(visible(wx,"\\Q"))
        val both=MapSymbols.toggle(wx,MapSymbols.groups.getValue("IGates"))
        assertTrue(visible(both,"I&"))
        assertFalse(visible(both,"/&"))
        assertTrue(visible(MapSymbols.groups.getValue("HF"),"/&"))
        assertTrue(visible(MapSymbols.groups.getValue("Digis"),"W#"))
        assertEquals(wx,MapSymbols.toggle(both,MapSymbols.groups.getValue("IGates")))
        assertFalse(visible(MapSymbols.decode(""),"/_"))
        assertTrue(visible(MapSymbols.decode(null),"/>"))
    }

    @Test fun savedServerAndSymbolsSurviveOfflineRestart() {
        val home=Files.createTempDirectory("receive-options")
        PortableHome.prepare(home)
        val store=SettingsStore(home)
        store.values.setProperty("autoConnect","false")
        store.save()
        val selected=MapSymbols.all-setOf("/_")
        AppModel(home).use {model->
            val draft=Properties().apply {
                putAll(model.settings)
                setProperty("endpoint","localhost:23456")
                setProperty("radiusKm","500")
                setProperty(MapSymbols.key,MapSymbols.encode(selected))
            }
            assertTrue(model.savePreferences(draft,model.entities))
        }
        val p=SettingsStore(home).values
        assertEquals("false",p.getProperty("autoConnect"))
        assertEquals("localhost:23456",p.getProperty("endpoint"))
        assertEquals("500",p.getProperty("radiusKm"))
        assertEquals(selected,MapSymbols.decode(p.getProperty(MapSymbols.key)))
    }

    @Test fun changingOnlyTermsUpdatesLiveLoginAndCustomStaysIndependentOfViewport() {
        val home=Files.createTempDirectory("receive-login")
        PortableHome.prepare(home)
        val store=SettingsStore(home)
        store.values.setProperty("operating.filter_mode","custom")
        store.values.setProperty("operating.custom_filter","t/w")
        store.values.setProperty("connectivity.failover","false")
        store.save()
        ServerSocket(0,3,InetAddress.getByName("127.0.0.1")).use {server->
            server.soTimeout=8000
            AppModel(home).use {model->
                assertTrue(model.connect("N0CALL-13","-1","127.0.0.1:"+server.localPort,28.0,-81.0))
                server.accept().use {first->
                    first.soTimeout=5000
                    first.getOutputStream().write("# first\r\n".toByteArray())
                    assertTrue(first.getInputStream().bufferedReader().readLine().endsWith("filter t/w g/N0CALL-13"))
                    assertTrue(model.updateFeature("operating.custom_filter","b/N1CALL"))
                    server.accept().use {second->
                        second.soTimeout=5000
                        second.getOutputStream().write("# second\r\n".toByteArray())
                        val reader=second.getInputStream().bufferedReader()
                        assertTrue(reader.readLine().endsWith("filter b/N1CALL g/N0CALL-13"))
                        model.viewAreas("main",listOf(ReceiveArea(42.0,-80.0,40.0,-79.0)))
                        second.soTimeout=1800
                        assertFailsWith<SocketTimeoutException> { reader.readLine() }
                    }
                }
            }
        }
    }
}
