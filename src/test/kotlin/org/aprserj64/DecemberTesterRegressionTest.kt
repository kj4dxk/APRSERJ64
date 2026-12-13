// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import java.net.*
import java.nio.file.Files
import kotlinx.coroutines.*
import org.aprsfoundation.core.*
import kotlin.test.*

class DecemberTesterRegressionTest {
 @Test fun managedKissRecoversWhenAnOlderReleaseLeftTheTncInKiss():Unit=runBlocking {
  ServerSocket(0,1,InetAddress.getLoopbackAddress()).use {server->
   val config=PortConfig(PortPreferences.defaults("KISS").apply {setProperty("transport","tcp");setProperty("endpoint","127.0.0.1:${server.localPort}");setProperty("command_timeout_ms","120");setProperty("command_delay_ms","5")})
   val port=DevicePort(config,this,{true},{})
   try {withContext(Dispatchers.IO){server.accept()}.use {socket->
    socket.soTimeout=5000;val input=socket.getInputStream();val output=socket.getOutputStream()
    assertEquals(13,withContext(Dispatchers.IO){input.read()}) // Already in KISS: no ASCII command prompt.
    assertContentEquals(byteArrayOf(0xc0.toByte(),0xff.toByte(),0xc0.toByte()),withContext(Dispatchers.IO){input.readNBytes(3)})
    for(command in listOf("\r","XFLOW OFF\r","KISS ON\r")) {
     assertEquals(command,withContext(Dispatchers.IO){input.readNBytes(command.length).decodeToString()});output.write("cmd:".toByteArray());output.flush()
    }
    assertEquals("RESTART\r",withContext(Dispatchers.IO){input.readNBytes(8).decodeToString()})
    withTimeout(5000){while(!port.ready)delay(10)}
    val closing=async {port.shutdown()}
    assertContentEquals(byteArrayOf(0xc0.toByte(),0xff.toByte(),0xc0.toByte()),withContext(Dispatchers.IO){input.readNBytes(3)})
    closing.await()
   }}finally{port.close()}
  }
 }
 @Test fun legacyBinaryKissCloseCommandsImportWithoutDiscardingThePort() {
  val file=Files.createTempFile("old-kiss-close", ".xml")
  Files.writeString(file,"""<APRSISCE><RFPort Name="Old TNC"><Protocol>KISS</Protocol><Device>@127.0.0.1:8001</Device><Enabled>0</Enabled><CloseCmd>^192^255^192~!!</CloseCmd></RFPort></APRSISCE>""")
  val imported=readLegacyPorts(file);assertTrue(imported.skipped.isEmpty())
  val commands=PortConfig(imported.ports.single()).list("close_commands")
  assertTrue(hasKissExit(commands));assertContentEquals(byteArrayOf(0xc0.toByte(),0xff.toByte(),0xc0.toByte()),tncCommandBytes(commands.single()))
 }
 @Test fun managedKissExitsAndCanReinitializeTheSameTnc():Unit=runBlocking {
  ServerSocket(0,2,InetAddress.getLoopbackAddress()).use {server->
   repeat(2) {
    val values=PortPreferences.defaults("KISS").apply {setProperty("transport","tcp");setProperty("endpoint","127.0.0.1:${server.localPort}");setProperty("command_delay_ms","5")}
    if(it==1)values.setProperty("close_commands",encodedNames(listOf("hex:C0 FF C0")))
    val port=DevicePort(PortConfig(values),this,{true},{})
    try {withContext(Dispatchers.IO){server.accept()}.use {socket->
     socket.soTimeout=5000;val input=socket.getInputStream();val output=socket.getOutputStream()
     for(command in listOf("\r","XFLOW OFF\r","KISS ON\r")) {
      assertEquals(command,withContext(Dispatchers.IO){input.readNBytes(command.length).decodeToString()});output.write("cmd:".toByteArray());output.flush()
     }
     assertEquals("RESTART\r",withContext(Dispatchers.IO){input.readNBytes(8).decodeToString()})
     withTimeout(5000){while(!port.ready)delay(10)}
     val closing=async {port.shutdown()}
     assertContentEquals(byteArrayOf(0xc0.toByte(),0xff.toByte(),0xc0.toByte()),withContext(Dispatchers.IO){input.readNBytes(3)})
     closing.await()
     assertEquals(-1,withContext(Dispatchers.IO){input.read()},"KISS exit must not be duplicated")
    }}finally{port.close()}
   }
  }
 }
 @Test fun simplyKissLeavesAnAlreadyManagedModemInKissMode():Unit=runBlocking {
  ServerSocket(0,1,InetAddress.getLoopbackAddress()).use {server->
   val config=PortConfig(PortPreferences.defaults("Simply(KISS)").apply {setProperty("transport","tcp");setProperty("endpoint","127.0.0.1:${server.localPort}")})
   val port=DevicePort(config,this,{true},{})
   try {withContext(Dispatchers.IO){server.accept()}.use {socket->
    socket.soTimeout=5000;withTimeout(5000){while(!port.ready)delay(10)};port.shutdown()
    assertEquals(-1,withContext(Dispatchers.IO){socket.getInputStream().read()})
   }}finally{port.close()}
  }
 }
 @Test fun applyingPortRemovalRunsManagedKissCleanup():Unit=runBlocking {
  val settings=SettingsStore(Files.createTempDirectory("apply-managed-kiss")).values
  ServerSocket(0,1,InetAddress.getLoopbackAddress()).use {server->
   val values=PortPreferences.defaults("KISS").apply {setProperty("transport","tcp");setProperty("endpoint","127.0.0.1:${server.localPort}");setProperty("command_delay_ms","5")}
   val ports=RadioPorts("N0CALL-13",settings,listOf(values),this)
   try {withContext(Dispatchers.IO){server.accept()}.use {socket->
    socket.soTimeout=5000;val input=socket.getInputStream();val output=socket.getOutputStream()
    for(command in listOf("\r","XFLOW OFF\r","KISS ON\r")) {
     assertEquals(command,withContext(Dispatchers.IO){input.readNBytes(command.length).decodeToString()});output.write("cmd:".toByteArray());output.flush()
    }
    assertEquals("RESTART\r",withContext(Dispatchers.IO){input.readNBytes(8).decodeToString()})
    withTimeout(5000){while(ports.statuses.value.singleOrNull()?.connected!=true)delay(10)}
    ports.updatePorts(emptyList())
    assertContentEquals(byteArrayOf(0xc0.toByte(),0xff.toByte(),0xc0.toByte()),withContext(Dispatchers.IO){input.readNBytes(3)})
   }}finally{ports.close()}
  }
 }
 @Test fun stationAprsIsCountsAndIdentityStayDistinctFromAdditionalReceiveOnlyFeed():Unit=runBlocking {
  val settings=SettingsStore(Files.createTempDirectory("station-is-counts")).values
  ServerSocket(0,1,InetAddress.getLoopbackAddress()).use {server->
   val sent=CompletableDeferred<String>()
   val peer=launch(Dispatchers.IO){server.accept().use {socket->
    socket.soTimeout=5000;val reader=socket.getInputStream().bufferedReader();socket.getOutputStream().apply {write("# local test server\r\n".toByteArray());flush()};reader.readLine()
    socket.getOutputStream().apply {write("# logresp N0CALL-13 verified, server LOCAL\r\nN1CALL>APRS:!4912.00N/12254.00W-Test\r\n".toByteArray());flush()}
    sent.complete(reader.readLine());delay(100)
   }}
   val client=AprsIsClient();val ports=RadioPorts("N0CALL-13",settings,emptyList(),this)
   try {
    ports.attach(client);client.start(AprsIsConfig("N0CALL-13","12345","127.0.0.1",server.localPort,49.2,-122.9))
    withTimeout(5000){while(!client.canSend() || ports.statuses.value.singleOrNull()?.received!=1L)delay(10)}
    assertTrue(ports.broadcast("N0CALL-13>APRS,TCPIP*:>Local fixture\r\n",true,false))
    assertContains(withTimeout(5000){sent.await()},"Local fixture")
    withTimeout(5000){while(ports.statuses.value.single().transmitted!=1L)delay(10)}
    val status=ports.statuses.value.single();assertEquals("Station APRS-IS",status.name);assertContains(status.detail,"verified")
   }finally{ports.close();client.stop();peer.cancelAndJoin()}
  }
 }
 @Test fun weatherStationModeDoesNotBecomeAnObjectBecauseAnOldObjectNameRemains():Unit=runBlocking {
  val home=Files.createTempDirectory("station-weather-mode")
  SettingsStore(home).apply {values.apply {setProperty("callsign","N0CALL-13");setProperty("autoConnect","false");setProperty("beacon.enabled","false");setProperty("position.source","fixed");setProperty("position.latitude","49.2");setProperty("position.longitude","-122.9");setProperty("position.fixed_confirmed","true")};save()}
  AppModel(home,true).use {model->
   withTimeout(5000){while(model.beaconState.value.position?.current!=true)delay(10)}
   val now=System.currentTimeMillis()
   model.settings.apply {setProperty("weatherstation.report_type","station");setProperty("weatherstation.object","OLD-WX");setProperty("weatherstation.source","file");setProperty("weatherstation.file","data/weather-fixture.json")}
   Files.writeString(home.resolve("data/weather-fixture.json"),"""{"temperature_c":20,"humidity":100,"pressure_hpa":1013.2}""")
   val line=LocalSensors.weather(model,now);val payload=line.substringAfter(':')
   assertTrue(payload.startsWith('@'));assertFalse(payload.startsWith(';'));assertContains(payload,"h00")
   assertContains(payload,"4912.00N/12254.00W_",message="Operator presence must not replace the standard WX symbol table")
   assertEquals(100.0,AprsObservations.weather(line.trimEnd(),now)?.humidity)
   model.settings.setProperty("weatherstation.report_type","object")
   assertTrue(LocalSensors.weather(model,now).substringAfter(':').startsWith(";OLD-WX"))
  }
 }
}
