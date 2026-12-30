// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.aprsfoundation.core.*
import kotlin.test.*

class MobileRadioIntegrationTest {
    private fun listener(port: Int=0)=ServerSocket().apply {
        reuseAddress=true
        bind(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(),port))
        soTimeout=7000
    }
    private fun port(name: String, server: ServerSocket, protocol: String="Simply(KISS)", channel: Int=0) =
        PortPreferences.defaults(protocol).apply {
            setProperty("name",name)
            setProperty("transport","tcp")
            setProperty("endpoint","127.0.0.1:${server.localPort}")
            setProperty("channel",channel.toString())
            setProperty("minimum_transmit_ms","100")
        }
    private suspend fun await(condition: suspend ()->Boolean)=withTimeout(8000) {while(!condition()) delay(20)}
    private suspend fun accept(server: ServerSocket)=withContext(Dispatchers.IO) {
        server.accept().apply {soTimeout=8000}
    }
    private fun Socket.send(bytes: ByteArray)=getOutputStream().apply {write(bytes);flush()}
    private suspend fun Socket.readKiss(channel: Int, match: (RadioPacket)->Boolean): RadioPacket =
        withContext(Dispatchers.IO) {
            val decoder=KissDecoder(channel)
            val input=getInputStream()
            val buffer=ByteArray(1024)
            var result: RadioPacket?=null
            while(result==null) {
                val size=input.read(buffer)
                check(size>0)
                result=decoder.accept(buffer.copyOf(size)).firstOrNull(match)
            }
            result
        }

    @Test fun profileRoutingAndRotation():Unit=runBlocking {
        val home=Files.createTempDirectory("profile-radio").also(PortableHome::prepare)
        val settings=SettingsStore(home).values
        listener().use { hf -> listener().use { vhf ->
            val profile=port("HF",hf).apply {
                setProperty("rf_ssid","14");setProperty("report_paths","DIRECT;WIDE1-1;TEST")
                setProperty("message_paths","TEST;DIRECT");setProperty("message_choice","1")
            }
            RadioPorts("N0ABC-8",settings,listOf(port("VHF",vhf),profile),this).use { radio ->
                accept(hf).use { h -> accept(vhf).use { v ->
                    h.send(Kiss.encode(AprsTnc.message("N1ABC","N0ABC-14","hi","81",emptyList()),0))
                    val msg=withTimeout(8000){radio.messages.first()}
                    assertEquals("N0ABC-8",msg.recipient)
                    v.send(Kiss.encode(RadioPacket("N1ABC","APRS",emptyList(),">other band"),0))
                    await {radio.statuses.value.any {it.name=="VHF" && it.received>0}}
                    radio.acknowledgeReceived("N0ABC-8",msg)
                    val ack=h.readKiss(0){true}
                    assertEquals("N0ABC-14",ack.source);assertEquals(listOf("TEST"),ack.path)
                    delay(150)
                    radio.sendMessage("N0ABC-8","N1ABC","reply","93")
                    assertEquals("N0ABC-14",h.readKiss(0){true}.source)
                    for(path in listOf("","WIDE1-1","TEST","")){
                        delay(150)
                        assertTrue(radio.broadcast("N0ABC-8>APRS:>test",false,true,listOf("HF")))
                        assertEquals(path,h.readKiss(0){true}.path.joinToString())
                    }
                    assertEquals(0,v.getInputStream().available())
                } }
            }
        } }
    }
    @Test fun simultaneousBandsUseSeparateKissPorts(): Unit = runBlocking {
        val home=Files.createTempDirectory("dual-band-").also(PortableHome::prepare)
        listener().use { hf -> listener().use { vhf ->
            val settings=SettingsStore(home)
            settings.values.putAll(mapOf("callsign" to "N0ABC","autoConnect" to "false","beacon.enabled" to "false"))
            settings.ports=listOf("HF" to hf,"VHF" to vhf).map { (band,server) ->
                settings.portPresets.single {it.getProperty("name")==band+" KISS"}.clone().let { it as java.util.Properties }.apply {
                    assertEquals("false",getProperty("transmit"))
                    if(band=="HF") assertTrue(PortConfig(this).path("message_path").isEmpty())
                    setProperty("enabled","true")
                    setProperty("endpoint","127.0.0.1:"+server.localPort)
                }
            }
            settings.save()
            AppModel(home).use { app -> accept(hf).use { h -> accept(vhf).use { v ->
                fun frame(call:String)=Kiss.encode(RadioPacket(call,"APRS",emptyList(),"!4903.50N/07201.75W>"),0)
                h.send(frame("N0HF"))
                v.send(frame("N0VHF"))
                await { app.stations.value.map {it.callsign}.containsAll(listOf("N0HF","N0VHF")) }
                h.close()
                v.send(frame("N1VHF"))
                await { app.stations.value.any {it.callsign=="N1VHF"} }
                accept(hf).use { again ->
                    again.send(frame("N1HF"))
                    await { app.stations.value.any {it.callsign=="N1HF"} }
                }
            } } }
        } }
    }

    @Test fun voyagerMicEReachesStationListWithSameBaseCall(): Unit = runBlocking {
        val home=Files.createTempDirectory("aprserj64-voyager-").also(PortableHome::prepare)
        listener().use {rf->
            val settings=SettingsStore(home)
            settings.values.putAll(mapOf("callsign" to "SV1UY-1","autoConnect" to "false","beacon.enabled" to "false"))
            settings.ports=listOf(port("Voyager",rf).apply {setProperty("transmit","false")})
            settings.save()
            AppModel(home).use {app->accept(rf).use {modem->
                val packet=RadioPacket("SV1UY-2","S7UV00",listOf("WIDE2-2"),"'3K l  K\\]  (92)")
                modem.send(Kiss.command(0,0,byteArrayOf(1,2,3)))
                await {app.monitor.entries.value.any {it.direction=="LOG" && it.packet.contains("01 02 03")}}
                val id=RadioPacket("SV1UY-2","ID",emptyList(),"SV1UY/R")
                modem.send(Kiss.encode(id,0))
                await {app.monitor.entries.value.any {it.packet==id.line() && it.description?.contains("no position")==true}}
                assertTrue(app.stations.value.none {it.callsign==packet.source})
                modem.send(Kiss.command(0,0,Ax25Ui.encode(packet)+byteArrayOf(13,10,0)))
                await {app.stations.value.any {it.callsign==packet.source}}
                modem.send(Kiss.encode(id,0))
                await {app.monitor.entries.value.count {it.packet==id.line()}==2}
                assertTrue(app.monitor.entries.value.any {it.packet==packet.line() && it.description?.startsWith("Mic-E position ·")==true && !it.invalid})
                val station=app.stations.value.first {it.callsign==packet.source}
                assertEquals(37+56/60.0,station.latitude,0.00001)
                assertEquals(23+47.04/60.0,station.longitude,0.00001)
                val phil=RadioPacket("VK6PV-1","APMI06",emptyList(),"@070000z3149.9 S/11550.71Er PHG5130")
                modem.send(Kiss.encode(phil,0))
                await {app.stations.value.any {it.callsign==phil.source && it.ambiguityDigits==1}}
                assertTrue(app.monitor.entries.value.any {it.packet==phil.line() && !it.invalid})
                val other=RadioPacket("SV1BYK-3","APMI06",listOf("WIDE2-2"),"@061900z3800.75N/02342.05EyEcholink 431.025")
                modem.send(Kiss.encode(other,0))
                await {app.stations.value.any {it.callsign==other.source}}
                val echolink=app.stations.value.first {it.callsign==other.source}
                assertEquals(38+0.75/60,echolink.latitude,0.00001)
                assertEquals(23+42.05/60,echolink.longitude,0.00001)
            }}
        }
    }

    @Test fun fixedPositionNeedsConfirmationAndEditsKeepUnchangedPortsOpen(): Unit = runBlocking {
        val home=Files.createTempDirectory("aprserj64-confirm-").also(PortableHome::prepare)
        listener().use {original->listener().use {replacement->listener().use {second->
            val settings=SettingsStore(home)
            settings.values.putAll(mapOf("callsign" to "N0CALL","autoConnect" to "false","beacon.internet" to "false"))
            val first=port("RF",original)
            val other=port("Monitor",second).apply {setProperty("transmit","false")}
            settings.ports=listOf(first,other)
            settings.save()
            AppModel(home).use {app->
                accept(second).use {monitor->accept(original).use {modem->
                    await {app.portStatuses.value.count {it.connected}==2}
                    await {app.beaconState.value.detail.contains("Confirm your fixed")}
                    app.transmitBeacon()
                    modem.soTimeout=1200
                    assertFailsWith<SocketTimeoutException> {modem.getInputStream().read()}
                    val confirmed=app.settings.entriesMap().properties().apply {setProperty("position.fixed_confirmed","true")}
                    assertTrue(app.savePreferences(confirmed,app.entities))
                    modem.soTimeout=5000
                    assertEquals("N0CALL",modem.readKiss(0) {it.source=="N0CALL"}.source)
                    val changed=first.entriesMap().properties().apply {setProperty("endpoint","127.0.0.1:${replacement.localPort}")}
                    assertTrue(app.savePreferences(confirmed,app.entities,listOf(changed,other)))
                    accept(replacement).use {
                        val seen=RadioPacket("N2CALL","APRS",emptyList(),"!2832.20N/08114.58W>Unchanged link")
                        monitor.send(Kiss.encode(seen,0))
                        await {app.stations.value.any {it.callsign==seen.source}}
                    }
                    assertEquals(-1,modem.getInputStream().read())
                }}
            }
        }}}
    }

    @Test fun portRecoveryAndManualDisconnectLeaveOtherPortsActive(): Unit = runBlocking {
        val home=Files.createTempDirectory("aprserj64-reconnect-").also(PortableHome::prepare)
        val settings=SettingsStore(home)
        settings.values.setProperty("beacon.enabled","false")
        settings.values.setProperty("autoConnect","false")
        settings.values.setProperty("callsign","N0CALL")
        val restarting=listener()
        listener().use {receiveOnly->
            val first=port("Restarting",restarting,channel=3)
            val second=port("Monitor",receiveOnly).apply {setProperty("transmit","false")}
            settings.ports=listOf(first,second)
            settings.save()
            AppModel(home).use {app->
                val old=accept(restarting)
                accept(receiveOnly).use {monitor->
                    await {app.portStatuses.value.count {it.connected}==2}
                    val fixture=RadioPacket("N2CALL","APRS",emptyList(),"!2832.20N/08114.58W>Monitor")
                    monitor.send(Kiss.encode(fixture,0))
                    await {app.stations.value.any {it.callsign=="N2CALL"}}
                    old.send(Kiss.encode(fixture.copy(source="N3CALL"),3))
                    await {app.stations.value.any {it.callsign=="N3CALL"}}
                    val restartPort=restarting.localPort
                    restarting.close()
                    old.close()
                    await {app.portStatuses.value.any {it.name=="Restarting" && "retry in 1s" in it.detail}}
                    await {app.portStatuses.value.any {it.name=="Restarting" && "retry in 2s" in it.detail}}
                    listener(restartPort).use {replacement->
                        accept(replacement).use {active->
                            await {app.portStatuses.value.count {it.connected}==2}
                            assertEquals(1,app.portStatuses.value.first {it.name=="Restarting"}.received)
                            assertTrue(app.queryModem("Restarting"))
                            val expected=AprsTnc(AprsTnc.Protocol.KISS,3).mobilinkdSetupQueries().reduce(ByteArray::plus)
                            assertContentEquals(expected,active.getInputStream().readNBytes(expected.size))
                            active.send(Kiss.command(3,6,byteArrayOf(0x0c,0x01,0x24)))
                            active.send(Kiss.command(3,6,byteArrayOf(0x50,0x01)))
                            await {app.portStatuses.value.first {it.name=="Restarting"}.modemSettings.size==2}
                            assertTrue("TX audio gain: 292" in app.portStatuses.value.first {it.name=="Restarting"}.modemSettings)
                            assertEquals(0,app.portStatuses.value.first {it.name=="Restarting"}.transmitted)
                            active.close()
                            await {app.portStatuses.value.any {it.name=="Restarting" && "retry in 1s" in it.detail}}
                        }
                        val disabled=first.entriesMap().properties().apply {setProperty("enabled","false")}
                        assertTrue(app.savePreferences(app.settings.entriesMap().properties(),app.entities,listOf(disabled,second)))
                        replacement.soTimeout=1600
                        assertFailsWith<SocketTimeoutException> {replacement.accept().close()}
                        assertEquals("false",SettingsStore(home).ports.first().getProperty("enabled"))
                        monitor.send(Kiss.encode(fixture.copy(source="N4CALL"),0))
                        await {app.stations.value.any {it.callsign=="N4CALL"}}
                        assertEquals(2,app.portStatuses.value.single().received)
                        assertEquals(0,app.portStatuses.value.single().transmitted)
                        app.send("N2CALL","Receive-only fixture")
                        monitor.soTimeout=1200
                        assertFailsWith<SocketTimeoutException> {monitor.getInputStream().read()}
                    }
                }
            }
        }
    }

    @Test fun direWolfKissAndRawAgwBench(): Unit = runBlocking {
        val kiss=System.getenv("APRSERJ64_QA_DIREWOLF_KISS")
        val agw=System.getenv("APRSERJ64_QA_DIREWOLF_AGW")
        org.junit.Assume.assumeTrue("Optional Dire Wolf bench endpoints",kiss!=null && agw!=null)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val fixture=RadioPacket("N0CALL","APRS",emptyList(),">Windows host write")
        val received=kotlinx.coroutines.channels.Channel<Pair<String,RadioPacket>>(16)
        val devices=listOf("Simply(KISS)" to kiss!!,"AGW" to agw!!).map {(protocol,endpoint)->
            val config=PortConfig(PortPreferences.defaults(protocol).apply {
                setProperty("name",protocol)
                setProperty("transport","tcp")
                setProperty("endpoint",endpoint)
            })
            DevicePort(config,scope,{received.trySend(protocol to it).isSuccess},{})
        }
        try {
            await {devices.all {it.ready}}
            devices.forEach {device->
                assertTrue(device.transmit(fixture.copy(payload="${fixture.payload} ${device.config.name}")))
                assertEquals(1,device.status.value.transmitted)
            }
            val heard=mutableSetOf<String>()
            withTimeout(15000) {
                while(heard.size<devices.size) {
                    val (protocol,packet)=received.receive()
                    if(packet.source=="N1CALL" && "Dire Wolf AFSK fixture" in packet.payload) heard.add(protocol)
                }
            }
            assertEquals(setOf("Simply(KISS)","AGW"),heard)
        } finally {
            devices.forEach {it.close()}
            received.close()
            scope.coroutineContext[Job]?.cancelAndJoin()
        }
    }

    @Test fun offlineGpsBeaconGpxAndTwoWayRfMessaging(): Unit = runBlocking {
        val home=Files.createTempDirectory("aprserj64-gps-").also(PortableHome::prepare)
        listener().use {radio->
            listener().use {gps->
                val settings=SettingsStore(home)
                assertEquals("true",settings.values.getProperty("logging.gpx"))
                settings.values.putAll(mapOf(
                    "callsign" to "N0CALL","autoConnect" to "false","position.source" to "port",
                    "position.port_name" to "GPS","beacon.internet" to "false",
                    "offline.enabled" to "true","imports.bundled_osm" to "true"
                ))
                settings.ports=listOf(port("RF",radio).apply {
                    setProperty("beacon_path","WIDE2-1");setProperty("message_path","WIDE1-1")
                },port("GPS",gps,"NMEA"))
                settings.save()
                AppModel(home).use {app->
                    accept(radio).use {modem->
                        accept(gps).use {receiver->
                            await {app.portStatuses.value.count {it.connected}==2}
                            val utc=ZonedDateTime.now(ZoneOffset.UTC)
                            val body="GPRMC,${utc.format(DateTimeFormatter.ofPattern("HHmmss"))},A,4221.390,N,07103.600,W,022.4,084.4,${utc.format(DateTimeFormatter.ofPattern("ddMMyy"))},003.1,W"
                            val sum=body.fold(0) {total,c->total xor c.code}.toString(16).padStart(2,'0')
                            receiver.send("\$$body*$sum\r\n".toByteArray())
                            val beacon=modem.readKiss(0) {AprsProtocol.parse(it.line(),System.currentTimeMillis())!=null}
                            assertEquals(listOf("WIDE2-1"),beacon.path)
                            assertEquals("N0CALL",beacon.source)
                            await {app.imports.localMap.value!=null}
                            assertTrue(checkNotNull(app.imports.localMap.value).lines.contains("MultiLineString"))
                            await {runCatching {app.archive.latestGpx("N0CALL",false)}.isSuccess}
                            val gpx=app.archive.latestGpx("N0CALL",true)
                            val track=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(gpx.toFile())
                            assertEquals(1,track.getElementsByTagName("trkpt").length)
                            assertEquals(AprsConnectionState.STOPPED,app.state.value)

                            delay(250) // Let the configured spacing after the beacon expire before testing ACKs.
                            modem.send(Kiss.encode(AprsTnc.message("N1CALL","N0CALL","Καλημέρα SV1UY", "7",emptyList()),0))
                            await {app.database.rows("N0CALL").any {it.body=="Καλημέρα SV1UY"}}
                            assertEquals("7",AprsMessages.parse(modem.readKiss(0) {
                                AprsMessages.parse(it.line())?.acknowledgement=="7"
                            }.line())?.acknowledgement)
                            app.send("N1CALL","Καλή λήψη")
                            val sent=modem.readKiss(0) {AprsMessages.parse(it.line())?.text=="Καλή λήψη"}
                            assertEquals(listOf("WIDE1-1"),sent.path)
                            val id=assertNotNull(AprsMessages.parse(sent.line())?.id)
                            modem.send(Kiss.encode(AprsTnc.acknowledge("N1CALL","N0CALL",id,emptyList()),0))
                            await {app.database.rows("N0CALL").any {it.outgoing && it.status=="ACKNOWLEDGED"}}
                        }
                    }
                }
                settings.values.setProperty("logging.gpx","false")
                settings.save()
                assertEquals("false",SettingsStore(home).values.getProperty("logging.gpx"))
            }
        }
    }
}
