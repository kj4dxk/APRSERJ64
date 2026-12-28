// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import kotlinx.coroutines.flow.MutableStateFlow
import org.aprsfoundation.core.*
import kotlinx.serialization.json.*

data class StationMetadata(val call:String,val time:Long,val rf:Boolean,val messageCapable:Boolean,val platform:String,val frequency:AprsFrequency?,val direct:Boolean=false,val igate:Boolean=false,val telemetry:Boolean=false,val status:Boolean=false,val frequencyIssue:Boolean=false,val weather:Boolean=false,val path:String="")
class StationViews(private val home:java.nio.file.Path?=null,private val setting:(String)->String?={null}) {
 private val directTimes=linkedMapOf<String,Long>()
 private val igateTimes=linkedMapOf<String,Long>()
 private var platformKey: Pair<String?,String?>? = null
 private var custom = emptyMap<String,String>()
 private var customCatalog: DeviceCatalog? = null
 private fun platform(destination:String,payload:String):String {
  val key = setting("platforms.entries") to setting("platforms.file")
  if (key != platformKey) {
   platformKey = key
   custom = names(key.first ?: "[]").associate { it.substringBefore('=') to it.substringAfter('=') }
   customCatalog = key.second?.takeIf { it.isNotBlank() }?.let { file -> home?.resolve(file) }?.let { path ->
    runCatching { require(java.nio.file.Files.size(path)<=2_000_000);DeviceCatalog.fromCustomJson(java.nio.file.Files.readString(path)) }.getOrNull()
   }
  }
  return custom.entries.filter { destination.startsWith(it.key) }.maxByOrNull { it.key.length }?.value
   ?: (customCatalog ?: DeviceRegistry.catalog).identify(destination,payload)
   ?: if (payload.startsWith('`') || payload.startsWith('\'')) "Mic-E" else StationCapabilities.platform(destination)
 }

 val stations=MutableStateFlow<Map<String,StationMetadata>>(emptyMap())
 @Synchronized fun receive(port:String,line:String,time:Long=System.currentTimeMillis(),rf:Boolean=port!="APRS-IS") {
  val outer=RadioPacket.parse(line,receiveOnly=true)?:return
  val p=outer.content(receiveOnly=true)?:return
  val local=rf && AprsSpatial.heardOnRadio(outer)
  val direct=local && AprsSpatial.directlyHeard(outer)
  val lifetime=(setting("radio.heard_seconds")?.toLongOrNull()?:1800)*1000
  directTimes.entries.removeAll {time-it.value>lifetime};igateTimes.entries.removeAll {time-it.value>lifetime}
  if(direct)directTimes[p.source]=time
  p.path.indexOfFirst {it in listOf("qAR","qAr","qAO","qAo")}.takeIf {it>=0}?.let {index->p.path.getOrNull(index+1)?.let {igateTimes[it]=time}}
  while(directTimes.size>5000)directTimes.remove(directTimes.keys.first());while(igateTimes.size>5000)igateTimes.remove(igateTimes.keys.first())
  val s=AprsProtocol.parse(line,time)
  val call=s?.callsign?:p.source
  val previous=stations.value[call]
  val metadata=StationMetadata(call,time,local || previous?.rf==true,
   StationCapabilities.messageCapable(p.payload) || previous?.messageCapable==true,
   platform(p.destination,p.payload),
   s?.let {StationCapabilities.frequency(it.comment)}?:previous?.frequency,
   call in directTimes,
   call in igateTimes,
   AprsObservations.telemetry(line,time)!=null || previous?.telemetry==true,
   p.payload.startsWith('>') || previous?.status==true,
   s?.comment?.let {"MHz" in it && (StationCapabilities.frequency(it)==null || StationCapabilities.frequency(it)?.tone==null)}?:previous?.frequencyIssue?:false,
   AprsObservations.weather(line,time)!=null || previous?.weather==true,p.path.joinToString(","))
  stations.value=(stations.value.filterValues {time-it.time<86400000}.mapValues {(key,value)->value.copy(direct=key in directTimes,igate=key in igateTimes)}+ (call to metadata)).entries.toList().takeLast(5000).associate {it.toPair()}
 }
}

internal fun stationKind(station:AprsStation,kind:String,metadata:Map<String,StationMetadata>,objects:Set<String>)=when(kind) {
 "weather"->station.symbol=='_' || metadata[station.callsign]?.weather==true;"moving"->(AprsSpatial.details(station).speedKnots?:0.0)>0
 "objects"->station.callsign in objects;"rf"->metadata[station.callsign]?.rf==true
 "message-capable"->metadata[station.callsign]?.messageCapable==true;"frequency"->metadata[station.callsign]?.frequency!=null
 "frequency-issues"->metadata[station.callsign]?.frequencyIssue==true;"telemetry"->metadata[station.callsign]?.telemetry==true
 "status"->metadata[station.callsign]?.status==true;"altitude"->AprsSpatial.details(station).altitudeMeters!=null
 "direct-rf"->metadata[station.callsign]?.direct==true;"igates"->metadata[station.callsign]?.igate==true
 "ambiguous"->station.ambiguityDigits>0;"mic-e"->station.micEStatus!=null;else->true
}
