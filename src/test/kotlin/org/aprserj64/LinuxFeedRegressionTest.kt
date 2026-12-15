// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.test.*

class LinuxFeedRegressionTest {
    @Test fun convertingListenerToFeedKeepsLoginAndFilterAndCanApply() {
        val settings=SettingsStore(Files.createTempDirectory("feed-profile-edit")).values
        settings.setProperty("callsign","N1ABC-1")
        val saved=PortPreferences.defaults("IS-Server").apply {
            setProperty("name","Regional feed");setProperty("endpoint","127.0.0.1:14580")
            setProperty("service_call","N1ABC-1");setProperty("service_filter","r/49.2/-122.9/80")
        }
        val draft=PortWorkspaceDraft(settings,listOf(saved),emptyList())
        val port=draft.devices.single()
        draft.profile(port,"APRS-IS feed")
        assertTrue(draft.dirty)
        assertEquals("N1ABC-1",port.values["service_call"])
        assertEquals("r/49.2/-122.9/80",port.values["service_filter"])
        assertEquals("127.0.0.1:14580",port.values["endpoint"])
        assertEquals(emptyList(),draft.issues())
        assertFalse(port.canTransmit)
        assertEquals("IS-Server",saved.getProperty("protocol"))
    }

    @Test fun convertingEmptyListenerUsesStationCallsign() {
        val settings=SettingsStore(Files.createTempDirectory("feed-profile-login")).values
        settings.setProperty("callsign","N1ABC-1")
        val port=PortPreferences.defaults("IS-Server").apply {setProperty("endpoint","127.0.0.1:14580")}
        val draft=PortWorkspaceDraft(settings,listOf(port),emptyList())
        draft.profile(draft.devices.single(),"APRS-IS feed")
        assertEquals(emptyList(),draft.issues())
        assertEquals("N1ABC-1",draft.devices.single().values["service_call"])
    }

    @Test fun blankFeedUsesRegionAndPopulatesMapWithoutAnyTransmitRoutes():Unit=runBlocking {
        ServerSocket(0,1,InetAddress.getByName("127.0.0.1")).use {server->
            val settings=SettingsStore(Files.createTempDirectory("regional-feed")).values
            settings.setProperty("latitude","49.2");settings.setProperty("longitude","-122.9");settings.setProperty("radiusKm","80")
            val login=CompletableDeferred<String>();val done=CompletableDeferred<Unit>()
            val peer=async(Dispatchers.IO) {
                server.accept().use {socket->
                    val reader=socket.getInputStream().bufferedReader()
                    login.complete(reader.readLine())
                    val water="N1CALL>APRS:;"+"WATER-1".padEnd(9)+"*061800z4920.00N/12255.00WwFlow café\r\n"
                    val quake="N2CALL>APRS:;"+"QUAKE-1".padEnd(9)+"*061800z4921.00N/12256.00WQEarthquake\r\n"
                    val station="TEST-135>APRS:!4922.00N/12257.00W>Test\r\n"
                    socket.getOutputStream().apply {write((water+quake+station).toByteArray());flush()}
                    done.await();socket.soTimeout=500
                    assertFailsWith<SocketTimeoutException>{reader.readLine()}
                }
            }
            val feed=PortPreferences.defaults("APRS-IS feed").apply {
                setProperty("name","Regional feed");setProperty("service_call","N0CALL-1")
                setProperty("endpoint","127.0.0.1:"+server.localPort)
                setProperty("service_input","true");setProperty("service_filter","")
                setProperty("rf_to_is","false");setProperty("is_to_rf","false")
            }
            val radio=RadioPorts("N0CALL-1",settings,listOf(feed),this)
            try {
                val line=withTimeout(5000){login.await()}
                assertContains(line," filter r/49.2/-122.9/80")
                val stations=withTimeout(5000){radio.stations.first {it.size==3}}
                assertEquals(setOf("WATER-1","QUAKE-1","TEST-135"),stations.map {it.callsign}.toSet())
                assertContains(stations.first {it.callsign=="WATER-1"}.comment,"café")
                assertEquals("",feed.getProperty("service_filter"))
                done.complete(Unit);peer.await()
            } finally {done.complete(Unit);radio.close();peer.cancelAndJoin()}
        }
    }
}
