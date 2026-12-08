package org.aprserj64

import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlin.test.*

class PortDiagnosticsTest {
    @Test fun failedConnectionReportsOpeningAndRetryWithoutAReceivedPacket(): Unit = runBlocking {
        val endpoint=ServerSocket(0,1,InetAddress.getByName("127.0.0.1")).use {"127.0.0.1:${it.localPort}"}
        val config=PortConfig(PortPreferences.defaults("KISS").apply {
            setProperty("transport","tcp");setProperty("endpoint",endpoint)
        })
        val reports=java.util.concurrent.CopyOnWriteArrayList<String>()
        val retry=CompletableDeferred<Unit>()
        DevicePort(config,this,{fail("No packet should arrive")},{},diagnostic={line->
            reports.add(line);if("retry in" in line)retry.complete(Unit)
        }).use {
            withTimeout(5000){retry.await()}
            assertTrue(reports.any {"Opening" in it && endpoint in it})
            assertTrue(reports.any {"retry in" in it})
        }
    }
    @Test fun connectionLogIsNotAnInvalidPacketAndExportsAsAComment(): Unit = runBlocking {
        val directory=Files.createTempDirectory("monitor-diagnostics")
        PacketMonitor(directory,this).use {monitor->
            monitor.record("Test port","LOG","Opening COM12:57600")
            val entry=monitor.entries.value.single()
            assertFalse(entry.invalid)
            assertTrue(PacketStream("Test port","ALL").matches(entry))
            assertFalse(PacketStream("Other port","ALL").matches(entry))
            assertEquals("Test port connection log",PacketStream("Test port","LOG").title)
            assertTrue(Files.readString(monitor.export(listOf(entry))).startsWith("# "))
        }
    }
}
