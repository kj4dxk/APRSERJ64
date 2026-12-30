// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.nio.file.Files
import java.util.Properties
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.aprsfoundation.core.AprsEndpoint

internal class LegacyLogin(val call:String, val pass:String, val endpoint:String?, val latitude:Double?, val longitude:Double?, val receiveOnly:Boolean,val altitudeMeters:Double?=null)

internal fun readLegacyRoot(path:Path):Element {
    require(Files.size(path) in 1..32L*1024*1024) { "Choose an APRSIS32 XML file under 32 MB." }
    val factory=DocumentBuilderFactory.newInstance().apply {
        setFeature("http://apache.org/xml/features/disallow-doctype-decl",true)
        isXIncludeAware=false
        isExpandEntityReferences=false
    }
    val root=Files.newInputStream(path).use { factory.newDocumentBuilder().parse(it).documentElement }
    require(root.tagName=="APRSISCE") { "Choose an APRSIS32 configuration XML file." }
    return root
}

internal fun readLegacyLogin(path:Path)=readLegacyLogin(readLegacyRoot(path))
private fun readLegacyLogin(root:Element):LegacyLogin {
    fun field(name:String):String? {
        val nodes=root.getElementsByTagName(name)
        return (0 until nodes.length).map {nodes.item(it) as Element}.firstOrNull {it.parentNode==root}?.textContent?.trim()?.ifEmpty {null}
    }
    val call=ConnectionSetup.normalizedCall(field("CallSign").orEmpty())
    val password=field("Password").orEmpty()
    require(ConnectionSetup.problem(call,"-1")==null) { "This XML has no usable station callsign." }
    val receiveOnly=password.isEmpty() || password=="-1" || field("APRSIS.XmitEnabled")=="0" || ConnectionSetup.problem(call,password)!=null

    val endpoint=field("APRSISPort")?.removePrefix("@")?.takeIf {runCatching { AprsEndpoint.parse(it) }.isSuccess}
    val lat=field("Latitude")?.toDoubleOrNull()?.takeIf {it in -90.0..90.0}
    val lon=field("Longitude")?.toDoubleOrNull()?.takeIf {it in -180.0..180.0}
    val altitude=field("Altitude")?.toDoubleOrNull()?.takeIf {it.isFinite()}
    return LegacyLogin(call,if(receiveOnly)"-1" else password,endpoint,lat,lon,receiveOnly,altitude)
}

internal class LegacyImport(val file:Path,val login:LegacyLogin,val changes:Map<String,String>,
    val ports:List<Properties>,val objects:List<Properties>,val notes:List<String>)

internal fun legacyFile(input:Path):Path {
    if(!Files.isDirectory(input))return input
    val files=Files.list(input).use { stream -> stream.filter { Files.isRegularFile(it) &&
        it.fileName.toString().lowercase() in setOf("aprsis32.xml","aprsisce.xml") }.toList() }
    return files.singleOrNull() ?: error("Choose one APRSIS32.xml or APRSISCE.xml file inside this folder.")
}

internal fun previewLegacy(input:Path,existing:List<Properties>,entities:List<Properties>):LegacyImport {
    val file=legacyFile(input)
    val root=readLegacyRoot(file)
    val login=readLegacyLogin(root)
    val notes=mutableListOf<String>()
    val changes=linkedMapOf<String,String>()
    fun field(name:String):String? {
        val nodes=root.getElementsByTagName(name)
        return (0 until nodes.length).map {nodes.item(it)}.firstOrNull {it.parentNode==root}
            ?.textContent?.trim()?.takeIf {it.isNotEmpty()}
    }
    if(login.endpoint==null)notes.add("Keep current server. Verify it before connecting.")
    if(login.receiveOnly)notes.add("Receive only. Check passcode and transmit settings.")
    if(login.latitude==null || login.longitude==null)notes.add("No valid coordinate pair. Check your position.")
    if(field("Enables.APRSIS")=="0")notes.add("APRS-IS was off. Save & connect explicitly turns it on.")
    for((tag,key) in mapOf("Screen.Tracks" to "display.trails","Beacon.CourseSpeed" to "beacon.course_speed",
        "Beacon.Altitude" to "beacon.altitude","Beacon.Comment" to "beacon.comment_enabled",
        "Beacon.Compressed" to "beacon.compressed","Beacon.Why" to "beacon.include_reason",
        "Status.Timestamp" to "status.timestamp","Status.GridSquare" to "status.grid")){
        field(tag)?.let {if(it=="0"||it=="1")changes[key]=(it=="1").toString() else notes.add("Skipped "+tag)}
    }
    if(field("Enables.Beacons")=="0")changes["beacon.enabled"]="false"
    if(field("APRSIS.BeaconingEnabled")=="0")changes["beacon.internet"]="false"
    if(field("Status.Enabled")=="0")changes["status.enabled"]="false"
    field("View.Metric.Distance")?.let {if(it in listOf("0","1"))changes["display.units"]=if(it=="1")"metric" else "imperial"}
    field("Stations.MaxAge")?.toIntOrNull()?.takeIf {it in 1..1440}?.let {changes["display.maximum_age_minutes"]=it.toString()}
    field("Status.Interval")?.toIntOrNull()?.takeIf {it in 1..1440}?.let {changes["status.interval_seconds"]=(it*60).toString()}
    field("Status.Text")?.takeIf {it.length<=200 && it.all {c->c.code in 32..126}}?.let {changes["status.text"]=it}
    field("Comment")?.let {
        if(it.length<=120 && it.all {c->c.code in 32..126}){
            changes["beacon.comments"]=encodedNames(listOf(it));changes["beacon.selected_comment"]="0"
        }else notes.add("Skipped unsupported comment")
    }
    val table=field("Symbol.Table")?.singleOrNull()
    val code=field("Symbol.Symbol")?.singleOrNull()
    if(table!=null && table in "/\\0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ" && code!=null && code.code in 33..126){
        changes["beacon.symbol_table"]=table.toString();changes["beacon.symbol"]=code.toString()
    }else notes.add("Verify station symbol")
    field("Filter")?.let {
        if(it.length<=200 && it.all {c->c.code in 32..126} && it.split(' ').none {term->term.startsWith("filter",true)})
            changes["operating.custom_filter"]=it
        else notes.add("Review APRS-IS filter manually")
    }
    val devices=runCatching {readLegacyPorts(root)}.getOrElse {notes.add("Import ports and objects manually");LegacyPorts(emptyList(),emptyList())}
    notes.addAll(devices.skipped.map {"Unsupported: "+it.take(60)})
    fun additions(saved:List<Properties>,incoming:List<Properties>):List<Properties>{
        val used=saved.map {it.getProperty("name").uppercase()}.toMutableSet()
        return incoming.filter {entry->
            val name=entry.getProperty("name")
            if(used.size>=32 || !used.add(name.uppercase())){notes.add("Skipped duplicate or over limit: "+name);false}
            else {entry.setProperty("enabled","false");true}
        }
    }
    val ports=additions(existing,devices.ports)
    val objects=additions(entities,devices.objects)
    return LegacyImport(file,login,changes,ports,objects,notes)
}

class LegacySelection(val values:Map<String,String>,val ports:List<Properties>,val objects:List<Properties>)
