package org.aprserj64

import java.nio.file.Path
import java.util.Properties
import org.w3c.dom.Element
import org.aprsfoundation.core.AprsEndpoint

internal data class LegacyPorts(val ports:List<Properties>,val skipped:List<String>,val objects:List<Properties> = emptyList(),val altitudeMeters:Double? = null)

internal fun readLegacyPorts(path:Path)=readLegacyPorts(readLegacyRoot(path))
internal fun readLegacyPorts(root:Element):LegacyPorts {
    val nodes=root.getElementsByTagName("RFPort")
    require(nodes.length<=1024){"Too many radio ports"}
    val imported=mutableListOf<Properties>();val skipped=mutableListOf<String>()
    for(index in 0 until nodes.length) {
        val element=nodes.item(index) as Element
        if(element.parentNode!=root)continue
        val name=element.getAttribute("Name").take(64).ifBlank {"Imported port ${index+1}"}
        try {
            fun fields(tag:String):List<String> {
                val values=element.getElementsByTagName(tag)
                return (0 until values.length).map {values.item(it)}.filter {it.parentNode==element}.map {it.textContent.trim()}
            }
            fun field(tag:String)=fields(tag).firstOrNull()
            val legacyProtocol=field("Protocol").orEmpty()
            val protocol=if(legacyProtocol=="CWOP") "APRS-IS feed" else legacyProtocol
            require(protocol in PortPreferences.protocols){"unsupported protocol"}
            val p=PortPreferences.defaults(protocol)
            p.setProperty("name",name)
            if(protocol=="APRS-IS feed")p.setProperty("service_call",root.getElementsByTagName("CallSign").item(0)?.textContent?.trim().orEmpty())
            val device=field("Device").orEmpty()
            if(device.startsWith('@')) {
                val endpoint=device.removePrefix("@")
                AprsEndpoint.parse(endpoint)
                p.setProperty("transport","tcp");p.setProperty("endpoint",endpoint)
            } else {
                val serial=Regex("(COM[0-9]+|/dev/[^:]+):(\\d+),([NOEMS]),([5-8]),(1(?:\\.5)?|2)",RegexOption.IGNORE_CASE).matchEntire(device)
                requireNotNull(serial){"unsupported device format"}
                p.setProperty("transport","serial");p.setProperty("device",serial.groupValues[1])
                p.setProperty("baud",serial.groupValues[2]);p.setProperty("serial_data_bits",serial.groupValues[4]);p.setProperty("serial_stop_bits",serial.groupValues[5])
                p.setProperty("serial_parity",mapOf("N" to "none","O" to "odd","E" to "even","M" to "mark","S" to "space").getValue(serial.groupValues[3].uppercase()))
            }
            val flags=mapOf("Enabled" to "enabled","XmitEnabled" to "transmit","ProvidesNMEA" to "provides_nmea","RFtoISEnabled" to "rf_to_is","IStoRFEnabled" to "is_to_rf","NoGateME" to "no_gate_me","BeaconingEnabled" to "beacon","BulletinObjectEnabled" to "objects","MessagesEnabled" to "messages")
            for((xml,key) in flags)field(xml)?.let {
                require(it in listOf("0","1")){"invalid enable flag"};p.setProperty(key,(it=="1").toString())
            }
            for((xml,key) in mapOf("BeaconPath" to "beacon_path","MessagePath" to "message_path"))
                field(xml)?.takeIf {it.isNotBlank()}?.let {p.setProperty(key,it)}
            require(fields("DigiXform").none {it.isNotBlank()}){ "digipeater transforms need manual migration" }
            fun command(value:String):String {
                val parts=value.split('!',limit=4)
                val raw=parts[0];val noCr=raw.endsWith('~');val input=if(noCr)raw.dropLast(1)else raw
                val text=StringBuilder();var i=0
                while(i<input.length) {
                    if(input[i]=='^' && i+1<input.length) {
                        val next=input[i+1]
                        when {
                            next=='^'->{text.append('^');i+=2}
                            next.isLetter()->{text.append((next.uppercaseChar().code-'A'.code+1).toChar());i+=2}
                            i+3<input.length && input.substring(i+1,i+4).all {it.isDigit()}->{text.append(input.substring(i+1,i+4).toInt().toChar());i+=4}
                            else->error("unsupported command escape")
                        }
                    } else {text.append(input[i]);i++}
                }
                if(!noCr && raw.isNotEmpty())text.append('\r')
                require('|' !in text && text.all {it.code in 0..255}){"unsupported command bytes"}
                val response=parts.getOrElse(1){"cmd:"}
                require('|' !in response){"unsupported command response"}
                parts.getOrNull(2)?.toDoubleOrNull()?.let {seconds->
                    require(seconds.isFinite() && seconds in 0.0..60.0){"unsupported command timeout"}
                    p.setProperty("command_timeout_ms",maxOf(p.getProperty("command_timeout_ms").toInt(),(seconds*1000).toInt()).toString())
                }
                val encoded=if(text.any {it.code !in 1..127}) "hex:"+text.map {it.code.toString(16).padStart(2,'0')}.joinToString(" ") else text.toString()
                return encoded+if(response.isEmpty())"" else "|$response"
            }
            for((xml,key) in mapOf("OpenCmd" to "open_commands","CloseCmd" to "close_commands"))
                p.setProperty(key,encodedNames(fields(xml).filterNot {it.startsWith(';')||it.startsWith('@')}.map(::command)))
            p.setProperty("notes","Imported from APRSIS32. Review device paths and radio routing before Apply.")
            PortConfig(p)
            imported.add(p)
        } catch(_:Exception) {skipped.add(name)}
    }
    val objects=readLegacyObjects(root,skipped)
    val altitude=root.getElementsByTagName("Altitude").let {nodes->(0 until nodes.length).map {nodes.item(it)}.firstOrNull {it.parentNode==root}?.textContent?.trim()?.toDoubleOrNull()?.takeIf {it.isFinite()}}
    return LegacyPorts(imported,skipped,objects,altitude)
}

