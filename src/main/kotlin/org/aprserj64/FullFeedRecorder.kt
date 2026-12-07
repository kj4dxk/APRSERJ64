// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.io.EOFException
import java.net.Socket
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption.*
import java.sql.DriverManager
import java.util.Properties
import org.aprsfoundation.core.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.concurrent.thread

internal fun feedMode(document: org.tomlj.TomlTable?): String =
    document?.getString("logging.full_feed_mode") ?: when (document?.getBoolean("logging.full_feed")) {
        true -> "on"
        false -> "off"
        null -> "callsign default"
    }

internal fun recordFullFeed(mode: String, call: String): Boolean = when (mode) {
    "on" -> true
    "callsign default" -> call.substringBefore('-').equals("KJ4DXK", ignoreCase = true) && AprsProtocol.validCallsign(call.uppercase())
    else -> false
}

/** One archive writer per portable folder, including when the unattended worker is running. */
internal class FullFeedRecorder(private val home: Path) : AutoCloseable {
    private data class Config(val call: String, val endpoint: AprsEndpoint, val adapter: String)
    private var config: Config? = null
    private var worker: Thread? = null
    @Volatile private var activeSocket: Socket? = null
    val status = MutableStateFlow("Off")

    @Synchronized fun configure(p: Properties, demo: Boolean = false) {
        val call = p.getProperty("callsign","").trim().uppercase()
        val enabled = !demo && recordFullFeed(p.getProperty("logging.full_feed_mode","callsign default"),call)
        val next = if (enabled && AprsProtocol.validCallsign(call)) Config(if ('-' in call) call.substringBefore('-') else "$call-15",
            AprsEndpoint.parse(p.getProperty("logging.full_feed_endpoint"),10152), p.getProperty(NetworkResource.APRS_IS.key,AUTO_ADAPTER)) else null
        if (config != next) {
            close()
            config = next
            if (next != null) worker = thread(name="APRS-IS archive", isDaemon=true) { run(next) }
        }
        if (enabled && next == null) status.value = "Waiting for a valid station callsign"
        if (!enabled) status.value = "Off"
    }

