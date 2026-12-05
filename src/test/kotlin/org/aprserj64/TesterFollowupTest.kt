package org.aprserj64
import java.nio.file.Files
import java.net.ServerSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.*
import org.aprsfoundation.core.*
import kotlin.test.*
class TesterFollowupTest {
 @Test fun legacyAltitudeObjectsAndReceiveOnlyFeedImport() {
  val file=Files.createTempFile("legacy-fixture", ".xml")
  try {
   Files.writeString(file,"""<APRSISCE><CallSign>N0CALL-1</CallSign><Altitude>123.45</Altitude><RFPort Name="Regional feed"><Protocol>CWOP</Protocol><Device>@127.0.0.1:14580</Device><Enabled>1</Enabled><XmitEnabled>0</XmitEnabled></RFPort><Object Name="TEST-EVT"><Latitude>37.94</Latitude><Longitude>23.77</Longitude><Table>/</Table><Symbol>h</Symbol><Comment>Local test event</Comment><Interval>10</Interval><Enabled>0</Enabled><RFEnabled>0</RFEnabled><ISEnabled>1</ISEnabled></Object></APRSISCE>""")
   val result=readLegacyPorts(file)
   assertTrue(result.skipped.isEmpty());assertEquals(123.45,result.altitudeMeters)
   val port=PortConfig(result.ports.single());assertEquals("APRS-IS feed",port.protocol);assertFalse(port.isRf);assertFalse(port.canTransmit)
   assertEquals("N0CALL-1",port.text("service_call"))
   val obj=result.objects.single();assertEquals("TEST-EVT",obj.getProperty("name"));assertEquals("600",obj.getProperty("interval_seconds"));assertEquals("false",obj.getProperty("enabled"));assertEquals("false",obj.getProperty("radio"))
   assertEquals(123.45,readLegacyLogin(file).altitudeMeters)
  } finally {Files.delete(file)}
 }
 @Test fun feedReceivesPositionsAndNeverTransmitsPackets():Unit=runBlocking {
  val server=ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))
  val received=CompletableDeferred<RadioPacket>()
  val peer=async(Dispatchers.IO) {
   server.accept().use {socket->
    val reader=socket.getInputStream().bufferedReader()
    assertTrue(reader.readLine().startsWith("user N0CALL-1 pass -1 vers "))
    socket.getOutputStream().apply {write("N0CALL-2>APRS:!3756.80N/02346.21E-Test\r\n".toByteArray());flush()}
    socket.soTimeout=500
    assertFailsWith<SocketTimeoutException>{reader.readLine()}
   }
  }
  val values=PortPreferences.defaults("APRS-IS feed").apply {setProperty("endpoint","127.0.0.1:"+server.localPort);setProperty("service_call","N0CALL-1")}
  val port=ServicePort(PortConfig(values),this,{received.complete(it)},{})
  val job=launch(Dispatchers.IO){port.run()}
  try {
   assertEquals("N0CALL-2",withTimeout(5000){received.await()}.source)
   assertFalse(port.send(RadioPacket("N0CALL-1","APRS",emptyList(),">test")))
   peer.await()
  } finally {port.close();job.cancelAndJoin();server.close()}
 }
}
