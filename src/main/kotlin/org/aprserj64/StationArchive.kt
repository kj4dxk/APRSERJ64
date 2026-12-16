// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import java.nio.file.*
import java.sql.DriverManager
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import org.aprsfoundation.core.*

internal fun stationVisibleAt(heard:Long,started:Long,now:Long,minutes:Long):Boolean {
 val limit=minutes*60_000
 val lifetime=if(started-heard>=limit) 2*limit else limit
 return now-heard in 0 until lifetime
}

class StationArchive(private val home: Path,parent: CoroutineScope,private val setting: (String)->String): AutoCloseable {
 val objects=MutableStateFlow<Set<String>>(emptySet())
 val weather=MutableStateFlow<Map<String,AprsWeather>>(emptyMap())
 val telemetry=MutableStateFlow<Map<String,List<TelemetrySample>>>(emptyMap())
 val definitions=MutableStateFlow<Map<String,Map<String,TelemetryDefinition>>>(emptyMap())
 val bulletins=MutableStateFlow<List<AprsBulletin>>(emptyList())
 val revision=MutableStateFlow(0L)
 val status=MutableStateFlow("")
 val dropped=MutableStateFlow(0L)
 private val lock=Any()
 private val trackLog=TrackLog(home,setting)
 private val db=DriverManager.getConnection("jdbc:sqlite:${home.resolve("data/stations.sqlite")}")
 private data class Input(val packet:String,val time:Long,val received:Boolean)
 private val input=Channel<Input>(2048)
 // Archive replay must respect changes to our local WX identity without deleting packet history.
 private val weatherCutoffs=mutableMapOf<String,Long>()
 private val positions=LinkedHashMap<String,AprsStation>()
 val startedAt=System.currentTimeMillis()
 private val worker: Job
 init {
  synchronized(lock) {db.createStatement().use {it.execute("PRAGMA journal_mode=WAL");it.execute("PRAGMA busy_timeout=5000")
   it.execute("CREATE TABLE IF NOT EXISTS tracks(id INTEGER PRIMARY KEY,call TEXT,time INTEGER,lat REAL,lon REAL)")
   it.execute("CREATE INDEX IF NOT EXISTS track_call ON tracks(call,time)")
   it.execute("CREATE TABLE IF NOT EXISTS observations(id INTEGER PRIMARY KEY,time INTEGER,packet TEXT)")
  }
  db.createStatement().use {s->
   s.execute("CREATE TABLE IF NOT EXISTS weather_cutoffs(call TEXT PRIMARY KEY, through_time INTEGER NOT NULL)")
   s.executeQuery("SELECT call,through_time FROM weather_cutoffs").use {rows->
    while(rows.next()) weatherCutoffs[rows.getString(1)]=rows.getLong(2)
   }
  }
  db.createStatement().use {s->s.executeQuery("SELECT time,packet FROM observations ORDER BY id").use {r->while(r.next()) decode(r.getString(2),r.getLong(1))}}
  loadPositions()
  }
  worker=parent.launch(Dispatchers.IO) {
   for(first in input) {
    // Commit available records together; never delay a quiet feed waiting for a full batch.
    val batch=ArrayList<Input>(100);batch.add(first)
    while(batch.size<100) {val next=input.tryReceive().getOrNull()?:break;batch.add(next)}
    synchronized(lock) {
     db.autoCommit=false
     try {batch.forEach {(line,time,received)->ingest(line,time,received)};db.commit()}
     catch(_:Exception) {db.rollback();dropped.value+=batch.size;status.value="Unable to store station history; check free disk space"}
     finally {db.autoCommit=true}
    }
   }
  }
 }
 fun offer(line: String,time: Long=System.currentTimeMillis(),received:Boolean=true) {
  if(!input.trySend(Input(line,time,received)).isSuccess) dropped.value++
 }
 private fun loadPositions() {
  val cutoff=startedAt-2L*1440*60000
  db.autoCommit=false
  try {
   db.createStatement().use {s->
    val exists=s.executeQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='last_positions'").use {it.next()}
    s.execute("CREATE TABLE IF NOT EXISTS last_positions(call TEXT PRIMARY KEY,time INTEGER NOT NULL,lat REAL,lon REAL,packet TEXT)")
    s.execute("CREATE INDEX IF NOT EXISTS last_position_time ON last_positions(time)")
    if(!exists) {
     // Older profiles recorded coordinates without the original position packet.
     s.executeUpdate("""INSERT INTO last_positions(call,time,lat,lon)
       SELECT call,time,lat,lon FROM (SELECT *,row_number() OVER(PARTITION BY call ORDER BY time DESC,id DESC) AS rank
       FROM tracks WHERE time BETWEEN $cutoff AND $startedAt) WHERE rank=1 ORDER BY time DESC LIMIT 10000""")
    }
    s.executeUpdate("DELETE FROM last_positions WHERE time NOT BETWEEN $cutoff AND $startedAt")
    s.executeQuery("SELECT * FROM (SELECT call,time,lat,lon,packet FROM last_positions ORDER BY time DESC LIMIT 10000) ORDER BY time").use {rows->
     while(rows.next()){
      val call=rows.getString(1)
      val time=rows.getLong(2)
      val packet=rows.getString(5)
      val station=if(packet!=null) AprsProtocol.parse(packet,time)
        else if(call !in objects.value) AprsStation(call,rows.getDouble(3),rows.getDouble(4),'/','/',"",time) else null
      if(station!=null) positions[call]=station
     }
    }
   }
   db.commit()
  } catch(e:Exception){db.rollback();throw e} finally {db.autoCommit=true}
 }
 fun lastPositions():List<AprsStation> = synchronized(lock){positions.values.toList()}
 private fun rememberPosition(station:AprsStation,line:String) {
  if((positions[station.callsign]?.heardAtMillis ?: Long.MIN_VALUE)>station.heardAtMillis) return
  db.prepareStatement("INSERT OR REPLACE INTO last_positions(call,time,lat,lon,packet) VALUES(?,?,?,?,?)").use {
   it.setString(1,station.callsign);it.setLong(2,station.heardAtMillis);it.setDouble(3,station.latitude)
   it.setDouble(4,station.longitude);it.setString(5,line);it.executeUpdate()
  }
  positions.remove(station.callsign)
  positions[station.callsign]=station
  if(positions.size>10000) positions.remove(positions.keys.first())
 }
 internal fun retireWeather(call:String) = synchronized(lock) {
  if(call.isBlank()) return@synchronized
  val cutoff=System.currentTimeMillis()
  weatherCutoffs[call]=cutoff
  weather.value=weather.value-call
  try {
   db.prepareStatement("INSERT OR REPLACE INTO weather_cutoffs(call,through_time) VALUES(?,?)").use {
    it.setString(1,call)
    it.setLong(2,cutoff)
    it.executeUpdate()
   }
  } catch(e:java.sql.SQLException) {
   status.value="Unable to save weather label change for $call: "+e.message
  }
 }
 private fun decode(line: String,time: Long): Boolean {
  var observation=false
  val packet=RadioPacket.parse(line)
  if(packet?.payload?.firstOrNull() in listOf(';',')') || AprsMessages.parse(line)?.text?.startsWith(')')==true) AprsProtocol.parse(line,time)?.let {objects.value=(objects.value+it.callsign).toList().takeLast(2000).toSet();observation=true}
  AprsObservations.weather(line,time)?.let {report->
   val current=weather.value[report.call]
   if(time > (weatherCutoffs[report.call] ?: Long.MIN_VALUE) && (current==null || time>=current.time)) {
    weather.value=(weather.value.minus(report.call)+(report.call to report)).entries.toList().takeLast(1000).associate {it.toPair()}
   }
   observation=true
  }
  AprsObservations.telemetry(line,time)?.let {sample->telemetry.value=(telemetry.value+(sample.call to ((telemetry.value[sample.call].orEmpty()+sample).takeLast(300)))).entries.toList().takeLast(300).associate {it.toPair()};observation=true}
  AprsObservations.definition(line)?.let {d->definitions.value=(definitions.value+(d.call to (definitions.value[d.call].orEmpty()+(d.kind to d)))).entries.toList().takeLast(1000).associate {it.toPair()};observation=true}
  AprsObservations.bulletin(line,time)?.let {b->bulletins.value=(bulletins.value.filterNot {it.sender==b.sender && it.destination==b.destination}+b).takeLast(200);observation=true}
  return observation
 }
 private fun ingest(line: String,time: Long,received:Boolean)=synchronized(lock) {
  val observation=decode(line,time)
  val station=AprsProtocol.parse(line,time)
  station?.let {
   trackLog.record(it)
   val packet=RadioPacket.parse(line,receiveOnly=true)?.content(receiveOnly=true)
   if(received && packet?.source==it.callsign && packet.payload.firstOrNull() !in listOf(';',')',':')) rememberPosition(it,line)
  }
  if(observation) db.prepareStatement("INSERT INTO observations(time,packet) VALUES(?,?)").use {it.setLong(1,time);it.setString(2,line);it.executeUpdate()}
  if(setting("history.enabled").toBoolean()) station?.let {s->
   db.prepareStatement("INSERT INTO tracks(call,time,lat,lon) VALUES(?,?,?,?)").use {it.setString(1,s.callsign);it.setLong(2,time);it.setDouble(3,s.latitude);it.setDouble(4,s.longitude);it.executeUpdate()}
  }
  revision.value++
  if(revision.value%100==0L) db.createStatement().use {
   it.executeUpdate("DELETE FROM last_positions WHERE rowid IN (SELECT rowid FROM last_positions ORDER BY time DESC,rowid DESC LIMIT -1 OFFSET 10000)")
   it.executeUpdate("DELETE FROM tracks WHERE id <= (SELECT max(id)-${setting("history.maximum_points").toInt()} FROM tracks)")
   it.executeUpdate("DELETE FROM observations WHERE id <= (SELECT max(id)-10000 FROM observations)")
  }
 }
 suspend fun track(call: String): List<AprsFix> = withContext(Dispatchers.IO) {synchronized(lock) {
  db.prepareStatement("SELECT time,lat,lon FROM tracks WHERE call=? ORDER BY id DESC LIMIT ?").use {s->s.setString(1,call);s.setInt(2,setting("history.track_points").toInt());s.executeQuery().use {r->buildList {while(r.next()) add(AprsFix(r.getDouble(2),r.getDouble(3),r.getLong(1)))}.reversed()}}
 }}
 suspend fun latestGpx(call: String, save: Boolean): Path = withContext(Dispatchers.IO) {synchronized(lock) {
  val source=requireNotNull(trackLog.latestGpx(call)) {"No GPX recording for $call"}
  if(!save) source else {
   val folder=home.resolve("exports");Files.createDirectories(folder)
   val target=Files.createTempFile(folder,"gps-track-",".gpx")
   Files.copy(source,target,StandardCopyOption.REPLACE_EXISTING)
  }
 }}
 suspend fun export(call: String,format: String): Path {
  val points=track(call);require(points.isNotEmpty()) {"No recorded positions for this station"}
  return withContext(Dispatchers.IO) {
   val folder=home.resolve("exports");Files.createDirectories(folder)
   val path=Files.createTempFile(folder,"track-",if(format=="GPX") ".gpx" else ".csv")
   Files.writeString(path,if(format=="GPX") AprsServices.gpx(call,points) else "time,latitude,longitude\n"+points.joinToString("\n") {"${java.time.Instant.ofEpochMilli(it.timeMillis)},${it.latitude},${it.longitude}"});path
  }
 }
 suspend fun finish() {input.close();worker.join();synchronized(lock) {db.close()}}
 override fun close() {input.close();worker.cancel();synchronized(lock) {db.close()}}
}