    private fun run(c: Config) {
        val current = Thread.currentThread()
        var delay = 1000L
        while (!current.isInterrupted) {
            try {
                FileChannel.open(home.resolve("data/full-feed.lock"), CREATE, WRITE).use { channel ->
                    val lock = channel.tryLock()
                    if (lock == null) {
                        status.value = "Another recorder owns this archive"
                        Thread.sleep(2000)
                    } else lock.use {
                        status.value = "Connecting to ${c.endpoint.host}:${c.endpoint.port}"
                        NetworkRoutes { c.adapter }.use { routes ->
                            routes.connect(c.endpoint, NetworkResource.APRS_IS).use { socket ->
                                activeSocket = socket
                                if (current.isInterrupted) return
                                socket.soTimeout = 90_000
                                capture(socket,c) { n ->
                                    delay = 1000
                                    status.value = "Recording · $n frames this connection"
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (current.isInterrupted || e is InterruptedException) return
                status.value = "${e.message ?: e.javaClass.simpleName} · retry in ${delay/1000}s"
                try { Thread.sleep(delay) } catch (_: InterruptedException) { return }
                delay = (delay * 2).coerceAtMost(60_000)
            } finally { activeSocket = null }
        }
    }

    private fun capture(socket: Socket, c: Config, committed: (Long)->Unit) {
        val input = socket.getInputStream().buffered(65536)
        // Split on LF only, preserving embedded CR and non-text payloads.
        val line = java.io.ByteArrayOutputStream(256)
        fun next(onIdle: () -> Unit = {}): ByteArray {
            line.reset()
            while (true) {
                val b = try { input.read() } catch (e: java.net.SocketTimeoutException) { onIdle(); if (socket.soTimeout >= 90000) throw e; continue }
                if (b < 0) throw EOFException("Full feed disconnected")
                if (b == 10) break
                line.write(b)
            }
            val raw = line.toByteArray()
            return if (raw.lastOrNull() == 13.toByte()) raw.copyOf(raw.size-1) else raw
        }
        val greeting = next()
        socket.getOutputStream().write("user ${c.call} pass -1 vers APRSERJ64 ${AppVersion.value}\r\n".toByteArray(Charsets.US_ASCII))
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${home.resolve("aprs-is-feed.sqlite")}").use { db ->
            db.createStatement().use { st ->
                st.execute("pragma journal_mode=WAL")
                st.execute("pragma synchronous=NORMAL")
                st.execute("create table if not exists sessions(id integer primary key,host text not null,port integer not null,started_ms integer not null,ended_ms integer)")
                st.execute("create table if not exists frames(id integer primary key,session_id integer not null,received_ms integer not null,raw blob not null)")
                st.execute("create index if not exists frames_time on frames(received_ms)")
                st.execute("""create view if not exists packets as
                    with envelope as (select *,instr(raw,x'3e') as gt,instr(raw,x'3a') as sep from frames where substr(raw,1,1) != x'23')
                    select id,session_id,received_ms,raw,case when gt>1 and sep>gt then cast(substr(raw,1,gt-1) as text) end as source,
                    case when sep>gt and gt>1 then substr(raw,sep+1,1) end as data_type from envelope""")
            }
            db.prepareStatement("insert into sessions(host,port,started_ms) values(?,?,?)").use {
                it.setString(1,c.endpoint.host); it.setInt(2,c.endpoint.port); it.setLong(3,System.currentTimeMillis()); it.executeUpdate()
            }
            val sid = db.createStatement().use { st -> st.executeQuery("select last_insert_rowid()").use { it.next(); it.getLong(1) } }
            db.autoCommit = false
            try {
                db.prepareStatement("insert into frames(session_id,received_ms,raw) values(?,?,?)").use { insert ->
                    var total = 0L
                    var pending = 0
                    var last = System.nanoTime()
                    fun flush() {
                        if (pending == 0) return
                        insert.executeBatch()
                        db.commit()
                        total += pending
                        pending = 0
                        last = System.nanoTime()
                        committed(total)
                    }
                    socket.soTimeout = 1000
                    var lastFrame = System.nanoTime()
                    var bytes = greeting
                    while (true) {
                        insert.setLong(1,sid); insert.setLong(2,System.currentTimeMillis()); insert.setBytes(3,bytes); insert.addBatch()
                        pending++
                        if (pending >= 512 || System.nanoTime()-last >= 1_000_000_000) flush()
                        try { bytes = next {
                            flush()
                            if (System.nanoTime()-lastFrame > 90_000_000_000L) throw EOFException("Full feed timed out")
                        }; lastFrame = System.nanoTime() } catch (e: java.io.IOException) { flush(); throw e }
                    }
                }
            } finally {
                db.rollback()
                db.prepareStatement("update sessions set ended_ms=? where id=?").use {
                    it.setLong(1,System.currentTimeMillis()); it.setLong(2,sid); it.executeUpdate()
                }
                db.commit()
            }
        }
    }

    @Synchronized override fun close() {
        worker?.interrupt()
        runCatching { activeSocket?.close() }
        worker?.join()
        worker = null
        config = null
        status.value = "Off"
    }
}

/** Read only the capture settings. Opening the interactive settings store here could overwrite GUI edits. */
internal fun unattendedFeed(home: Path) {
    val path = home.resolve("settings.toml")
    FullFeedRecorder(home).use { recorder ->
        var modified: java.nio.file.attribute.FileTime? = null
        while (true) {
            try {
                val time = java.nio.file.Files.getLastModifiedTime(path)
                if (time != modified) {
                    val toml = org.tomlj.Toml.parse(path)
                    require(!toml.hasErrors())
                    val p = Properties()
                    p.setProperty("logging.full_feed_mode",feedMode(toml))
                    p.setProperty("callsign",toml.getString("aprs.callsign").orEmpty())
                    p.setProperty("logging.full_feed_endpoint",toml.getString("logging.full_feed_endpoint") ?: AdditionalPreferences.fields.first { it.key == "logging.full_feed_endpoint" }.default)
                    toml.getString(NetworkResource.APRS_IS.key)?.let { p.setProperty(NetworkResource.APRS_IS.key,it) }
                    recorder.configure(p)
                    modified = time
                }
            } catch (e: Exception) { System.err.println("Archive settings: ${e.message}") }
            Thread.sleep(3000)
        }
    }
}
