// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.nio.file.Path
import java.sql.DriverManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.aprsfoundation.core.*

internal fun archiveRadiusMeters(text:String, miles:Boolean):Double? {
    if (text.trim()=="∞") return Double.POSITIVE_INFINITY
    val value=text.trim().toDoubleOrNull() ?: return null
    return (value * if(miles) 1609.344 else 1000.0).takeIf { it.isFinite() && it>0 }
}

/** Incremental session-local index. Release the SQLite read transaction between bounded batches. */
internal class FeedPositionIndex(private val path:Path) {
    private val mutex=Mutex()
    private val latest=mutableMapOf<String,AprsStation>()
    private var cursor=0L
    private var cursorTime=0L

    suspend fun within(center:MapLocation?,radius:Double):List<AprsStation> = mutex.withLock {
        require(radius>0 && (radius.isInfinite() || center!=null))
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${path.toUri().toASCIIString()}?mode=ro").use { db ->
            val end=db.createStatement().use { it.executeQuery("SELECT coalesce(max(id),0) FROM frames").use {r->r.next();r.getLong(1)} }
            if(cursor>0) {
                val same=db.prepareStatement("SELECT received_ms FROM frames WHERE id=?").use { q->
                    q.setLong(1,cursor);q.executeQuery().use {it.next() && it.getLong(1)==cursorTime}
                }
                if(!same) {latest.clear();cursor=0}
            }
            db.prepareStatement("SELECT id,received_ms,raw FROM frames WHERE id>? AND id<=? ORDER BY id LIMIT 1024").use { q ->
                while(cursor<end) {
                    currentCoroutineContext().ensureActive()
                    q.setLong(1,cursor); q.setLong(2,end)
                    val batch=q.executeQuery().use {rows->buildList {
                        while(rows.next()) add(Triple(rows.getLong(1),rows.getLong(2),rows.getBytes(3)))
                    }}
                    if(batch.isEmpty()) break
                    for((id,time,raw) in batch) {
                        val line=raw.toString(Charsets.ISO_8859_1)
                        val station=AprsProtocol.parse(line,time)
                        if(station!=null) {
                            // Items and objects have map positions but are not callsigns heard at those positions.
                            val content=RadioPacket.parse(line,receiveOnly=true)?.content(receiveOnly=true)
                            if(content!=null && content.payload.firstOrNull() !in listOf(';',')',':') &&
                                content.source==station.callsign && (latest[station.callsign]?.heardAtMillis ?: Long.MIN_VALUE)<=time)
                                latest[station.callsign]=station
                        }
                        cursor=id;cursorTime=time
                    }
                }
            }
        }
        if(radius.isInfinite()) return@withLock latest.values.toList()
        val origin=AprsFix(requireNotNull(center).latitude,center.longitude,0)
        latest.values.filter {AdaptiveBeaconPolicy.distance(origin,AprsSpatial.fix(it))<=radius}
    }
}

internal class ArchiveStationMap(home:Path,private val scope:CoroutineScope) {
    private val index=FeedPositionIndex(home.resolve("aprs-is-feed.sqlite"))
    val stations=MutableStateFlow<List<AprsStation>>(emptyList())
    val status=MutableStateFlow("")
    var lastRadius:Double?=null
        private set
    private var job:Job?=null
    private var revision=0L

    @Synchronized fun show(center:MapLocation?,radius:Double) {
        val request=++revision
        job?.cancel()
        lastRadius=radius
        status.value="Reading archived positions…"
        job=scope.launch(Dispatchers.IO) {
            try {
                val result=index.within(center,radius)
                synchronized(this@ArchiveStationMap) {
                    if(request==revision) {
                        stations.value=result
                        status.value="${result.size} archived callsigns selected for the main map."
                    }
                }
            } catch(e:CancellationException) {throw e}
            catch(e:Exception) {
                synchronized(this@ArchiveStationMap) {
                    if(request==revision) status.value="Could not read archive positions: ${e.message}"
                }
            }
        }
    }

    @Synchronized fun clear() {
        revision++
        job?.cancel()
        stations.value=emptyList()
        status.value="Archived stations cleared from the map."
    }
}