private fun readLegacyObjects(root:Element,skipped:MutableList<String>):List<Properties> {
 val nodes=root.getElementsByTagName("Object");require(nodes.length<=1000){"At most 1000 objects can be imported"}
 return (0 until nodes.length).mapNotNull {index->
  val e=nodes.item(index) as Element
  if(e.parentNode!=root)return@mapNotNull null
  val name=e.getAttribute("Name")
  try {
   fun field(key:String):String?=e.getElementsByTagName(key).let {n->(0 until n.length).map {n.item(it)}.firstOrNull {it.parentNode==e}?.textContent?.trim()?.takeIf {it.isNotEmpty()}}
   val p=Properties();BeaconPreferences.entityFields.forEach {p.setProperty(it.key,it.default)}
   require(name.length in 3..9 && name==name.trim() && name.all {it.code in 32..126 && it !in "!_"})
   require(listOf("Weather","JT65","JS8Call","FT8").none {field(it)=="1"}) {"Specialized object requires manual migration"}
   p.setProperty("name",name)
   val lat=requireNotNull(field("Latitude")?.toDoubleOrNull());val lon=requireNotNull(field("Longitude")?.toDoubleOrNull())
   org.aprsfoundation.core.AprsFix(lat,lon,0)
   p.setProperty("latitude",lat.toString());p.setProperty("longitude",lon.toString())
   for((xml,key) in mapOf("Comment" to "comment","Table" to "symbol_table","Symbol" to "symbol","RFPath" to "rf_path"))field(xml)?.let {p.setProperty(key,it)}
   for((xml,key) in mapOf("Enabled" to "enabled","ISEnabled" to "internet","RFEnabled" to "radio","HHMMSS" to "time_only"))
    p.setProperty(key,(field(xml)=="1").toString())
   p.setProperty("alive",(field("Kill")!="1").toString())
   p.setProperty("kind",if(field("Item")=="1")"item" else "object")
   val interval=field("Interval")?.toLongOrNull() ?: 10L
   require(interval in 0..1440)
   p.setProperty("interval_seconds",(interval*60).coerceAtLeast(30).toString())
   if(interval==0L)p.setProperty("enabled","false")
   require(p.getProperty("symbol_table").single() in "/\\0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ" && p.getProperty("symbol").single().code in 33..126)
   require(p.getProperty("comment").length<=120 && p.getProperty("comment").all {it.code in 32..126})
   val path=p.getProperty("rf_path").split(',').filter {it.isNotBlank()};require(path.size<=8 && path.all {org.aprsfoundation.core.RadioPacket.address(it)})
   p
  } catch(_:Exception){skipped.add("Object: "+name);null}
 }
}
