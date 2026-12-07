// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.net.ServerSocket
import java.nio.file.Files
import java.sql.DriverManager
import java.util.Properties
import kotlin.test.*

class FullFeedRecorderTest {
    @Test fun callsignDefaultTracksIdentityAndPreservesOverrides() {
        val home = Files.createTempDirectory("feed-default")
        val store = SettingsStore(home)
        val mode = store.values.getProperty("logging.full_feed_mode")
        assertEquals("callsign default",mode)
        for (call in listOf("kj4dxk","KJ4DXK-13")) assertTrue(recordFullFeed(mode,call))
        for (call in listOf("","N0TEST-13","KJ4DXKX")) assertFalse(recordFullFeed(mode,call))
        for ((legacy,expected) in listOf(true to "on",false to "off")) {
            val root = Files.createTempDirectory("feed-legacy")
            Files.writeString(root.resolve("settings.toml"),"[logging]\nfull_feed = $legacy\n")
            val migrated = SettingsStore(root)
            assertEquals(expected,migrated.values.getProperty("logging.full_feed_mode"))
            assertEquals(legacy,recordFullFeed(expected,"KJ4DXK-13"))
            migrated.values.setProperty("logging.full_feed_mode","callsign default")
            migrated.save()
            assertEquals(mode,SettingsStore(root).values.getProperty("logging.full_feed_mode"))
        }
    }

    @Test fun capturesExactBytesRetriesAndAllowsConcurrentReadOnlyQueries() {
        val home = Files.createTempDirectory("aprs-feed-test")
        PortableHome.prepare(home)
        val file = home.resolve("aprs-is-feed.sqlite")
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 8000
            val prefs = Properties().apply {
                setProperty("callsign","N0TEST-2")
                setProperty("logging.full_feed_endpoint","127.0.0.1:${server.localPort}")
            }
            FullFeedRecorder(home).use { recorder ->
                recorder.configure(prefs)
                assertFalse(Files.exists(file))
                prefs.setProperty("logging.full_feed_mode","on")
                recorder.configure(prefs)
                val bytes = "N0TEST>APRS:".toByteArray() + byteArrayOf(0x60,0xff.toByte(),0,13,65)
                server.accept().use { client ->
                    client.soTimeout = 5000
                    val output = client.getOutputStream()
                    output.write("# hello\r\n".toByteArray())
                    assertTrue(client.getInputStream().bufferedReader().readLine().startsWith("user N0TEST pass -1 vers APRSERJ64 "))
                    repeat(2) { output.write(bytes); output.write(byteArrayOf(13,10)) }
                    output.write("malformed\r\n".toByteArray())
                    val deadline = System.nanoTime()+5_000_000_000L
                    while (recorder.status.value != "Recording · 4 frames this connection" && System.nanoTime()<deadline) Thread.sleep(25)
                    DriverManager.getConnection("jdbc:sqlite:${file.toUri()}?mode=ro").use { db ->
                        db.createStatement().use { st ->
                            st.executeQuery("select source,raw from packets order by id").use { rows ->
                                repeat(2) { assertTrue(rows.next()); assertEquals("N0TEST",rows.getString(1)); assertContentEquals(bytes,rows.getBytes(2)) }
                                assertTrue(rows.next()); assertNull(rows.getString(1)); assertFalse(rows.next())
                            }
                            assertFailsWith<java.sql.SQLException> { st.execute("delete from frames") }
                        }
                    }
                }
                server.accept().use { client ->
                    client.soTimeout = 5000
                    client.getOutputStream().write("# reconnect\r\n".toByteArray())
                    assertNotNull(client.getInputStream().bufferedReader().readLine())
                    prefs.setProperty("logging.full_feed_mode","off")
                    recorder.configure(prefs)
                    assertEquals(-1,client.getInputStream().read())
                    assertEquals("Off",recorder.status.value)
                }
            }
        }
    }
}
