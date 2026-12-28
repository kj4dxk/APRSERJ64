// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import org.aprsfoundation.core.AprsStation
import kotlin.math.roundToInt
import java.util.Locale

internal object MapSymbols {
    const val key="display.map_symbols"
    val all=listOf('/','\\').flatMap { table -> (33..126).map { "$table"+it.toChar() } }.toSet()
    val groups=mapOf("WX" to setOf("/_","\\_"), "Digis" to setOf("/#","\\#"),
        "IGates" to setOf("\\&"), "HF" to setOf("/&","\\-"))

    fun decode(value:String?)=if(value==null || value=="*") all else value.chunked(2).toSet().intersect(all)
    fun encode(selection:Set<String>)=if(selection==all) "*" else selection.sorted().joinToString("")
    fun toggle(selection:Set<String>,group:Set<String>)=when {
        selection==all -> group
        selection.containsAll(group) -> selection-group
        else -> selection+group
    }
    fun allows(selection:Set<String>,station:AprsStation):Boolean =
        selection===all || (if(station.symbolTable=='/') "/" else "\\")+station.symbol in selection
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun MapSymbolDialog(value:String?,close:()->Unit,save:(String)->Boolean) {
    var draft by remember { mutableStateOf(MapSymbols.decode(value)) }
    var failure by remember { mutableStateOf(false) }
    val bounds=remember { windowBounds(680,620) }
    DialogWindow(icon=AppIcon.window,onCloseRequest=close,title="Map symbol filter",
        state=rememberDialogState(position=bounds.composePosition,width=bounds.width.dp,height=bounds.height.dp)) {
        Surface { Column(Modifier.fillMaxSize().padding(14.dp)) {
            Text("Show "+draft.size+" of "+MapSymbols.all.size+" symbols",style=MaterialTheme.typography.h6)
            Text("Filters received map pins only. Overlays use the alternate symbol. Your station and tracking targets stay visible.")
            FlowRow {
                HelpTextButton("Show every symbol",onClick={draft=MapSymbols.all}) {Text("All")}
                HelpTextButton("Clear selection",onClick={draft=emptySet()}) {Text("None")}
                MapSymbols.groups.forEach { (name,group) ->
                    HelpTextButton("Toggle $name symbols",onClick={draft=MapSymbols.toggle(draft,group)}) {
                        Text(if(draft!=MapSymbols.all && draft.containsAll(group)) "✓ $name" else name)
                    }
                }
            }
            val scroll=rememberLazyGridState()
            Box(Modifier.weight(1f)) {
                LazyVerticalGrid(GridCells.Adaptive(62.dp),Modifier.fillMaxSize().padding(end=14.dp),state=scroll) {
                    items(MapSymbols.all.toList(),key={it}) { code ->
                        val checked=code in draft
                        Surface(modifier=Modifier.padding(2.dp),shape=MaterialTheme.shapes.small,
                            color=if(checked) MaterialTheme.colors.primary.copy(alpha=0.18f) else MaterialTheme.colors.surface) {
                            Column(Modifier.clickable { draft=if(checked) draft-code else draft+code }.padding(4.dp),
                                horizontalAlignment=Alignment.CenterHorizontally) {
                                Image(StationSymbols.bitmap(code[0],code[1],48),"APRS $code",Modifier.size(30.dp))
                                Text(if(checked) "✓ $code" else code)
                            }
                        }
                    }
                }
                VerticalScrollbar(rememberScrollbarAdapter(scroll),Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
            if(failure) Text("Could not save the symbol filter.",color=MaterialTheme.colors.error)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                HelpTextButton("Discard edits",onClick=close){Text("Cancel")}
                HelpButton("Use these symbols",onClick={
                    if(save(MapSymbols.encode(draft))) close() else failure=true
                }) {Text("Apply")}
            }
        } }
    }
}

internal fun milesToRadius(text:String):Int?=text.replace(',','.').toDoubleOrNull()
    ?.takeIf { it in 0.6..310.7 }?.let { (it*1.609344).roundToInt() }

@Composable internal fun ReceiveAreaFields(values:MutableMap<String,String>) {
    HelpField("Save the server independently of connecting. Put filter terms in their own field.",
        values["endpoint"].orEmpty(),{values["endpoint"]=it.trim()},label={Text("APRS-IS server (host:port)")},
        singleLine=true,modifier=Modifier.fillMaxWidth(),fill=true)
    var miles by remember { mutableStateOf(values["display.units"]=="imperial") }
    fun formatted()=values["radiusKm"]?.toIntOrNull()?.let {
        if(miles) String.format(Locale.ROOT,"%.1f",it/1.609344) else it.toString()
    }.orEmpty()
    var input by remember { mutableStateOf(formatted()) }
    val valid=values["radiusKm"]?.toIntOrNull() in 1..500
    Row(verticalAlignment=Alignment.CenterVertically) {
        HelpField("APRS-IS uses whole kilometers.",input,{
            input=it
            values["radiusKm"]=(if(miles) milesToRadius(it) else it.toIntOrNull()?.takeIf { km -> km in 1..500 })?.toString().orEmpty()
        },Modifier.weight(1f),label={Text(if(miles) "Radius (miles)" else "Radius (km)")},singleLine=true,fill=true)
        HelpTextButton("Switch distance units",onClick={miles=!miles;input=formatted()}) {Text(if(miles) "Use km" else "Use miles")}
    }
    if(!valid) Text("Enter 1–500 km or 0.6–310.7 miles.",color=MaterialTheme.colors.error)
    else Text(if(values["operating.filter_mode"]=="custom") "Custom mode ignores the radius." else "Server radius "+values["radiusKm"]+" km")
    Text("Range uses the connection center. Moving follows your last reported position. Custom skips radius and map areas. Enter terms such as b/N1CALL without the filter prefix. Directed messages and explicit subscriptions remain active.")
}
