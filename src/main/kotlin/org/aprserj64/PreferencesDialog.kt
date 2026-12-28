// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import java.util.Properties
import kotlinx.serialization.json.*

@Composable fun PreferencesDialog(model: AppModel, initialSection:String="Position", requestId:Int=0,onNavigate:(String)->Unit={}, updateContent:@Composable ()->Unit={},onCheckUpdates:()->Unit={},isUpdating:Boolean=false, mapCenter:()->MapLocation?={null}, dismiss: ()->Unit) {
    val values=remember {mutableStateMapOf<String,String>().apply {model.settings.stringPropertyNames().forEach {put(it,model.settings.getProperty(it))}}}
    val objects=remember {mutableStateListOf<MutableMap<String,String>>().apply {
        model.entities.forEach {props -> add(mutableStateMapOf<String,String>().apply {props.stringPropertyNames().forEach {put(it,props.getProperty(it))}})}
    }}
    val baselineSettings=remember {model.settings.entriesMap()}
    val baselinePorts=remember {model.ports.map {it.entriesMap()}}
    val baselineObjects=remember {model.entities.map {it.entriesMap()}}
    var selected by remember {mutableStateOf(initialSection)}
    LaunchedEffect(initialSection,requestId) {selected=initialSection}
    var entity by remember {mutableStateOf(0)}
    var failure by remember {mutableStateOf("")}
    fun properties(values: Map<String,String>)=Properties().apply {values.forEach {(key,value)->setProperty(key,value)}}
    val bounds=remember {windowBounds(1000,790)}
    DialogWindow(icon=AppIcon.window,onCloseRequest=dismiss,onPreviewKeyEvent={if(it.type==KeyEventType.KeyDown && it.key==Key.Escape){dismiss();true}else false},title="Settings",state=rememberDialogState(position=bounds.composePosition,width=bounds.width.dp,height=bounds.height.dp)) {
        LaunchedEffect(initialSection,requestId) {window.toFront();window.requestFocus()}
        MaterialTheme(colors=MaterialTheme.colors) {Surface {Column(Modifier.fillMaxSize().onPreviewKeyEvent {if(it.type==KeyEventType.KeyDown && it.key==Key.Escape){dismiss();true}else false}.padding(18.dp)) {
            HelpText("Settings",style=MaterialTheme.typography.h5)
            HelpText(model.directory.resolve("settings.toml").toString(),fontSize=12.sp)
            updateContent()
            Spacer(Modifier.height(12.dp))
            Row(Modifier.weight(1f)) {
                SectionNavigator(settingsSections,selected,Modifier.width(245.dp).fillMaxHeight(),model.settings.getProperty("callsign",""),onNavigate={if(it.startsWith("settings:")) selected=it.substringAfter(':') else onNavigate(it)}) {selected=it}
                Divider(Modifier.fillMaxHeight().width(1.dp))
                Column(Modifier.weight(1f).padding(start=18.dp)) {
                    HelpText(settingsSections.first {it.id==selected}.title,style=MaterialTheme.typography.h6)
            if(failure.isNotEmpty()) HelpText(failure,color=MaterialTheme.colors.error)
            key(selected,entity) {ScrollableForm(Modifier.weight(1f).fillMaxWidth()) {
                if(selected=="Updates") {
                    HelpText("Installed version: "+AppVersion.value)
                    HelpText("Check GitHub for the latest release. Update progress and choices appear in the information ribbon above. Your saved settings and data are retained.")
                    HelpButton("Check GitHub for an application update",enabled=!isUpdating,onClick=onCheckUpdates){HelpText("Check for updates")}
                } else if(selected=="Objects") {
                    Row {
                        HelpButton(UiHelp.action("New"),onClick={objects.add(mutableStateMapOf<String,String>().apply {putAll(newMapObject().entriesMap())});entity=objects.lastIndex},enabled=objects.size<32) {HelpText("New")}
                        Spacer(Modifier.width(12.dp))
                        HelpTextButton(UiHelp.action("Remove from settings"),onClick={if(objects.isNotEmpty()) {objects.removeAt(entity);entity=(entity-1).coerceAtLeast(0)}},enabled=objects.isNotEmpty()) {HelpText("Remove from settings")}
                    }
                    objects.forEachIndexed {index,obj -> HelpTextButton(UiHelp.action(obj["name"].orEmpty().ifBlank {"New object"}),onClick={entity=index}) {HelpText(obj["name"].orEmpty().ifBlank {"New object"})} }
                    objects.getOrNull(entity)?.let {objectValues -> BeaconPreferences.entityFields.filter {it.key!="location_set"}.forEach {SettingField(it,objectValues)} }
                } else {
                    if(selected=="Map") {
                        HelpText("Map presets change the base map only. Routing and search keep their own services.")
                        Row {
                            listOf("pdeffenb" to "project_preset_url", "OpenStreetMap" to "osm_preset_url").forEach { (name, key) ->
                                HelpOutlinedButton("Select $name tiles, then Save to apply. Keeps your other service settings.", onClick={
                                    val draft=Properties().apply {values.forEach {(key,value)->setProperty(key,value)}}
                                    selectedBuiltinMapSource(draft,name,key).forEach {(key,value)->values[key.toString()]=value.toString()}
                                }) {HelpText(name)}
                            }
                        }
                        HelpText("Public OpenStreetMap is for normal interactive viewing. Do not use offline bulk downloads with that preset.")
                    }
                    if(selected=="Operating") {
                        ReceiveAreaFields(values)
                    }
                    val section=selected.lowercase()
                    if(selected=="Logging" || selected=="FullFeed") HelpText("Full-feed archive: ${model.fullFeed.status.collectAsState().value}")
                    if(selected=="Connectivity") NetworkPreferences(model,values)
                    val schema=when(selected) {"Display","History","Offline","Weather","Groups","Kiosk","Alerts","Connectivity","Tactical","Messaging","Bulletins","Telemetry","Logging","FullFeed","Legacyweather","Qru","Queries","Satellites","Imports","Platforms","Weatherstation","Multitrack","Digital"->FeaturePreferences.fields;"Operating"->OperatingPreferences.fields;"Map","Services"->ServicePreferences.fields;"Radio"->PortPreferences.global;else->BeaconPreferences.fields}
                    if(selected=="Beacon") {
                        val mode=when {
                            values["beacon.time_only"]=="true" -> "time"
                            values["beacon.smart"]=="true" -> "smart"
                            else -> "genius"
                        }
                        ChoiceMenu("Beacon timing",mode,listOf("genius" to "GeniusBeaconing",
                            "smart" to "SmartBeaconing","time" to "Time only"),
                            help="Select the automatic position reporting policy.") {
                            values["beacon.time_only"]=(it=="time").toString()
                            values["beacon.smart"]=(it=="smart").toString()
                        }
                    }
                    schema.filter {selected=="FullFeed" && it.key.startsWith("logging.full_feed_") || it.key.startsWith("$section.") || selected=="Beacon" && it.key.startsWith("odometer.")}
                        .filter {it.key !in setOf("beacon.smart","beacon.time_only")}
                        .filter {field->NetworkResource.entries.none {it.key==field.key}}
                        .filter {selected!="Position" || positionFieldVisible(it.key,values["position.source"].orEmpty())}
                        .forEach {field -> SettingField(field,values)}
                    if(selected=="FullFeed") {
                        ArchiveMapControls(model,mapCenter)
                        FullFeedStorage(model.directory)
                    }
                    if(selected=="Beacon") {
                        Row {HelpTextButton(UiHelp.action("Report odometer"),onClick={model.reportOdometer()}) {HelpText("Report odometer")}; HelpTextButton(UiHelp.action("Report and reset"),onClick={model.reportOdometer(true)}) {HelpText("Report and reset")}}
                    }
                    if(selected=="Status") HelpTextButton(UiHelp.action("Send status"),onClick={model.transmitStatus()}) {HelpText("Send status")}
                }
            } }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                HelpTextButton(UiHelp.action("Cancel"),onClick=dismiss) {HelpText("Cancel")}
                HelpButton(UiHelp.action("Save"),onClick={
                    try {
                        val props=properties(mergePreferenceEdits(baselineSettings,values.toMap(),model.settings.entriesMap())); val entityProps=objects.map {properties(it)}
                        require(props.getProperty("radiusKm").toIntOrNull() in 1..500) {"Enter a valid radius in Receive area & filters."}
                        org.aprsfoundation.core.AprsEndpoint.parse(props.getProperty("endpoint"))
                        BeaconConfiguration(props,entityProps); ServicePreferences.validate(props)
                        if(model.ports.map {it.entriesMap()}!=baselinePorts || model.entities.map {it.entriesMap()}!=baselineObjects)
                            failure="Settings changed in another window. Close and reopen this editor before saving."
                        else if(model.savePreferences(props,entityProps)) dismiss() else failure="Check settings and folder write access."
                    } catch(error: Exception) {failure=error.message ?: "Check the selected options, numbers, coordinates and object names."}
                }) {HelpText("Save")}
            }
        } } }
    }
}

@Composable private fun SettingField(field: BeaconField, values: MutableMap<String,String>) {
    if(field.key in listOf("longitude","position.longitude")) return
    if(field.key in listOf("latitude","position.latitude")) {
        val lonKey=field.key.replace("latitude","longitude")
        val unset=field.key=="latitude" && values["location_set"]=="false"
        LocationField(if(field.key=="latitude") "Object location" else "Fixed location",if(unset) "" else values[field.key]?:field.default,if(unset) "" else values[lonKey].orEmpty(),allowUnset=field.key=="latitude") {a,b->
            if(field.key=="latitude") {values["location_set"]=(a.isNotBlank() && b.isNotBlank()).toString();values[field.key]=a.ifBlank {"0"};values[lonKey]=b.ifBlank {"0"}}
            else {values[field.key]=a;values[lonKey]=b;values["position.fixed_confirmed"]="false"}
        }
        return
    }
    val value=values[field.key] ?: field.default
    if(field.key==MapSymbols.key) {
        var open by remember {mutableStateOf(false)}
        HelpOutlinedButton("Choose symbols to show on the map",onClick={open=true}) {
            Text("Map symbol filter · "+MapSymbols.decode(value).size+" selected")
        }
        if(open) MapSymbolDialog(value,{open=false}) {values[field.key]=it;true}
        return
    }
    if(field.key in listOf("beacon.symbol","symbol")) {
        var picker by remember {mutableStateOf(false)}
        val table=values[if(field.key=="symbol") "symbol_table" else "beacon.symbol_table"]?.singleOrNull() ?: '/'
        val previewPixels=with(LocalDensity.current) {32.dp.roundToPx().coerceAtLeast(1)}
        val pickerPixels=with(LocalDensity.current) {26.dp.roundToPx().coerceAtLeast(1)}
        Row {Image(StationSymbols.bitmap(table,value.singleOrNull() ?: '?',previewPixels),"Selected APRS symbol",Modifier.size(32.dp));HelpTextButton(UiHelp.action("Choose symbol"),onClick={picker=true}){HelpText("Choose symbol")}}
        if(picker) Column(Modifier.height(250.dp).verticalScroll(rememberScrollState())) {
            (33..126).toList().chunked(12).forEach {row->Row {row.forEach {code->
                HelpArea("Select APRS symbol $table${code.toChar()} (${if(table=='/') "primary" else "alternate/overlay"} table). Save settings to use this symbol.") {
                    Box(Modifier.size(38.dp).clickable {values[field.key]=code.toChar().toString();picker=false}.padding(6.dp)) {Image(StationSymbols.bitmap(table,code.toChar(),pickerPixels),"APRS symbol ${code.toChar()}")}
                }
            }}}
        }
    }
    when {
        field.key=="groups.peer_key" -> {
            HelpField("Use the same group key at every configured seat.",value,{values[field.key]=it},modifier=Modifier.fillMaxWidth(),label={HelpText(field.label)},visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation(),singleLine=true,fill=true)
            if(value.isBlank()) HelpTextButton("Create a random key for this new group",onClick={values[field.key]=java.util.Base64.getEncoder().encodeToString(ByteArray(32).also(java.security.SecureRandom()::nextBytes))}) {HelpText("Generate group key")}
            else HelpTextButton("Copy the group key for a configured peer",onClick={java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(value),null)}){HelpText("Copy group key")}
        }
        field.key in listOf("open_commands","close_commands") -> HelpField(UiHelp.setting(field),value,{values[field.key]=it},label={HelpText(field.label)},modifier=Modifier.fillMaxWidth(),maxLines=6,fill=true)
        field.kind==SettingKind.BOOLEAN -> Row(verticalAlignment=Alignment.CenterVertically) {
            HelpCheckbox(UiHelp.setting(field),value.toBoolean(),{values[field.key]=it.toString()}); HelpText(field.label,help=UiHelp.setting(field))
        }
        field.choices.isNotEmpty() -> {
            ChoiceMenu(field.label,value,field.choices.map {it to settingChoiceLabel(field,it)},help=UiHelp.setting(field)) {values[field.key]=it}
            if(field.key=="beacon.status_tag") HelpField(UiHelp.field("Custom status tag"),value,{values[field.key]=it},label={HelpText("Custom status tag")},modifier=Modifier.fillMaxWidth(),fill=true)
        }
        field.kind==SettingKind.STRINGS -> {
            val text=Json.parseToJsonElement(value).jsonArray.joinToString("\n") {it.jsonPrimitive.content}
            HelpField(UiHelp.setting(field),text,{values[field.key]=JsonArray(it.split('\n').map {line->JsonPrimitive(line)}).toString()},label={HelpText(field.label)},modifier=Modifier.fillMaxWidth(),maxLines=6,fill=true)
            if(field.key=="vertices") {
                val reference=runCatching {MapLocation(values["latitude"]!!.toDouble(),values["longitude"]!!.toDouble())}.getOrNull()
                text.lines().filter {it.isNotBlank()}.forEachIndexed {index,line->
                    val parsed=CoordinateInput.parse(line,reference)
                    HelpText("${index+1}: ${parsed.location?.display() ?: parsed.error}",color=if(parsed.location==null) MaterialTheme.colors.error else MaterialTheme.colors.onSurface)
                    if(parsed.explanation.isNotBlank()) HelpText(parsed.explanation)
                }
            }
        }
        else -> HelpField(UiHelp.setting(field),value,{values[field.key]=it},label={HelpText(field.label)},modifier=Modifier.fillMaxWidth(),singleLine=true,fill=true)
    }
}

