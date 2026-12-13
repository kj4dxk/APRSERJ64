// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.net.ServerSocket
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.test.*
import org.aprsfoundation.core.*

class LinuxReceiveBurstTest {
 @Test fun validPositionsAreNotDiscardedWhenTheObserverIsSlowerThanTheTcpBurst():Unit=runBlocking {
  ServerSocket(0).use {server->
   val settings=SettingsStore(Files.createTempDirectory("receive-backpressure")).values
   val config=PortPreferences.defaults("Simply(KISS)").apply {
    setProperty("name","Burst receiver");setProperty("transport","tcp");setProperty("endpoint","127.0.0.1:${server.localPort}")
    listOf("transmit","rf_to_is","is_to_rf","digipeater","beacon","messages","objects").forEach {setProperty(it,"false")}
   }
   RadioPorts("N0CALL-1",settings,listOf(config),this,{_,direction,_->if(direction=="RX")Thread.sleep(2)}).use {radio->
    withContext(Dispatchers.IO){server.accept()}.use {socket->
     withTimeout(5000){radio.statuses.first {it.any {it.connected}}}
     val packets=(0 until 400).map {index->RadioPacket.parse("Q%05d>APRS:!4912.00N/12254.00W>Position".format(index))!!}
     socket.getOutputStream().write(packets.flatMap {Kiss.encode(it,0).asIterable()}.toByteArray())
     socket.getOutputStream().flush()
     withTimeoutOrNull(8000){radio.stations.first {it.size==packets.size}}
     assertEquals(packets.size,radio.stations.value.size,"The receive queue lost valid positions during a burst")
     assertEquals(packets.map {it.source}.toSet(),radio.stations.value.map {it.callsign}.toSet())
     assertTrue(radio.statuses.value.all {it.transmitted==0L && it.dropped==0L})
    }
   }
  }
 }
}
