// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import kotlinx.coroutines.launch
import org.aprserjui.SidebarPanel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class PacketStream(val port: String, val direction: String) {
    val title get()=when(direction){"ALL"->"$port traffic";"RAW"->"$port raw input";"RX"->"$port received";"LOG"->"$port connection log";else->"$port sent"}
    fun matches(entry: TrafficEntry)=entry.port==port && (direction=="ALL" || entry.direction==direction)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun PacketMonitorPanel(model:AppModel,modifier:Modifier=Modifier,stream:PacketStream?=null,
    openStream: ((PacketStream)->Unit)?=null,dismiss: ()->Unit) {
    val entries by model.monitor.entries.collectAsState()
    val feed by model.monitor.feedStatus.collectAsState()
    val serverMessages by model.serverMessages.collectAsState()
    var showServerMessages by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    var query by remember {mutableStateOf("")}
    var satellites by remember {mutableStateOf(false)}
    var category by remember {mutableStateOf("All")}
    var paused by remember {mutableStateOf<List<TrafficEntry>?>(null)}
    var result by remember {mutableStateOf("")}
    val ports by model.portStatuses.collectAsState()
    val displayed=(paused ?: entries).filter {(stream==null || stream.matches(it)) && (!satellites || it.satellite) && (it.packet.contains(query,true)||it.port.contains(query,true)) && when(category){"Connection logs"->it.direction=="LOG";"RF"->it.port!="APRS-IS";"Duplicates"->it.duplicate;"Invalid"->it.invalid;else->true}}
    SidebarPanel(stream?.title ?: "Packet monitor",modifier,onClose=dismiss) {
            Row {
                HelpField(UiHelp.field("Callsign, path or port"),query,{query=it},label={HelpText("Callsign, path or port")},modifier=Modifier.weight(1f),singleLine=true,fill=true)
                HelpTextButton(UiHelp.action(if(paused==null) "Pause display" else "Resume"),onClick={paused=if(paused==null) entries else null}) {HelpText(if(paused==null) "Pause display" else "Resume")}
                HelpButton(UiHelp.action("Export TNC2"),onClick={val snapshot=displayed.toList();scope.launch {result=runCatching {"Saved ${model.monitor.export(snapshot)}"}.getOrElse {"Export failed"}}}) {HelpText("Export TNC2")}
            }
            if(openStream!=null) {
                var menu by remember {mutableStateOf(false)}
                val savedPorts=(model.ports.map {it.getProperty("name")}+ports.map {it.name}).distinct()
                Box {
                    HelpTextButton(UiHelp.action("Open packet stream"),onClick={menu=true}) {HelpText("Open packet stream")}
                    DropdownMenu(menu,{menu=false}) {
                        (listOf("APRS-IS")+savedPorts).distinct().forEach {port->
                            listOf("ALL","RX","TX","LOG","RAW").forEach {direction->
                                val selected=PacketStream(port,direction)
                                HelpMenuItem(UiHelp.action(selected.title),onClick={menu=false;openStream(selected)}) {HelpText(selected.title)}
                            }
                        }
                    }
                }
            }
            Row {HelpCheckbox(UiHelp.action("Satellite paths only"),satellites,{satellites=it});HelpText("Satellite paths only",Modifier.padding(top=12.dp))}
            FlowRow {listOf("All","RF","Duplicates","Invalid","Connection logs").forEach {name->HelpTextButton(UiHelp.action(if(name==category)"[$name]" else name),onClick={category=name}){HelpText(if(name==category)"[$name]" else name)}}}
            if(satellites) HelpTextButton(UiHelp.action("Current ISS radio status"),onClick={java.awt.Desktop.getDesktop().browse(java.net.URI(model.settings.getProperty("services.satellite_status_url")))}) {HelpText("Current ISS radio status")}
            HelpText("$feed · ${displayed.size} packets",fontSize=12.sp)
            if(stream==null || stream.port=="APRS-IS") HelpTextButton("Show the latest APRS-IS server login responses and diagnostic comments. These are separate from station packets.",onClick={showServerMessages=!showServerMessages}) {HelpText(if(showServerMessages) "Hide server responses" else "Show server responses")}
            if(showServerMessages) Column(Modifier.heightIn(max=160.dp).verticalScroll(rememberScrollState())) {
                if(serverMessages.isEmpty()) HelpText("No APRS-IS server responses yet.")
                serverMessages.asReversed().forEach {SelectionContainerCompat(it)}
            }
            if(result.isNotBlank()) HelpText(result,fontSize=12.sp)
            key(category,satellites,query) {
             val list=androidx.compose.foundation.lazy.rememberLazyListState()
             Box(Modifier.weight(1f).fillMaxWidth()){LazyColumn(Modifier.fillMaxSize().padding(end=14.dp),state=list) {items(displayed.asReversed(),key={it.sequence}) {entry ->
                Column(Modifier.padding(vertical=6.dp)) {
                    HelpText("${DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(entry.time))}  ${entry.direction}  ${entry.port}"+(if(entry.satellite) "  Satellite" else ""),color=MaterialTheme.colors.primary,fontSize=11.sp)
                    entry.description?.let {HelpText(it,fontSize=12.sp)}
                    entry.issue?.let {HelpText(it,color=MaterialTheme.colors.error,fontSize=12.sp)}
                    SelectionContainerCompat(entry.packet)
                };Divider()
            }}
             VerticalScrollbar(rememberScrollbarAdapter(list),Modifier.align(androidx.compose.ui.Alignment.CenterEnd).fillMaxHeight())
            }}
    }
}

@Composable fun PacketMonitorWindow(model:AppModel,stream:PacketStream?=null,offset:Int=0,openStream:((PacketStream)->Unit)?=null,dismiss:()->Unit) {
 val bounds=remember {windowBounds(900,700,offset)}
 Window(icon=AppIcon.window,onCloseRequest=dismiss,title="Packet monitor",state=rememberWindowState(position=bounds.composePosition,width=bounds.width.dp,height=bounds.height.dp)) {
  ApplicationTheme(model) {Surface {PacketMonitorPanel(model,Modifier.fillMaxSize(),stream,openStream,dismiss)}}
 }
}
@Composable private fun SelectionContainerCompat(text: String) {
    androidx.compose.foundation.text.selection.SelectionContainer {HelpText(text,fontFamily=FontFamily.Monospace,fontSize=12.sp)}
}