internal fun settingChoiceLabel(field:BeaconField,value:String):String = when(field.key) {
    "position.source"->positionSourceLabel(value)
    "display.theme"->if(value=="system") "Follow operating system" else value.replaceFirstChar(Char::uppercaseChar)
    "display.units"->value.replaceFirstChar(Char::uppercaseChar)
    "weather.units"->weatherUnitLabel(value)
    ServicePreferences.TILE_RESOLUTION_KEY->ServicePreferences.tileResolutionOptions.getValue(value)
    else->value.ifBlank {"None"}
}

private fun positionSourceLabel(source:String)=when(source) {
    "fixed"->"Fixed location"; "port"->"GPS from a configured port"; "gps_serial"->"Serial GPS"; "gps_tcp"->"Network GPS (NMEA)"; "gpsd"->"GPSd service"; else->source
}

private fun positionFieldVisible(key:String,source:String)=when(key) {
    "position.port_name"->source=="port"
    "position.latitude","position.longitude","position.altitude_meters","position.fixed_confirmed"->source=="fixed"
    "position.gps_endpoint"->source=="gps_tcp"
    "position.gpsd_endpoint"->source=="gpsd"
    "position.serial_port","position.serial_baud"->source=="gps_serial"
    "position.maximum_age_seconds","position.maximum_accuracy_meters"->source!="fixed"
    else->true
}
