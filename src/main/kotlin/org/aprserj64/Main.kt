// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import org.aprserjui.RibbonTabs
import org.aprserjui.RibbonCommands
import org.aprserjui.RibbonCommand as Command
import org.aprserjui.RibbonCommandGroup as CommandGroup
import org.aprserjui.SidebarPanel
import org.aprserjui.DockState
import org.aprserjui.InformationRibbon
import org.aprserjui.InformationTone

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import java.awt.Desktop
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.*
import org.aprsfoundation.core.*
import androidx.compose.ui.layout.onSizeChanged
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.camera.CameraUpdate
import org.maplibre.compose.desktop.ProvideMapPresentationHost
import org.maplibre.compose.desktop.rememberAwtComposeMapPresentationHost
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.interaction.MapInteractions
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.SymbolLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.layers.RasterLayer
import org.maplibre.compose.expressions.dsl.asString
import org.maplibre.compose.expressions.dsl.eq
import org.maplibre.compose.expressions.dsl.feature
import org.maplibre.compose.sources.GeoJsonSource
import org.maplibre.compose.expressions.dsl.image
import org.maplibre.compose.map.*
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberRasterTileSource
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.util.MaplibreComposable
import org.maplibre.spatialk.geojson.Position

private val Accent:Color @Composable get()=MaterialTheme.colors.primary
private val Panel:Color @Composable get()=MaterialTheme.colors.surface
internal val Muted:Color @Composable get()=if(MaterialTheme.colors.isLight)Color(0xFF47565C) else Color(0xFFA2B4BE)
@Composable internal fun conversationColor(unread:Boolean,outgoing:Boolean):Color {
    val light=MaterialTheme.colors.isLight
    return when {
        unread->if(light)Color(0xFF824B00) else Color(0xFFFFCF70)
        outgoing->if(light)Color(0xFF006547) else Color(0xFF72E4C3)
        else->if(light)Color(0xFF185985) else Color(0xFF96C9FF)
    }
}

@OptIn(org.maplibre.compose.util.ExperimentalMaplibreComposeApi::class)
fun main(args: Array<String>) {
    val home = PortableHome.resolve()
    if ("--full-feed-worker" in args) { PortableHome.prepare(home); unattendedFeed(home); return }
    if("--probe" in args) System.setProperty("aprserj64.probe","true")
    val demoMode = "--demo" in args || System.getProperty("aprserj64.demo") == "true"
    fun loadModel():Result<AppModel> {
        var candidate:AppModel?=null
        return try {
            PortableHome.prepare(home)
            SerialDevices.prepare(home)
            val model=AppModel(home,demoMode);candidate=model
            configureMapDiagnostics(model.settings.getProperty("map.log_repeat_seconds","60").toLong(),System.getProperty("aprserj64.probe")=="true")
            DefaultMapRuntime.configure {
                cacheFile = kotlinx.io.files.Path(home.resolve("cache/tiles.db").toString())
                maximumCacheSizeBytes = model.settings.getProperty("map.cache_megabytes").toLong() * 1024 * 1024
            }
            println("APRSERJ64 ${AppVersion.value} | Java ${System.getProperty("java.version")} | Vulkan / Direct3D12 | home=$home")
            if(demoMode) model.localDemo() else model.connectSaved()
            Result.success(model)
        } catch(error:Exception) {
            runCatching {candidate?.close()}
            Result.failure(error)
        }
    }
    application {
        var startup by remember {mutableStateOf(loadModel())}
        // Window content can recompose after Retry updates the state but before its
        // parent does. Keep the model and error from the same immutable result.
        val outcome=startup
        val model=outcome.getOrNull()
        val qaMetrics=remember(model) {model?.let {startQaMetrics(it)}}
        val bounds=remember(model) {savedWindowBounds(model?.settings)}
        val mainWindowState=rememberWindowState(position=bounds.composePosition,width=bounds.width.dp,height=bounds.height.dp,
            placement=if(model?.settings?.getProperty("display.window_maximized")=="true")WindowPlacement.Maximized else WindowPlacement.Floating)
        val normalWindowSize=remember(model) {NormalWindowSize(bounds.width,bounds.height)}
        val escape=remember(model) {EscapeAction()}
        val captureWindow=remember {arrayOf<()->Unit>({})}
        Window(icon=AppIcon.window,onCloseRequest={captureWindow[0](); if(model==null || model.saveLastMapView()) {qaMetrics?.cancel(); model?.close(); exitApplication()} }, title="APRSERJ64",
            state=mainWindowState,onPreviewKeyEvent=escape::handle) {
            fun recordLayout() {
                if(!mainWindowState.isMinimized && window.isDisplayable) {
                    if(mainWindowState.placement==WindowPlacement.Maximized){normalWindowSize.maximized();model?.recordWindowLayout(0,0,true)}
                    else {val size=normalWindowSize.observe(window.width,window.height);model?.recordWindowLayout(size.width,size.height,false,window.x,window.y)}
                }
            }
            SideEffect {captureWindow[0]=::recordLayout}
            LaunchedEffect(model,mainWindowState,window) {
                snapshotFlow {listOf(mainWindowState.size,mainWindowState.position,mainWindowState.placement)}
                    .collectLatest {
                        delay(150) // Let the window manager finish applying decorations before measuring a resize.
                        recordLayout()
                    }
            }
            if(model==null) {
                MaterialTheme(colors=applicationColors("system")) {Surface(Modifier.fillMaxSize()) {
                    StartupRecovery(home,requireNotNull(outcome.exceptionOrNull()),onRetry={if(startup.isFailure)startup=loadModel()},onClose={exitApplication()})
                }}
            } else ApplicationTheme(model) {
                CompositionLocalProvider(LocalLocationModel provides model) {
                    Surface(Modifier.fillMaxSize()) { DesktopMapHost(window,model.settings.getProperty("map.snapshot_renderer","true").toBoolean()) { App(model, args,escape) { activate -> captureWindow[0](); if(model.saveLastMapView()) {activate();qaMetrics?.cancel();model.close();exitApplication()} } } }
                }
            }
        }
    }
}

@Composable private fun App(model: AppModel, args: Array<String>, escape:EscapeAction, closeForUpdate: (() -> Unit) -> Unit) {
    val dock=remember {DockState<String>()}
    var locationPanel by dock.flag("Location")
    var historyPanel by dock.flag("History")
    var detailsPanel by dock.flag("Details")
    var mapDetail by remember {mutableStateOf<Pair<String,String>?>(null)}
    val locationDraft=remember {LocationSearchDraft()}
    val sourceDraft=remember {MapSourceDraft()}
    DisposableEffect(model) {
        val toolkit=java.awt.Toolkit.getDefaultToolkit()
        val listener=java.awt.event.AWTEventListener { event ->
            if(event is java.awt.event.KeyEvent && event.id==java.awt.event.KeyEvent.KEY_PRESSED ||
                event is java.awt.event.MouseEvent && (event.id==java.awt.event.MouseEvent.MOUSE_PRESSED || event.id==java.awt.event.MouseEvent.MOUSE_MOVED || event.id==java.awt.event.MouseEvent.MOUSE_WHEEL))
                model.lastOperatorInput=System.currentTimeMillis()
        }
        toolkit.addAWTEventListener(listener,java.awt.AWTEvent.KEY_EVENT_MASK or java.awt.AWTEvent.MOUSE_EVENT_MASK or
            java.awt.AWTEvent.MOUSE_MOTION_EVENT_MASK or java.awt.AWTEvent.MOUSE_WHEEL_EVENT_MASK)
        onDispose { toolkit.removeAWTEventListener(listener) }
    }
    LaunchedEffect(Unit) {
        System.getenv("APRSERJ64_UPDATE_READY")?.let {value->
            val marker=java.nio.file.Path.of(value).toAbsolutePath().normalize()
            if(marker.fileName.toString()=="ready" && marker.parent.parent==model.directory.resolve("cache") && marker.parent.fileName.toString().startsWith("update-"))
                java.nio.file.Files.writeString(marker,AppVersion.value)
        }
    }
    var checking by remember {mutableStateOf(false)}
    var updateStatus by remember {mutableStateOf(runCatching {
        val result=model.directory.resolve("logs/update-result.txt")
        if(java.nio.file.Files.isRegularFile(result)) java.nio.file.Files.readString(result).take(4000).also {java.nio.file.Files.delete(result)} else ""
    }.getOrDefault(""))}
    var updateVersion by remember {mutableStateOf<String?>(null)}
    var updateWorker by remember {mutableStateOf<UpdateWorker?>(null)}
    val scope = rememberCoroutineScope()
    val account by model.account.collectAsState()
    val connection by model.state.collectAsState()
    val stations by model.stations.collectAsState()
    val demo by model.demo.collectAsState()
    val error by model.error.collectAsState()
    val settingsNotice by model.settingsNotice.collectAsState()
    val setupIssue by model.connectionSetupIssue.collectAsState()
    val revision by model.database.revision.collectAsState()
    val settingsRevision by model.settingsRevision.collectAsState()
    val beacon by model.beaconState.collectAsState()
    val portStatuses by model.portStatuses.collectAsState()
    val beaconCenter by model.beaconCenter.collectAsState()
    val mainFollow = remember(settingsRevision) { model.settings.getProperty("display.follow").toBoolean() }
    val savedTarget = remember(settingsRevision) { model.settings.getProperty("display.follow_call").orEmpty() }
    var selected by remember(account, demo) { mutableStateOf(savedTarget.takeIf { !demo && mainFollow && it.isNotBlank() }) }
    LaunchedEffect(mainFollow, savedTarget, account, demo) {
        if (mainFollow && savedTarget.isNotBlank() && !demo) selected=savedTarget
    }
    LaunchedEffect(mainFollow, selected) { model.followCall(selected.takeIf {mainFollow}) }
    fun selectStation(call: String?) {
        selected=call
        if(mainFollow && call!=savedTarget) model.updateFeature("display.follow","false")
    }
    var tools by dock.flag("Tools")
    var offlineChooser by remember {mutableStateOf(false)}
    val mainMapCamera=remember {mutableStateOf<CameraPosition?>(null)}
    var toolPage by remember {mutableStateOf("Station")}
    var toolRequest by remember {mutableStateOf(0)}
    var appMenu by remember {mutableStateOf(false)}
    val expanded=remember(settingsRevision){model.settings.getProperty("display.ribbon_expanded","true").toBoolean()}
    fun saveFlag(key:String,value:Boolean) {
        val edited=java.util.Properties().apply {putAll(model.settings);setProperty(key,value.toString())}
        model.savePreferences(edited,model.entities)
    }
    val mapFocus=remember(settingsRevision){model.settings.getProperty("display.map_focus","false").toBoolean()}
    val compact=remember(settingsRevision){model.settings.getProperty("display.compact","true").toBoolean()}
    var ribbonActivity by remember {mutableStateOf(0)}
    LaunchedEffect(expanded,ribbonActivity,settingsRevision) {val seconds=model.settings.getProperty("display.ribbon_hide_seconds","0").toLong();if(expanded && seconds>0){delay(seconds*1000);saveFlag("display.ribbon_expanded",false)}}
    val showStations=remember(settingsRevision){model.settings.getProperty("display.stations_visible","true").toBoolean() && !mapFocus}
    var focusChat by remember {mutableStateOf(0)}
    val chatDrafts=remember {mutableStateMapOf<Pair<String,String?>,String>()}
    var messageGroup by remember(account,demo){mutableStateOf<MessageGroup?>(null)}
    var hotgStatus by remember(account,demo){mutableStateOf("")}
    var sourceManager by dock.flag("Sources")
    val showChat=model.settings.getProperty("display.chat_visible","true").toBoolean() && !mapFocus && !dock.isOpen
    var listMenu by remember {mutableStateOf(false)}
    fun showMessages(group:MessageGroup?=null) {
        dock.close()
        if(mapFocus) saveFlag("display.map_focus",false)
        messageGroup=group
        focusChat++
        if(!showChat) saveFlag("display.chat_visible",true)
    }
    fun openTool(page:String) {
        if(mapFocus) saveFlag("display.map_focus",false)
        if(page=="Groups") {
            showMessages(MessageGroup(model.settings.getProperty("groups.server"),""))
            tools=false
        } else {
            toolPage=page
            toolRequest++
            tools=true
        }
    }
    val tracking=remember {mutableStateListOf<String>().apply {addAll(names(model.settings.getProperty("display.tracking_calls")))}}
    LaunchedEffect(tracking.toList()) {
        model.trackCalls(tracking.toSet())
        val saved=encodedNames(tracking.toList())
        if(!demo && saved!=model.settings.getProperty("display.tracking_calls")) model.updateFeature("display.tracking_calls",saved)
    }
    var search by remember {mutableStateOf(model.settings.getProperty("display.search"))}
    val mapSymbols=remember(settingsRevision) {MapSymbols.decode(model.settings.getProperty(MapSymbols.key))}
    var chooseSymbols by remember {mutableStateOf(false)}
    if(chooseSymbols) MapSymbolDialog(model.settings.getProperty(MapSymbols.key),{chooseSymbols=false}) {
        model.updateFeature(MapSymbols.key,it)
    }
    var kind by remember {mutableStateOf(model.settings.getProperty("display.kind"))}
    var sort by remember {mutableStateOf(model.settings.getProperty("display.sort"))}
    val notices by model.activity.notices.collectAsState()
    val metadata by model.views.stations.collectAsState()
    val distanceOrigin=if(sort=="distance") stationDistanceOrigin(beacon,model.settings) {
        mainMapCamera.value?.center?.let {AprsFix(it.latitude,it.longitude,0)}
    } else null
    val distances=remember(stations,distanceOrigin) {
        distanceOrigin?.let { stationDistances(stations,it.fix) }.orEmpty()
    }
    val objectNames by model.archive.objects.collectAsState()
    val filtered=remember(stations,search,kind,metadata,objectNames,sort,distances) {
        val matches=stations.filter {station->
            station.callsign.contains(search,true) && stationKind(station,kind,metadata,objectNames)
        }
        when(sort) {
            "recent" -> matches.sortedByDescending {it.heardAtMillis}
            "distance" -> nearestStations(matches,distances)
            else -> matches.sortedBy {it.callsign}
        }
    }

    var settings by remember { mutableStateOf(false) }
    LaunchedEffect(setupIssue) {if(setupIssue!=null) settings=true}
    var about by remember { mutableStateOf(false) }
    var preferences by remember { mutableStateOf(false) }
    var preferencesPage by remember {mutableStateOf("Position")}
    var preferencesRequest by remember {mutableStateOf(0)}
    var menuQuery by remember {mutableStateOf("")}
    var packetMonitor by dock.flag("Packets")
    var selectedPacketStream by remember {mutableStateOf<PacketStream?>(null)}
    fun openPacketStream(stream:PacketStream?) {selectedPacketStream=stream;packetMonitor=true}
    var portWorkspace by remember {mutableStateOf(false)}
    var updateReady by remember { mutableStateOf(false) }
    var deferred by remember { mutableStateOf(false) }
    var cancelled by remember { mutableStateOf(false) }
    fun checkUpdates() {
        if (deferred) {
            deferred=false
            updateReady=true
            updateStatus="Verified update ready to restart."
            return
        }
        cancelled=false
        if(checking || updateReady)return
        checking=true;updateStatus="Checking GitHub for a newer release…"
        scope.launch {
            var worker:UpdateWorker?=null
            try {
                worker=UpdateWorker.start(model.directory,model.settings.getProperty("services.release_api_url"))
                updateWorker=worker
                while(worker.process.isAlive) {
                    if (java.nio.file.Files.exists(worker.restart) && !cancelled) {
                        checking=false
                        updateVersion=null
                        updateStatus="Verified update ready. Choose Restart now or Later. To resume, check for updates again."
                        updateReady=true
                        while(worker.process.isAlive) delay(250)
                        break
                    }
                    updateVersion=worker.confirmation()
                    worker.read("status")?.takeIf {it.isNotBlank()}?.let {updateStatus=it}
                    delay(250)
                }
                worker.read("notice")?.let {updateStatus=it} ?: run {
                    if(!worker.process.isAlive) updateStatus=if(worker.process.exitValue()==0) "Update cancelled." else "Updater stopped. See logs/update-worker.log."
                }
            } catch(e:Exception){updateStatus=e.message ?: "Unable to start updater."}
            finally {checking=false;updateReady=false;deferred=false;updateVersion=null;updateWorker=null;worker?.clean()}
        }
    }
    val updateContent:@Composable ()->Unit = {
        UpdateRibbon(updateStatus,checking,available=updateVersion,ready=updateReady,
            onRestart={
                runCatching {
                    closeForUpdate { requireNotNull(updateWorker).requestRestart() }
                }.onFailure {updateStatus=it.message ?: "Unable to restart. Try again."}
            },
            onInstall={runCatching {updateWorker?.approve()}.onFailure {updateStatus=it.message ?: "Unable to confirm update."};updateVersion=null},
            onCancel={cancelled=true;runCatching {updateWorker?.cancel()};updateVersion=null;updateStatus="Cancelling update…"},
            onDismiss={deferred=updateReady;updateReady=false;updateStatus=""})
    }
    fun navigate(destination:String) {
        appMenu=false
        when {
            destination.startsWith("settings:")->{preferencesPage=destination.substringAfter(':');preferencesRequest++;preferences=true}
            destination.startsWith("tools:")->openTool(destination.substringAfter(':'))
            destination=="action:connection"->settings=true
            destination=="action:ports"->portWorkspace=true
            destination=="action:packets"->openPacketStream(null)
            destination=="action:update"->checkUpdates()
            destination=="action:about"->about=true
            destination=="action:alltools"->openTool("Station")
            destination=="action:practice"->model.localDemo()
            destination=="action:disconnect"->model.disconnect(remember=!demo)
        }
    }
    var mapRequest by remember {mutableStateOf<StationMapRequest?>(null)}
    var stationSearchNotice by remember {mutableStateOf("")}
    var historyCall by remember {mutableStateOf<String?>(null)}
    fun stationMenu(call:String):List<ContextMenuItem> {
        fun mapAction(action:String) {
            selectStation(call)
            mapRequest=StationMapRequest(call,action,(mapRequest?.id ?: 0)+1)
        }
        val following=selected==call && model.settings.getProperty("display.follow").toBoolean()
        return buildList {
            add(ContextMenuItem(if(following)"Unfollow "+call else "Follow "+call){mapAction(if(following)"unfollow" else "follow")})
            if(call !in tracking && tracking.size<8)add(ContextMenuItem("Open tracking window"){tracking.add(call)})
            add(ContextMenuItem("Message "+call){selectStation(call);showMessages()})
            add(ContextMenuItem("Station details"){selectStation(call);openTool("Station")})
            add(ContextMenuItem("Locate on map"){mapAction("locate")})
            add(ContextMenuItem("Track history"){historyCall=call;historyPanel=true})
            add(ContextMenuItem("Copy callsign"){java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(call),null)})
        }
    }
    var rows by remember { mutableStateOf<List<ChatRow>>(emptyList()) }
    LaunchedEffect(account,revision,selected,showChat) {
        rows=model.database.rows(account)
    }
    val tabs=listOf("Enables","Messages","Screen","Map","View","Configure","Clear","Help")
    var tab by remember {mutableStateOf("Enables")}
    SideEffect {escape.action={when {appMenu->{appMenu=false;true};dock.isOpen->{dock.close();true};mapFocus->{saveFlag("display.map_focus",false);true};else->false}}}
    Column(Modifier.fillMaxSize().background(MaterialTheme.colors.background)) {
        if(!mapFocus) FlowRow(Modifier.fillMaxWidth().background(Panel).padding(if(compact)4.dp else 12.dp,2.dp),verticalArrangement=Arrangement.Center) {
            if(compact) tabs.forEach {name->HelpTextButton("Open $name ribbon",onClick={tab=name;ribbonActivity++;if(!expanded)saveFlag("display.ribbon_expanded",true)},contentPadding=PaddingValues(horizontal=6.dp,vertical=4.dp)) {HelpText(if(name=="Messages") "Messages (${rows.count {it.unread}})" else name,color=if(tab==name && expanded)Accent else MaterialTheme.colors.onSurface,fontSize=13.sp,fontWeight=if(tab==name && expanded)FontWeight.Bold else FontWeight.Normal)}}
            Column(Modifier.weight(1f)) {
                HelpTextButton("Change your callsign, SSID or APRS-IS passcode.",onClick={settings=true},contentPadding=PaddingValues(0.dp)) {
                    HelpText(if(demo) "Practice · $account" else account.ifBlank {"Set up your station"},color=Accent,fontWeight=FontWeight.Bold)
                    Spacer(Modifier.width(4.dp));Icon(AppIcons.ArrowDropDown,"Change callsign or passcode",Modifier.size(16.dp))
                }
                if(!compact)HelpText(connectionLabel(connection,demo),color=Muted,fontSize=12.sp)
            }
            if(!compact)HelpTextButton("Open connection settings",onClick={settings=true}) { HelpText("Connection") }
            HelpField("Search received callsigns. Press Enter to locate a station or request its next APRS-IS position.",search,{search=it;stationSearchNotice="";if(!showStations) saveFlag("display.stations_visible",true)},label={HelpText("Find station")},singleLine=true,modifier=Modifier.width(150.dp).onPreviewKeyEvent {event->
                if(event.type==KeyEventType.KeyDown && event.key==Key.Enter) {
                    val call=search.trim().uppercase();kind="all"
                    val found=stations.firstOrNull {it.callsign.equals(call,true)} ?: stations.filter {it.callsign.contains(call,true)}.singleOrNull()
                    if(found!=null){selectStation(found.callsign);mapRequest=StationMapRequest(found.callsign,"locate",(mapRequest?.id?:0)+1);stationSearchNotice="Located ${found.callsign}"}
                    else stationSearchNotice=if(model.requestStation(call))"Waiting for the next position for $call. Receive subscriptions do not transmit a radio query." else "No received position. Connect APRS-IS or your local feed; check its region and filters."
                    true
                }else false
            },fill=true)
            HelpButton(beacon.manualBlocks.joinToString("\n").ifEmpty {UiHelp.action("Beacon now")},onClick={model.transmitBeacon()},enabled=beacon.manualBlocks.isEmpty()) {Icon(AppIcons.Send,null,Modifier.size(16.dp));Spacer(Modifier.width(6.dp));HelpText("Beacon now")}
            Spacer(Modifier.width(10.dp))
            HelpOutlinedButton(UiHelp.action("Settings"),onClick={preferences=true}) {Icon(AppIcons.Settings,null,Modifier.size(18.dp));Spacer(Modifier.width(6.dp));HelpText("Settings")}
            Box {
                HelpTextButton(UiHelp.action("Menu"),onClick={appMenu=true}) {Icon(AppIcons.Menu,null);Spacer(Modifier.width(6.dp));HelpText("Search")}
                DropdownMenu(expanded=appMenu,onDismissRequest={appMenu=false}) {
                    HelpField("Search all settings and tools. Try my callsign, passcode, map or beacon.",menuQuery,{menuQuery=it},modifier=Modifier.width(340.dp).padding(8.dp),label={HelpText("Search settings & tools")},singleLine=true,fill=true)
                    if(menuQuery.isNotBlank()) {
                        val matches=navigationResults(menuQuery,account)
                        Column(Modifier.width(360.dp).heightIn(max=420.dp).verticalScroll(rememberScrollState())) {
                            if(matches.isEmpty()) HelpText("No matches. Try callsign, map or messages.",Modifier.padding(12.dp))
                            matches.forEach {entry->HelpMenuItem(UiHelp.section(entry.title,entry.keywords),onClick={navigate(entry.id)}) {Column {HelpText(entry.title);HelpText(entry.group,fontSize=11.sp,color=Muted)}}}
                        }
                    } else {
                    HelpMenuItem("Change your callsign, SSID or APRS-IS passcode.",onClick={navigate("action:connection")}) {HelpText("My callsign & passcode")}
                    HelpMenuItem(UiHelp.action("Station details"),onClick={appMenu=false;openTool("Station")}) {HelpText("Station details")}
                    HelpMenuItem(UiHelp.action("Weather reports"),onClick={appMenu=false;openTool("Weather")}) {HelpText("Weather reports")}
                    HelpMenuItem(UiHelp.action("Download maps"),onClick={appMenu=false;openTool("Offline")}) {HelpText("Download maps")}
                    HelpMenuItem(UiHelp.action("All tools…"),onClick={appMenu=false;openTool("Station")}) {HelpText("All tools…")}
                    Divider()
                    HelpMenuItem(UiHelp.action("Radio & GPS ports…"),onClick={appMenu=false;portWorkspace=true}) {HelpText("Radio & GPS ports…")}
                    HelpMenuItem(UiHelp.action("Packet monitor…"),onClick={appMenu=false;openPacketStream(null)}) {HelpText("Packet monitor…")}
                    Divider()
                    if(connection==AprsConnectionState.STOPPED) HelpMenuItem(UiHelp.action("Practice with local demo"),onClick={appMenu=false;model.localDemo()}) {HelpText("Practice with local demo")}
                    else HelpMenuItem(UiHelp.action(if(demo) "Stop practice" else "Disconnect APRS-IS"),onClick={appMenu=false;model.disconnect(remember=!demo)}) {HelpText(if(demo) "Stop practice" else "Disconnect APRS-IS")}
                    HelpMenuItem(UiHelp.action("About & license"),onClick={appMenu=false;about=true}) {HelpText("About & license")}
                    }
                }
            }
            if(compact) HelpTextButton("Expand or collapse ribbon commands",onClick={saveFlag("display.ribbon_expanded",!expanded)}){HelpText(if(expanded) "Hide ribbon" else "Show ribbon")}
        }
        if(!mapFocus && !compact) RibbonTabs(tabs,tab,expanded,onSelect={tab=it;ribbonActivity++;if(!expanded) saveFlag("display.ribbon_expanded",true)},onToggle={saveFlag("display.ribbon_expanded",!expanded)})
        if(stationSearchNotice.isNotBlank()) Row(Modifier.fillMaxWidth().background(Panel)) {HelpText(stationSearchNotice,Modifier.weight(1f).padding(6.dp));HelpTextButton("Dismiss location result",onClick={stationSearchNotice=""}){HelpText("Dismiss")}}
        if(expanded && !mapFocus) RibbonCommands(tab) {
                when(tab) {
                    "Enables" -> {
                        CommandGroup("APRS-IS") { Command(if(connection==AprsConnectionState.STOPPED) "Connect…" else "Disconnect"){if(connection==AprsConnectionState.STOPPED) settings=true else model.disconnect(remember=!demo)} }
                        CommandGroup("Beaconing"){HelpSwitch("Enable or disable station beaconing",beacon.enabled,{saveFlag("beacon.enabled",it)});HelpText(if(beacon.enabled) "On" else "Off")}
                        CommandGroup("Diagnostics"){Command("Packet monitor…",icon=AppIcons.Search){openPacketStream(null)}}
                        CommandGroup("Radio ports") {
                            Command("Manage ports…",icon=AppIcons.Settings){portWorkspace=true}
                            model.ports.forEachIndexed {index,port ->
                                val enabled=port.getProperty("enabled").toBoolean()
                                Command((if(enabled) "Disable " else "Enable ")+port.getProperty("name")) {
                                    val ports=model.ports.mapIndexed {i,p->if(i!=index) p else java.util.Properties().apply {putAll(p);setProperty("enabled",(!enabled).toString())}}
                                    model.savePreferences(java.util.Properties().apply {putAll(model.settings)},model.entities,ports)
                                }
                            }
                        }
                    }
                    "Messages" -> {
                        CommandGroup("Conversation"){
                            Command("Conversations",icon=AppIcons.Send){selectStation(null);showMessages()}
                            Command("Groups"){openTool("Groups")}
                            Command("Send email",icon=AppIcons.Send){openTool("Email")}
                            Command("Join HOTG",enabled=AprsProtocol.validCallsign(account)){
                                scope.launch {hotgStatus=try {model.joinHotg(account)} catch(_:Exception){"Unable to queue the HOTG join request"}}
                                showMessages(MessageGroup("ANSRVR","HOTG"))
                            }
                        }
                        CommandGroup("Broadcast"){Command("Bulletins"){openTool("Bulletins")}}
                    }
                    "Screen" -> {
                        CommandGroup("Map"){
                            Command("Appearance…",icon=AppIcons.Settings){navigate("settings:Map")}
                            val showCallsigns=remember(settingsRevision){model.settings.getProperty("tactical.labels")=="all"}
                            Command(if(showCallsigns) "Hide callsigns" else "Show callsigns"){
                                model.updateFeature("tactical.labels",if(showCallsigns) "none" else "all")
                            }
                        }
                        CommandGroup("Panes"){Command(if(showStations) "Hide stations" else "Show stations"){if(mapFocus)saveFlag("display.map_focus",false);saveFlag("display.stations_visible",!showStations)};Command(if(showChat) "Hide messages" else "Show messages"){saveFlag("display.chat_visible",!showChat)}}
                    }
                    "Map" -> CommandGroup("Offline maps") {
                        Command("Download maps"){offlineChooser=true}
                    }
                    "View" -> {
                        CommandGroup("Station filter"){ChoiceMenu("Show",kind,stationKinds,Modifier.width(185.dp)){kind=it;if(it=="all") search=""}}
                        CommandGroup("Map filter"){
                            Command(if(mapSymbols===MapSymbols.all) "Map symbols…" else "Symbols ("+mapSymbols.size+")…"){chooseSymbols=true}
                            Command("Receive area…"){navigate("settings:Operating")}
                        }
                        CommandGroup("Order"){ChoiceMenu("Sort by",sort,stationSort,Modifier.width(150.dp)){sort=it}}
                        CommandGroup("Tracking"){Command("Track selected",selected!=null && selected !in tracking && tracking.size<8){selected?.let(tracking::add)}}
                    }
                    "Configure" -> {
                        CommandGroup("Station"){Command("Beaconing…",icon=AppIcons.Send){navigate("settings:Beacon")}}
                        CommandGroup("Connections"){Command("Radio & GPS ports…",icon=AppIcons.Settings){portWorkspace=true};Command("Station login…"){settings=true}}
                    }
                    "Clear" -> CommandGroup("Filters and notices"){
                        var open by remember {mutableStateOf(false)}
                        Box { Command("Choose what to clear…"){open=true};DropdownMenu(open,{open=false}){
                            HelpMenuItem("Hide currently received stations and objects from the map and station list. New position reports appear as they arrive; history and imported layers are retained.",onClick={open=false;model.updateFeature("display.cleared_before_millis",System.currentTimeMillis().toString());selected=null}){Text("Clear received stations and objects")}
                            HelpMenuItem("Reset the visible station search and category for this window. Saved starting filters, subscriptions, stations and chats are preserved.",onClick={open=false;search="";kind="all"}){Text("Reset station search and category")}
                            HelpMenuItem("Dismiss the activity banner and its in-memory list until another event arrives. Station records and messages are preserved.",onClick={open=false;model.activity.dismiss()}){Text("Dismiss displayed activity notices")}
                        } }
                    }
                    "Help" -> {
                        CommandGroup("APRSERJ64"){Command("About · "+AppVersion.value){about=true};Command("License"){about=true}}
                        CommandGroup("Updates"){
                            Command("GitHub"){Desktop.getDesktop().browse(URI(model.settings.getProperty("services.source_url")))}
                            Command("Check for updates",!checking){checkUpdates()}
                        }
                        CommandGroup("Documentation"){Command("User manual",icon=AppIcons.Menu){Desktop.getDesktop().browse(URI(model.settings.getProperty("services.manual_url")))}}
                    }
                }
        }
        updateContent()
        if(error.isNotBlank()) InformationRibbon(error,tone=InformationTone.ERROR){Command("Dismiss"){model.error.value=""}}
        if(settingsNotice.isNotBlank()) InformationRibbon(settingsNotice){Command("Dismiss"){model.settingsNotice.value=""}}
        if(setupIssue!=null) Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
            HelpText(setupIssue!!,Modifier.weight(1f),fontSize=12.sp)
            HelpTextButton("Open your callsign and passcode settings.",onClick={settings=true}) {HelpText("Fix sign-in")}
        }
        if(notices.isNotEmpty()) Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal=12.dp)) {
            HelpText(notices.last().text,Modifier.weight(1f),fontSize=12.sp)
            HelpTextButton(UiHelp.action("View alerts"),onClick={openTool("Alerts")}) {HelpText("View alerts")};HelpTextButton(UiHelp.action("Dismiss"),onClick={model.activity.dismiss()}){HelpText("Dismiss")}
        }
        Row(Modifier.weight(1f)) {
            if(showStations) Column(Modifier.width((model.settings.getProperty("display.stations_width").toIntOrNull() ?: 225).coerceIn(160,600).dp).fillMaxHeight().background(Panel).padding(14.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    HelpText("STATIONS",Modifier.weight(1f),color=Muted,fontSize=12.sp)
                    Command("Hide"){saveFlag("display.stations_visible",false)}
                    Box {
                        ActionIcon(AppIcons.MoreVert,"Station list options") {listMenu=true}
                        DropdownMenu(expanded=listMenu,onDismissRequest={listMenu=false}) {
                            HelpMenuItem(UiHelp.action("Save as my starting view"),onClick={listMenu=false;val p=java.util.Properties().apply {putAll(model.settings);setProperty("display.search",search);setProperty("display.kind",kind);setProperty("display.sort",sort);setProperty("display.tracking_calls",encodedNames(tracking.toList()))};model.savePreferences(p,model.entities)}) {HelpText("Save as my starting view")}
                            HelpMenuItem(UiHelp.action("Clear filters"),onClick={listMenu=false;search="";kind="all"}) {HelpText("Clear filters")}
                            listOf("time" to "Received time","path" to "Path","coordinates" to "Coordinates","comment" to "Comment","none" to "None").forEach {(key,label)->
                                HelpMenuItem("Choose the station list second line",onClick={listMenu=false;model.updateFeature("display.station_secondary",key)}){HelpText("Second line: $label")}
                            }

                        }
                    }
                }

                ChoiceMenu("Show",kind,stationKinds,Modifier.fillMaxWidth()) {kind=it}
                ChoiceMenu("Sort by",sort,stationSort,Modifier.fillMaxWidth()) {sort=it}
                if(distanceOrigin!=null) HelpText("Distance from "+distanceOrigin.label,fontSize=12.sp,color=Muted)
                HelpText("${filtered.size} / ${stations.size}",Modifier.padding(vertical=6.dp),fontSize=16.sp,help="${filtered.size} stations match the current list filters out of ${stations.size} received stations. Search, category and age limits affect this count.")
                if(search.isNotBlank() || kind!="all") HelpTextButton(UiHelp.action("Clear filters"),onClick={search="";kind="all"}) {HelpText("Clear filters")}
                if(account.isBlank()) {
                    HelpText("Start with your callsign and location, or explore without going online.",fontSize=12.sp,color=Muted)
                    HelpOutlinedButton(UiHelp.action("Try practice mode"),onClick={model.localDemo()},modifier=Modifier.fillMaxWidth(),fill=true) {HelpText("Try practice mode")}
                }
                if(stations.isNotEmpty() && filtered.isEmpty()) HelpText("No matching stations. Clear filters to see everyone.",fontSize=12.sp,color=Muted)
                val trackTarget=search.trim().uppercase().takeIf {AprsProtocol.validCallsign(it)} ?: selected
                if(trackTarget!=null) HelpTextButton("Open a map that waits for the station's next position.",enabled=trackTarget !in tracking && tracking.size<8,onClick={tracking.add(trackTarget)}){HelpText("Track "+trackTarget)}

                val listState=rememberLazyListState()
                LaunchedEffect(sort,filtered.firstOrNull()?.heardAtMillis) {if(sort=="recent" && model.settings.getProperty("display.recent_auto_scroll","true").toBoolean())listState.scrollToItem(0)}
                Box(Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().padding(end=12.dp),state=listState) { items(filtered,key={it.callsign}) { station ->
                    ContextMenuArea(items={stationMenu(station.callsign)}) {
                    Column(Modifier.fillMaxWidth().clickable { selectStation(station.callsign) }.padding(vertical=if(compact)4.dp else 10.dp)) {
                        val stationName=TacticalPreferences.aliases(model.settings)[station.callsign]?.let {"$it (${station.callsign})"} ?: station.callsign
                        val distance=distances[station.callsign]?.let {DisplayUnits.from(model.settings).distance(it)}
                        HelpText(if(distance==null) stationName else "$stationName · $distance",color=if(selected==station.callsign) Accent else MaterialTheme.colors.onSurface,fontWeight=FontWeight.Bold)
                        val subtitle=stationSubtitle(station,model.settings.getProperty("display.station_secondary","time"),metadata[station.callsign]?.path.orEmpty())
                        if(subtitle.isNotBlank())HelpText(subtitle,fontSize=12.sp,color=Muted,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    } }; Divider(color=Color(0xFF2B3D46))
                } }
                VerticalScrollbar(rememberScrollbarAdapter(listState),Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                Divider(Modifier.padding(top=8.dp),color=Accent)
                val statusScroll=rememberScrollState()
                Box(Modifier.weight(.55f,fill=false)) {
                Column(Modifier.border(1.dp,Muted.copy(alpha=.4f)).verticalScroll(statusScroll).padding(8.dp)) {
                HelpText(if(beacon.enabled) "Beacon position: ${beacon.source.lowercase()}" else "Beaconing off",fontSize=12.sp,color=Accent)
                val selectedGps = if(model.settings.getProperty("position.source")=="port") model.settings.getProperty("position.port_name","") else ""
                val fixInRow = portStatuses.any { it.gpsOnly && it.name==selectedGps && it.connected } && portStatuses.size==1
                if(!fixInRow || beacon.detail !in listOf("GPS fix","Waiting for GPS fix")) HelpText(beaconDetail(beacon.detail),fontSize=11.sp,color=Muted)
                PortStatusPanel(portStatuses,selectedGps,beacon.position?.current==true,
                    model.settings.getProperty("display.port_status_details","false").toBoolean()) {
                    saveFlag("display.port_status_details",it)
                }
                beacon.sentAt?.let {HelpText("Last beacon sent "+DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(it)),fontSize=11.sp,color=Muted)}
                }
                VerticalScrollbar(rememberScrollbarAdapter(statusScroll),Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
            val own=beacon.position?.takeIf {account.isNotBlank()}?.let {p -> AprsStation(account,p.fix.latitude,p.fix.longitude,
                model.settings.getProperty("beacon.symbol_table").single(),model.settings.getProperty("beacon.symbol").single(),"",p.fix.timeMillis,p.course,p.speedKnots,p.altitudeMeters)}
            val localStations=listOfNotNull(own)+beacon.entities
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if(mapFocus || !showStations || (!showChat && rows.any {it.unread})) FlowRow {
                    if(!showStations) Command("Show stations list"){if(mapFocus)saveFlag("display.map_focus",false);saveFlag("display.stations_visible",true)}
                    if(!showChat && (mapFocus || rows.any {it.unread})) Command("Show messages ("+rows.count {it.unread}+")"){showMessages()}
                }
                val mapStations = (localStations + filtered.filter {MapSymbols.allows(mapSymbols,it)} + listOfNotNull(stations.firstOrNull { (mainFollow || mapRequest?.action=="locate") && it.callsign==selected })).distinctBy { it.callsign }
                if(mainFollow && selected!=null && mapStations.none {it.callsign==selected}) HelpText("Waiting for a position from "+selected)
                val archived by model.archiveMap.stations.collectAsState()
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                    val camera=if(archived.isEmpty()) null else mainMapCamera.value
                    val visibleArchive=remember(archived,camera,maxWidth,maxHeight) {
                        if(camera==null) emptyList() else {
                            val areas=visibleAreas(camera.center.latitude,camera.center.longitude,camera.zoom,
                                maxWidth.value.toDouble()+80,maxHeight.value.toDouble()+80)
                            if(areas.isEmpty()) archived else archived.filter {s->areas.any {s.latitude in it.south..it.north && s.longitude in it.west..it.east}}
                        }
                    }
                    val points=remember(mapStations,visibleArchive,mapSymbols) {
                        if(visibleArchive.isEmpty()) mapStations else (mapStations+visibleArchive.filter {MapSymbols.allows(mapSymbols,it)}).distinctBy {it.callsign}
                    }
                    key(mapConfigurationKey(model)) {MapPanel(points,selected,model,beaconCenter,Modifier.fillMaxSize(),editorEscape=escape,stationMenu=::stationMenu,openSources={if(mapFocus)saveFlag("display.map_focus",false);sourceManager=!sourceManager},openLocation={if(mapFocus)saveFlag("display.map_focus",false);locationPanel=true},onDetail={title,text->if(mapFocus)saveFlag("display.map_focus",false);mapDetail=title to text;detailsPanel=true},request=mapRequest,onCamera={mainMapCamera.value=it;model.recordMapView(it.center.latitude,it.center.longitude,it.zoom)}) { selectStation(it);openTool("Station") }}
                }
            }
            val sideWidth=(model.settings.getProperty("display.chat_width").toIntOrNull() ?: 350).coerceIn(260,700)
            val sideModifier=Modifier.width((if(tools || packetMonitor) sideWidth.coerceAtLeast(420) else sideWidth).dp).fillMaxHeight()
            if(!mapFocus && dock.isOpen) when(dock.active) {
                "Sources"->MapSourceManager(model,sideModifier,sourceDraft){sourceManager=false}
                "Tools"->OperatingToolsPanel(model,selected,sideModifier,toolPage,toolRequest,onNavigate=::navigate,chooseMapArea={offlineChooser=true}){tools=false}
                "Packets"->PacketMonitorPanel(model,sideModifier,selectedPacketStream,openStream={selectedPacketStream=it}){packetMonitor=false}
                "Location"->LocationSearchPanel(model,sideModifier,locationDraft,{mainMapCamera.value?.center?.let {MapLocation(it.latitude,it.longitude)}},
                    {point->mapRequest=StationMapRequest("","coordinates",(mapRequest?.id ?: 0)+1,point)}){locationPanel=false}
                "History"->TrackHistoryPanel(model,historyCall.orEmpty(),sideModifier){historyPanel=false}
                "Details"->mapDetail?.let {MapDetailPanel(it,sideModifier){detailsPanel=false}}
            }
            else if(showChat) ChatPanel(account,selected,::selectStation,rows,model,Modifier.width((model.settings.getProperty("display.chat_width").toIntOrNull() ?: 350).coerceIn(260,700).dp).fillMaxHeight(),focusChat,::stationMenu,{saveFlag("display.chat_visible",false)},messageGroup,{messageGroup=it},hotgStatus,chatDrafts)
        }
    }
    tracking.toList().forEach {call->key(call) {TrackingWindow(model,call,::stationMenu) {tracking.remove(call)}}}
    if(offlineChooser) OfflineAreaChooser(model,remember {mainMapCamera.value},openSettings={offlineChooser=false;openTool("Offline")},openLimits={navigate("settings:Offline")}) {offlineChooser=false}
    if(settings) ConnectionDialog(model) {settings=false}
    if(preferences) PreferencesDialog(model,preferencesPage,preferencesRequest,onNavigate=::navigate,updateContent=updateContent,onCheckUpdates=::checkUpdates,isUpdating=checking,mapCenter={mainMapCamera.value?.center?.let {MapLocation(it.latitude,it.longitude)}}) {preferences=false}
    if(portWorkspace) PortWorkspaceWindow(model,onMonitor={port->openPacketStream(PacketStream(port,"ALL"))}) {portWorkspace=false}
    if(about) AboutWindow(model,checking,updateContent,::checkUpdates) {about=false}
}

internal fun stationJson(stations: List<AprsStation>) = buildJsonObject {
    put("type","FeatureCollection")
    putJsonArray("features") { stations.forEach { s -> addJsonObject {
        put("type","Feature"); putJsonObject("properties") {put("callsign",s.callsign); put("symbol", "${s.symbolTable}${s.symbol}")}
        putJsonObject("geometry") {put("type","Point"); putJsonArray("coordinates") {add(s.longitude); add(s.latitude)}}
    } } }
}.toString()

@Composable @MaplibreComposable
internal fun StationIconLayer(source:GeoJsonSource, stations:List<AprsStation>, symbolPixels:Int=24, select:(String)->Unit) {
    val symbolKeys=stations.map { "${it.symbolTable}${it.symbol}" }.toSortedSet()
    symbolKeys.forEach { symbol ->
        key(symbol) {
            SymbolLayer(id="aprs-station-icon-"+symbol[0].code+"-"+symbol[1].code,source=source,
                filter=feature["symbol"].asString() eq const(symbol),
                iconImage=image(StationSymbols.bitmap(symbol[0],symbol[1],symbolPixels)),iconAllowOverlap=const(true),
                onClick={features->features.firstOrNull()?.properties?.get("callsign")?.jsonPrimitive?.content?.let(select);ClickResult.Consume})
        }
    }
}

@Composable @MaplibreComposable
private fun MapRasterLayer(id:String,url:String,settings:java.util.Properties,kind:String) {
    val source=rememberRasterTileSource(listOf(url),tileSize=settings.getProperty("map.tile_size").toInt()) {
        minZoom=settings.getProperty("map.minimum_zoom").toDouble().toInt()
        maxZoom=settings.getProperty("map.maximum_zoom").toDouble().toInt()
        attributionHtml=settings.getProperty("map.attribution")
    }
    RasterLayer(id=id,source=source,opacity=const(settings.getProperty("map.${kind}_opacity").toFloat()))
}

internal data class StationMapRequest(val call:String,val action:String,val id:Int,val location:MapLocation?=null)
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun MapPanel(stations: List<AprsStation>, selected: String?, model: AppModel, beaconCenter: AprsFix?, modifier: Modifier, editorEscape:EscapeAction?=null, forceFollow:Boolean=false, viewSettings:java.util.Properties=model.settings, stationMenu:(String)->List<ContextMenuItem> = {emptyList()},request:StationMapRequest?=null,onCamera:((CameraPosition)->Unit)?=null,openLocation:()->Unit,onDetail:(String,String)->Unit,openSources:()->Unit,select: (String)->Unit) {
    var objectDraft by remember {mutableStateOf<MapObjectDraft?>(null)}
    DisposableEffect(editorEscape,objectDraft) {
        if(objectDraft!=null) editorEscape?.cancelEditor={objectDraft=null}
        onDispose {editorEscape?.cancelEditor=null}
    }
    val objectRevision by model.settingsRevision.collectAsState()
    val importedPoints by model.imports.content.collectAsState()
    val orbitPoints by model.satellites.positions.collectAsState()
    val configuredObjects=remember(objectRevision) {model.entities.filter {it.getProperty("source")=="fixed" && it.getProperty("location_set","true")!="false"}.map {e->AprsStation(e.getProperty("name"),e.getProperty("latitude").toDouble(),e.getProperty("longitude").toDouble(),e.getProperty("symbol_table").single(),e.getProperty("symbol").single(),e.getProperty("comment"),System.currentTimeMillis())}}
    val preview=objectDraft?.preview()
    val extraPoints=importedPoints.waypoints.map {AprsStation(it.name.take(9),it.fix.latitude,it.fix.longitude,it.symbolTable,it.symbol,it.comment,System.currentTimeMillis())}+orbitPoints.map {AprsStation(it.name.take(9),it.latitude,it.longitude,'/','S',it.name,System.currentTimeMillis())}+configuredObjects.filter {it.callsign!=objectDraft?.original?.getProperty("name")}+listOfNotNull(preview)
    fun selectPoint(call:String){if(stations.any {it.callsign==call})select(call) else extraPoints.firstOrNull {it.callsign==call}?.let {onDetail(it.comment.ifBlank {it.callsign},"${it.latitude}, ${it.longitude}")}}


    val preferencesRevision by model.settingsRevision.collectAsState()
    val density = LocalDensity.current.density
    val variants = remember(viewSettings,preferencesRevision) { ServicePreferences.projectTileVariants(viewSettings) }
    val detailed = ServicePreferences.preferDetailedTiles(model.settings.getProperty(ServicePreferences.TILE_RESOLUTION_KEY),density)
    val offline = viewSettings.getProperty("offline.enabled").toBoolean()
    val adaptiveBase = remember(variants) {
        variants?.let { model.offline.adaptiveTemplate(it,detailed,offline) }
    }
    DisposableEffect(adaptiveBase) { onDispose { adaptiveBase?.let(model.offline::removeAdaptiveTemplate) } }
    SideEffect { adaptiveBase?.selection=AdaptiveTileSource.Selection(detailed,offline) }
    val mapSettings = remember(adaptiveBase) { mapSettings(model,viewSettings) }
    val style = remember(mapSettings) { BaseStyle.Json(ServicePreferences.style(mapSettings,includeBaseAndOverlay=adaptiveBase==null)) }
    var renderedRaster by remember(adaptiveBase) { mutableStateOf(0L) }
    var requestedRaster by remember(adaptiveBase) { mutableStateOf(0L) }
    LaunchedEffect(adaptiveBase) {
        adaptiveBase?.changes?.collectLatest { revision ->
            if(revision!=0L) {
                delay(250)
                requestedRaster=revision
            }
        }
    }
    LaunchedEffect(adaptiveBase) {
        if(adaptiveBase!=null) while(true) {delay(11_000); adaptiveBase.retry()}
    }
    val historyRevision by model.archive.revision.collectAsState()
    val selectedPath by remember(selected) {model.tactical.paths.map {it[selected]}.distinctUntilChanged()}.collectAsState(initial=null)
    val webWarnings by model.weatherAlerts.alerts.collectAsState()
    val legacyWarnings by model.legacyWeather.alerts.collectAsState()
    val warnings=webWarnings+legacyWarnings
    val weather by model.archive.weather.collectAsState()
    var clock by remember {mutableStateOf(System.currentTimeMillis())}
    LaunchedEffect(Unit) {while(true) {delay(1000);clock=System.currentTimeMillis()}}
    // The timer triggers expiry updates, but newly received packets can be newer
    // than its last tick. Use the current time when recalculating their age.
    val imported by model.imports.content.collectAsState()
    val localMap by model.imports.localMap.collectAsState()
    val orbits by model.satellites.positions.collectAsState()
    val geometry=remember(stations,selected,selectedPath,warnings,clock,preferencesRevision,imported,orbits) {tacticalGeometry(stations,selected,selectedPath?.let {mapOf(it.call to it)}.orEmpty(),warnings,viewSettings,System.currentTimeMillis())+imported.shapes+model.satellites.geometry(System.currentTimeMillis())}
    var trail by remember(selected) {mutableStateOf<List<AprsFix>>(emptyList())}
    var trackingFollow by remember { mutableStateOf(true) }
    val follow = if(forceFollow) trackingFollow else remember(preferencesRevision) { model.settings.getProperty("display.follow").toBoolean() }
    fun setMapFollow(enabled: Boolean) {
        if(forceFollow) {
            trackingFollow=enabled
        } else {
            val edited=java.util.Properties().apply {
                putAll(model.settings)
                setProperty("display.follow",enabled.toString())
                setProperty("display.follow_call",selected.takeIf {enabled}.orEmpty())
            }
            model.savePreferences(edited,model.entities)
        }
    }
    val scope=rememberCoroutineScope()
    LaunchedEffect(selected,historyRevision) {trail=selected?.let {model.archive.track(it)} ?: emptyList()}

    val ownPosition by model.beaconState.collectAsState()
    val startingView=remember {if(!forceFollow && viewSettings===model.settings)model.currentMapView() else LastMapView.initial(viewSettings)}
    val initial=remember {Position(startingView.longitude,startingView.latitude)}
    val initialCamera=remember {CameraPosition(center=if(forceFollow) stations.firstOrNull {it.callsign==selected}?.let {Position(it.longitude,it.latitude)} ?: initial else initial,zoom=startingView.zoom)}
    var labelCamera by remember {mutableStateOf(initialCamera)}
    var dimensions by remember {mutableStateOf(androidx.compose.ui.unit.IntSize.Zero)}
    val points=(listOfNotNull(preview)+stations.filter {it.callsign!=objectDraft?.original?.getProperty("name")}+extraPoints).distinctBy {it.callsign}
    val data = remember(points) { GeoJsonData.JsonString(stationJson(points)) }
    val labels=remember(points,selected,labelCamera,dimensions,density,preferencesRevision,viewSettings,weather,clock/60000) {
        val eligible=when(viewSettings.getProperty("tactical.labels")) {
            "all"->points.map {it.callsign}
            "selected"->extraPoints.map {it.callsign}+listOfNotNull(selected)
            else->extraPoints.map {it.callsign}
        }
        placeMapLabels(points,eligible.toSet(),selected,labelCamera.center.latitude,labelCamera.center.longitude,labelCamera.zoom,
            dimensions.width.toDouble()/density,dimensions.height.toDouble()/density,viewSettings.getProperty("tactical.maximum_labels").toInt(),viewSettings.getProperty("display.symbol_pixels","24").toInt()) {station->
            val bitmap=StationSymbols.label(stationLabel(station,viewSettings,weather[station.callsign]))
            bitmap.width to bitmap.height
        }
    }
    val software=SoftwareMap.current
    val layers: @Composable @MaplibreComposable (Boolean) -> Unit = { drawStationLayers ->
        if(adaptiveBase!=null) {
            listOf(renderedRaster,requestedRaster).distinct().forEach { revision -> key(revision) {
                MapRasterLayer("base-raster-$revision",adaptiveBase.url(revision),mapSettings,"base")
            } }
            if(mapSettings.getProperty("map.overlay_enabled").toBoolean())
                MapRasterLayer("adaptive-overlay",mapSettings.getProperty("map.overlay_url"),mapSettings,"overlay")
        }
        localMap?.let {local->
            val localSource=rememberGeoJsonSource(GeoJsonData.JsonString(local.lines))
            LineLayer(id="local-osm",source=localSource,color=const(Color(0xFF476976)),width=const(1.6.dp))
        }
        TacticalLayers(geometry) {onDetail("${it.severity}: ${it.event}",it.headline+"\n"+it.description+"\nExpires ${it.expires}")}
        if(viewSettings.getProperty("display.trails").toBoolean() && trail.size>1) {
            val trailSource=rememberGeoJsonSource(GeoJsonData.JsonString(trailJson(trail,viewSettings.getProperty("history.trail_gap_km").toInt())))
            LineLayer(id="station-trail",source=trailSource,color=const(Color(0xFFB33E20)),width=const(3.dp))
        }
        if (drawStationLayers) {
            val source=remember(data) { GeoJsonSource("aprs-station-points",data) }
            CircleLayer(id="aprs-stations",source=source,radius=const(7.dp),color=const(Color(0xFF006D65)),strokeWidth=const(2.dp),strokeColor=const(Color.White),hitPadding=8.dp,
                onClick={features -> features.firstOrNull()?.properties?.get("callsign")?.jsonPrimitive?.content?.let {selectPoint(it)}; ClickResult.Consume})
            if(viewSettings.getProperty("display.symbols").toBoolean()) {
                StationIconLayer(source,points,viewSettings.getProperty("display.symbol_pixels","24").toInt(),::selectPoint)
            }
            labels.forEach {(station,dx,dy)->key("label-${station.callsign}") {
                val source=remember(station.callsign,station.latitude,station.longitude,station.symbolTable,station.symbol) {
                    GeoJsonSource("aprs-label-${station.callsign}",GeoJsonData.JsonString(stationJson(listOf(station))))
                }
                SymbolLayer(id="label-${station.callsign}",source=source,iconImage=image(StationSymbols.label(stationLabel(station,viewSettings,weather[station.callsign]))),
                    iconOffset=const(DpOffset(dx.dp,dy.dp)),iconAllowOverlap=const(true),onClick={selectPoint(station.callsign);ClickResult.Consume})
            }}
        }
    }
    val state=rememberDesktopMapState(baseStyle=style,initialCameraPosition=initialCamera) { layers(true) }
    var simpleMap by remember(viewSettings.getProperty("map.basic_renderer")) {mutableStateOf(!MapEngineAvailability.available || viewSettings.getProperty("map.basic_renderer","false").toBoolean())}
    val rasterUrl=remember(adaptiveBase,mapSettings) {
        when {
            !mapSettings.getProperty("map.online_enabled").toBoolean() -> null
            adaptiveBase!=null -> adaptiveBase.url
            offline -> mapSettings.getProperty("map.tile_url")
            else -> model.offline.onlineTemplate(viewSettings.getProperty("map.tile_url"))
        }
    }
    suspend fun moveMap(update:CameraUpdate) {
        if(simpleMap) state.setCameraPosition(state.cameraPosition.copy(center=update.center ?: state.cameraPosition.center,zoom=update.zoom ?: state.cameraPosition.zoom))
        else state.moveDesktopCamera(software,update)
    }
    val mapReady=simpleMap || software || state.style.loadState == StyleLoadState.Ready
    LaunchedEffect(request,mapReady){
        if(request!=null && mapReady){
            if(request.location!=null) {
                if(follow)setMapFollow(false)
                moveMap(CameraUpdate(center=Position(request.location.longitude,request.location.latitude),bearing=0.0,pitch=0.0))
                return@LaunchedEffect
            }
            if(request.action!="locate"){
                setMapFollow(request.action=="follow")
            }
            if(request.action!="unfollow")(stations+model.stations.value).firstOrNull {it.callsign==request.call}?.let {
                moveMap(CameraUpdate(center=Position(it.longitude,it.latitude)))
            }
        }
    }
    var menuTarget by remember {mutableStateOf<Pair<String,DpOffset>?>(null)}
    var mapMenu by remember {mutableStateOf<Pair<MapLocation,DpOffset>?>(null)}
    var overlapMenu by remember {mutableStateOf<Pair<List<String>,DpOffset>?>(null)}
    val camera=state.cameraPosition
    SideEffect {labelCamera=camera;onCamera?.invoke(camera)}
    val viewport=remember {Any()}
    DisposableEffect(viewport){onDispose {model.viewAreas(viewport,emptyList())}}
    LaunchedEffect(mapReady,camera.center,camera.zoom,dimensions,density) {
        if(mapReady) {
            delay(750)
            val areas=visibleAreas(camera.center.latitude,camera.center.longitude,camera.zoom,
                dimensions.width.toDouble()/density,dimensions.height.toDouble()/density)
            model.viewAreas(viewport,areas)
        }
    }
    var mapError by remember {mutableStateOf(if(MapEngineAvailability.available) "" else "Basic map is active because Full map is unavailable on this computer.")}
    LaunchedEffect(state) {
        if(System.getProperty("aprserj64.probe") == "true") {
            delay(15_000)
            val point=state.screenLocationFromPosition(initial)
            if(point != null) {
                val hits=state.queryRenderedFeatures(point,layerIds=setOf("aprs-stations"))
                println("MAP_PROBE bearing=${state.cameraPosition.bearing} zoom=${state.cameraPosition.zoom} hits=${hits.map { it.properties?.get("callsign") }}")
            } else System.err.println("MAP_PROBE failed: no rendered viewport")
        }
    }
    LaunchedEffect(state) {state.events.collect { event -> when(event) {
        MapEvent.StyleLoaded -> {mapError=""; println("MAP style loaded")}
        MapEvent.Idle -> {
            if(adaptiveBase!=null && state.style.layers["base-raster-$requestedRaster"]!=null) renderedRaster=requestedRaster
            if(System.getProperty("aprserj64.probe")=="true") println("MAP idle")
        }
        is MapEvent.StyleLoadFailed -> {mapError="Unable to load the map style: ${event.reason}"; System.err.println("MAP style failed: ${event.reason}")}
        is MapEvent.SourceDataFailed -> {
            mapError="Unable to load map data for ${event.sourceId}"
            System.err.println("MAP source failed: ${event.sourceId}")
        }
        is MapEvent.FrameRendered -> if(event.stats?.frameCount == 1L) println("MAP_FIRST_FRAME ${event.stats}")
        else -> Unit
    } } }
    LaunchedEffect(selected,mapReady) {
        if(mapReady) stations.firstOrNull {it.callsign==selected}?.let {
            moveMap(CameraUpdate(center=Position(it.longitude,it.latitude),bearing=0.0,pitch=0.0))
        }
    }
    val followed=stations.firstOrNull {it.callsign==selected}
    LaunchedEffect(mapReady,follow,objectDraft,followed?.latitude,followed?.longitude) {if(mapReady && follow && objectDraft==null && followed!=null) moveMap(CameraUpdate(center=Position(followed.longitude,followed.latitude),bearing=0.0,pitch=0.0))}
    LaunchedEffect(beaconCenter,mapReady) {if(mapReady) beaconCenter?.let {moveMap(CameraUpdate(center=Position(it.longitude,it.latitude),zoom=if(it==localMap?.center) 16.0 else null,bearing=0.0,pitch=0.0))}}
    fun stationAt(location:Position):AprsStation? {
        val camera=state.cameraPosition
        val width=dimensions.width/density.toDouble();val height=dimensions.height/density.toDouble()
        val (x,y)=mapScreenPoint(location.latitude,location.longitude,camera.center.latitude,camera.center.longitude,camera.zoom,width,height)
        return hitMapStation(points,labels,x,y,camera.center.latitude,camera.center.longitude,camera.zoom,width,height,viewSettings.getProperty("display.symbol_pixels","24").toInt()) {
            StationSymbols.label(stationLabel(it,viewSettings,weather[it.callsign])).let {image->image.width to image.height}
        }
    }
    BoxWithConstraints(modifier.onSizeChanged {dimensions=it}.pointerInput(state,software,simpleMap,points,labels) {
        awaitPointerEventScope {
            while(true){
                val event=awaitPointerEvent(PointerEventPass.Initial)
                if(objectDraft==null && event.type==PointerEventType.Press && event.buttons.isSecondaryPressed){
                    val point=event.changes.first().position
                    event.changes.forEach {it.consume()}
                    val anchor=DpOffset(point.x.toDp(),point.y.toDp())
                    scope.launch {
                        val camera=state.cameraPosition
                        val location=offsetPosition(camera.center,camera.zoom,(point.x-dimensions.width/2.0)/density,(point.y-dimensions.height/2.0)/density)
                        val hits=hitMapStations(points,labels,point.x/density.toDouble(),point.y/density.toDouble(),camera.center.latitude,camera.center.longitude,camera.zoom,dimensions.width/density.toDouble(),dimensions.height/density.toDouble(),viewSettings.getProperty("display.symbol_pixels","24").toInt()) {StationSymbols.label(stationLabel(it,viewSettings,weather[it.callsign])).let {image->image.width to image.height}}
                        if(hits.size>1)overlapMenu=hits.map {it.callsign} to anchor
                        else if(hits.size==1)menuTarget=hits.single().callsign to anchor
                        else mapMenu=MapLocation(location.latitude,location.longitude) to anchor
                    }
                }
            }
        }
    }) {
        if(simpleMap) RasterStationMap(state,rasterUrl,mapSettings.getProperty("map.tile_size").toInt(),mapSettings.getProperty("map.maximum_zoom").toDouble().toInt(),
            points,labels,viewSettings.getProperty("display.symbols").toBoolean(),{stationLabel(it,viewSettings,weather[it.callsign])},::selectPoint,viewSettings.getProperty("display.symbol_pixels","24").toInt())
        else if(software) SoftwareMapImage(state,style,listOf(geometry,trail,requestedRaster,localMap,preferencesRevision),
            viewSettings.getProperty("map.minimum_zoom").toDouble(),viewSettings.getProperty("map.maximum_zoom").toDouble(),
            foreground={renderedCamera -> StationMapForeground(renderedCamera,points,labels,viewSettings.getProperty("display.symbols").toBoolean(),{stationLabel(it,viewSettings,weather[it.callsign])},viewSettings.getProperty("display.symbol_pixels","24").toInt())},
            tapped={location -> stationAt(location)?.let {selectPoint(it.callsign)} },layers={ layers(false) })
        else MaplibreMap(state=state,interactions=MapInteractions {camera {rotate {enabled=false}; pitch {enabled=false}}},
            cameraConstraints=CameraConstraints {maxPitch=0.0; minZoom=viewSettings.getProperty("map.minimum_zoom").toDouble(); maxZoom=viewSettings.getProperty("map.maximum_zoom").toDouble()},renderOptions=RenderOptions {maximumFps=viewSettings.getProperty("map.maximum_fps").toInt()}, overlay={})
        objectDraft?.let {draft->
            Box(Modifier.fillMaxSize().pointerInput(state,draft) {
                awaitPointerEventScope {
                    var dragging=false
                    while(true) {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        val change=event.changes.firstOrNull()?:continue
                        val point=change.position
                        val c=state.cameraPosition
                        if(event.type==PointerEventType.Press && event.buttons.isPrimaryPressed) {
                            val hit=draft.point()?.let {p->val (x,y)=mapScreenPoint(p.latitude,p.longitude,c.center.latitude,c.center.longitude,c.zoom,dimensions.width/density.toDouble(),dimensions.height/density.toDouble());kotlin.math.hypot(point.x/density-x,point.y/density-y)<=24}?:false
                            dragging=draft.choosing || hit
                        }
                        if(dragging && (event.buttons.isPrimaryPressed || event.type==PointerEventType.Release)) {
                            val p=offsetPosition(c.center,c.zoom,(point.x-dimensions.width/2.0)/density,(point.y-dimensions.height/2.0)/density)
                            draft.place(MapLocation(p.latitude,p.longitude));draft.choosing=false
                        }
                        if(event.type==PointerEventType.Release)dragging=false
                        event.changes.forEach {it.consume()}
                    }
                }
            })
        }
        MapReadout(camera,viewSettings,ownPosition.position,clock)
        Column(Modifier.align(Alignment.TopStart).padding(6.dp).background(Panel.copy(alpha=0.94f)).padding(6.dp)) {
            FlowRow {
                ActionIcon(AppIcons.Add,"Zoom in") {scope.launch {moveMap(CameraUpdate(zoom=(state.cameraPosition.zoom+1).coerceAtMost(viewSettings.getProperty("map.maximum_zoom").toDouble())))}}
                ActionIcon(AppIcons.Remove,"Zoom out") {scope.launch {moveMap(CameraUpdate(zoom=(state.cameraPosition.zoom-1).coerceAtLeast(viewSettings.getProperty("map.minimum_zoom").toDouble())))}}
                HelpTextButton("Restore your saved home location and zoom",onClick={scope.launch {setMapFollow(false);val home=MapHome.view(model.settings);moveMap(CameraUpdate(center=Position(home.longitude,home.latitude),zoom=home.zoom,bearing=0.0,pitch=0.0))}}){HelpText("Home")}
                HelpTextButton("Save this map location and zoom as Home",onClick={val edited=java.util.Properties().apply {putAll(model.settings)};MapHome.save(edited,LastMapView(camera.center.latitude,camera.center.longitude,camera.zoom));model.savePreferences(edited,model.entities)}){HelpText("Save home")}
                HelpTextButton("Center on my current station position",onClick={scope.launch {setMapFollow(false);val fix=ownPosition.position?.takeIf {it.current}?.fix;moveMap(CameraUpdate(center=Position(fix?.longitude ?: model.settings.getProperty("position.longitude").toDouble(),fix?.latitude ?: model.settings.getProperty("position.latitude").toDouble()),bearing=0.0,pitch=0.0))}}){HelpText("Me")}
                HelpTextButton(UiHelp.action(if(follow) "Following" else "Follow station"),onClick={setMapFollow(!follow)},enabled=selected!=null || follow){HelpText(if(follow) "Following" else "Follow")}
                HelpTextButton(mapModeHelp(simpleMap),enabled=MapEngineAvailability.available,onClick={
                    val next=!simpleMap
                    val edited=java.util.Properties().apply {putAll(model.settings);setProperty("map.basic_renderer",next.toString())}
                    if(model.savePreferences(edited,model.entities)) simpleMap=next
                }) {HelpText(mapModeLabel(simpleMap))}
                ActionIcon(AppIcons.Search,"Go to coordinates") {openLocation()}
                HelpTextButton("Choose a saved map source or manage tile caches",onClick=openSources){HelpText("Sources")}
                HelpTextButton("Create a local object with a location chosen on the map",enabled=objectDraft==null,onClick={objectDraft=MapObjectDraft(null)}){HelpText("New object")}
                HelpTextButton("Hide other panels and controls, or restore your saved layout",onClick={model.updateFeature("display.map_focus",(!model.settings.getProperty("display.map_focus","false").toBoolean()).toString())}){HelpText(if(model.settings.getProperty("display.map_focus","false").toBoolean())"Restore" else "Focus")}
            }
            if(followed!=null) HelpText(navigationSummary(model,followed),fontSize=11.sp,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        menuTarget?.let {(call,anchor)->
            Box(Modifier.offset(anchor.x,anchor.y)){
                DropdownMenu(expanded=true,onDismissRequest={menuTarget=null}){
                    model.entities.firstOrNull {it.getProperty("name")==call && it.getProperty("source")=="fixed"}?.let {entity->
                        DropdownMenuItem(onClick={menuTarget=null;objectDraft=MapObjectDraft(java.util.Properties().apply {putAll(entity)})}){HelpText("Move object…")}
                    }
                    stationMenu(call).forEach {action->DropdownMenuItem(onClick={menuTarget=null;action.onClick()}){HelpText(action.label)}}
                }
            }
        }
        overlapMenu?.let {(calls,anchor)->Box(Modifier.offset(anchor.x,anchor.y)) {DropdownMenu(expanded=true,onDismissRequest={overlapMenu=null}) {
            calls.forEach {call->DropdownMenuItem(onClick={overlapMenu=null;menuTarget=call to anchor}){HelpText(call)}}
        }}}
        mapMenu?.let {(location,anchor)->Box(Modifier.offset(anchor.x,anchor.y)) {DropdownMenu(expanded=true,onDismissRequest={mapMenu=null}) {
            DropdownMenuItem(onClick={mapMenu=null;objectDraft=MapObjectDraft(null,location)}){HelpText("Create object here…")}
        }}}
        val attribution=if(localMap!=null) (listOf(viewSettings.getProperty("map.attribution"),"© OpenStreetMap contributors").distinct().joinToString(" · "))
            else viewSettings.getProperty("map.attribution")
        HelpText(attribution,Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color.White.copy(alpha=0.88f))
            .clickable {Desktop.getDesktop().browse(URI(viewSettings.getProperty("map.attribution_url")))}.padding(5.dp),color=Color(0xFF263740),fontSize=11.sp)
        if(mapError.isNotEmpty()) HelpText(mapError,Modifier.align(Alignment.BottomStart).padding(start=12.dp,bottom=36.dp).widthIn(max=420.dp).background(Panel).padding(10.dp),color=Accent,fontSize=12.sp)
        objectDraft?.let {draft->MapObjectEditor(draft,Modifier.align(Alignment.CenterEnd).widthIn(max=maxWidth).width(330.dp).fillMaxHeight(),save={if(draft.save(model))objectDraft=null},cancel={objectDraft=null})}
    }
}

private data class MessageGroup(val server:String,val name:String)

@Composable private fun ChatPanel(
    account:String, peer:String?, select:(String?)->Unit, all:List<ChatRow>, model:AppModel,
    modifier:Modifier, focusRequest:Int, stationMenu:(String)->List<ContextMenuItem>, hide:()->Unit,
    groupChat:MessageGroup?, openGroup:(MessageGroup?)->Unit, hotgStatus:String,
    drafts:MutableMap<Pair<String,String?>,String>,
) {
    var discovery by remember(account) {mutableStateOf<DiscoveryList?>(null)}
    var sms by remember(account,peer,focusRequest) {mutableStateOf<String?>(null)}
    val groupServer=model.settings.getProperty("groups.server")
    fun groupFor(row:ChatRow):MessageGroup? {
        val server=announcementServer(row,groupServer)
        return groupIn(row,server)?.let {MessageGroup(server,it)}
    }
    fun label(row:ChatRow)=smsPeer(row)?.let {"SMS @$it"}
        ?: groupFor(row)?.let {"${it.name} · ${it.server}"} ?: row.peer
    fun openRow(row:ChatRow) {
        val number=smsPeer(row)
        val group=groupFor(row)
        when {
            number!=null -> sms=number
            group!=null -> openGroup(group)
            else -> select(row.peer)
        }
    }
    val fieldFocus=remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(focusRequest,groupChat,sms){if(focusRequest>0 && groupChat==null && sms==null) fieldFocus.requestFocus()}
    val scope=rememberCoroutineScope()
    var recipient by remember {mutableStateOf("")}
    val draftKey=account to peer
    val draft=drafts[draftKey].orEmpty()
    var deliveryOptions by remember(account,peer) {mutableStateOf(false)}
    var sending by remember {mutableStateOf(false)}
    var chatOptions by remember(account,peer) {mutableStateOf(ChatOptions())}
    LaunchedEffect(account,peer) {if(peer!=null)chatOptions=model.database.options(account,peer)}
    val canSubmit=peer!=null && !sending && AprsMessages.validLongText(draft) && AprsProtocol.validCallsign(account) && AprsProtocol.validCallsign(peer) && account!=peer
    fun submitDraft() {
        if(!canSubmit || sending || drafts[draftKey]!=draft)return
        val submitted=draft;val key=draftKey;sending=true
        scope.launch {try {model.send(peer,submitted);if(drafts[key]==submitted) drafts.remove(key)} catch(_:Exception){model.error.value="Unable to save this message."} finally {sending=false}}
    }
    val focusManager=LocalFocusManager.current
    val history=all.filter {it.peer==peer && groupFor(it)==null}
    LaunchedEffect(account,peer,history,groupChat,sms){
        if(peer!=null && groupChat==null && sms==null)
            model.database.markDisplayed(account,peer,history.filter {it.unread}.map {it.id})
    }
    val cards=history.groupBy {if(it.multipartId==0L) -it.id else it.multipartId}.values.toList()
    val list=rememberLazyListState()
    LaunchedEffect(peer,cards.lastOrNull()?.first()?.id,groupChat,sms) {
        if(cards.isNotEmpty() && groupChat==null && sms==null) list.scrollToItem(cards.lastIndex)
    }
    SidebarPanel("Messages",modifier,onClose=hide,closeLabel="Hide",headerActions={
        if(peer!=null || groupChat!=null || sms!=null) Command("Inbox"+all.count {it.unread}.let {if(it>0) " ($it)" else ""}) {
            sms=null;openGroup(null);select(null)
        }
    }) {
        if(groupChat!=null) {
            GroupChatPanel(model,account,all,groupChat.name,stationMenu,server=groupChat.server,
                hotgStatus=hotgStatus)
            return@SidebarPanel
        }
        if(sms!=null) {
            SmsPanel(account,model,all,sms.orEmpty())
            return@SidebarPanel
        }
        if(peer==null) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Command(if(discovery==null) "Find operators" else "Back to conversations"){discovery=if(discovery==null) DiscoveryList.PRESENT else null}
                Command("Groups"){openGroup(MessageGroup(groupServer,""))}
                Command("New SMS"){sms=""}
            }
            Row(Modifier.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                HelpField(UiHelp.field("Callsign-SSID"),recipient,{recipient=it.trim().uppercase()},Modifier.weight(1f).focusRequester(fieldFocus),label={HelpText("Callsign-SSID")},singleLine=true,fill=true)
                HelpTextButton(UiHelp.action("Chat"),onClick={select(recipient)},enabled=AprsProtocol.validCallsign(recipient)&&recipient!=account&&account.isNotBlank()) {HelpText("Chat")}
            }
            val category=discovery
            if(category!=null) {
                ChoiceMenu("Show",category.name,DiscoveryList.entries.map {it.name to it.label},Modifier.fillMaxWidth()) { discovery=DiscoveryList.valueOf(it) }
                model.settingsRevision.collectAsState().value
                val advertise=model.settings.getProperty("beacon.operator_present").toBoolean()
                Row(verticalAlignment=Alignment.CenterVertically) {
                    HelpCheckbox(UiHelp.action("Advertise my presence"),advertise,{checked->
                        val edited=java.util.Properties().apply {putAll(model.settings);setProperty("beacon.operator_present",checked.toString())}
                        model.savePreferences(edited,model.entities)
                    })
                    HelpText("Advertise my presence on beacons",fontSize=12.sp)
                }
                HelpText(when(category) {
                    DiscoveryList.PRESENT -> "Stations heard with [OP] or a legacy O overlay in the last 15 minutes. O overlays can have other meanings."
                    DiscoveryList.CAPABLE -> "Stations that advertised messaging in a position report in the last 24 hours."
                    DiscoveryList.REPLIES -> "Replies heard in the last 15 minutes, sent back to the original station within 15 minutes."
                },fontSize=12.sp,color=Muted)
                var now by remember {mutableStateOf(System.currentTimeMillis())}
                LaunchedEffect(Unit) {while(true){now=System.currentTimeMillis();delay(3000)}}
                val replyRevision=if(category==DiscoveryList.REPLIES) model.chatDiscovery.replyChanges.collectAsState().value else 0L
                val candidates=remember(category,account,now,replyRevision) {
                    model.chatDiscovery.list(category,System.currentTimeMillis(),account)
                }
                LazyColumn(Modifier.weight(1f)) {
                    if(candidates.isEmpty()) item {HelpText("No matching stations heard yet.",Modifier.padding(vertical=12.dp),color=Muted)}
                    items(candidates,key={it.call}) {station->
                        Column(Modifier.fillMaxWidth().clickable {select(station.call)}.padding(vertical=8.dp)) {
                            HelpText(station.call,fontWeight=FontWeight.Bold)
                            val age=(now-station.time)/60_000
                            HelpText(station.detail+" · "+(if(age==0L) "just now" else "$age min ago"),fontSize=12.sp,color=Muted)
                        }
                        Divider()
                    }
                }
                return@SidebarPanel
            }
            val threads=all.groupBy(::label).values.sortedWith(
                compareByDescending<List<ChatRow>> {thread->thread.any {it.unread}}
                    .thenByDescending {it.last().time}
            )
            LazyColumn(Modifier.weight(1f)) {
                if(threads.isEmpty()) item {HelpText("Enter a callsign to start a conversation.",color=Muted)}
                items(threads,key={label(it.last())}) {thread ->
                Column(Modifier.fillMaxWidth().clickable {openRow(thread.last())}.padding(vertical=12.dp)) {
                    val last=thread.last();val n=thread.count {it.unread}
                    HelpText(label(last)+" · "+(if(n>0) "$n unread" else if(last.outgoing) "Sent" else "Received"),color=conversationColor(n>0,last.outgoing),fontWeight=FontWeight.Bold)
                    HelpText(thread.last().body,maxLines=2,color=Muted,fontSize=12.sp)
                }; Divider()
            } }
        } else {
            HelpText(peer,Modifier.padding(top=8.dp),fontSize=16.sp,fontWeight=FontWeight.Bold)
            HelpText("As ${account.ifBlank {"—"}}",fontSize=12.sp,color=Muted)
            if(peer=="ANSRVR" || peer==groupServer) Command("Group commands"){openGroup(MessageGroup(peer,""))}
            HelpTextButton(UiHelp.action(if(deliveryOptions) "Hide delivery options" else "Delivery: "+when(chatOptions.route){"rf"->"Radio only";"is"->"Internet only";else->"Automatic"}),onClick={deliveryOptions=!deliveryOptions}) {HelpText(if(deliveryOptions) "Hide delivery options" else "Delivery: "+when(chatOptions.route){"rf"->"Radio only";"is"->"Internet only";else->"Automatic"})}
            if(deliveryOptions) {
                ChoiceMenu("Send via",chatOptions.route,listOf("best" to "Automatic (recommended)","rf" to "Radio only","is" to "Internet only"),Modifier.fillMaxWidth()) {route->scope.launch {val next=chatOptions.copy(route=route);model.database.saveOptions(account,peer,next);chatOptions=next}}
                Row(verticalAlignment=Alignment.CenterVertically) {HelpCheckbox(UiHelp.action("Request acknowledgment"),chatOptions.requestAck,{checked->scope.launch {val next=chatOptions.copy(requestAck=checked);model.database.saveOptions(account,peer,next);chatOptions=next}});HelpText("Request acknowledgment",fontSize=12.sp)}
            }
            LazyColumn(Modifier.weight(1f).padding(vertical=12.dp),state=list,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                items(cards,key={it.first().id}) {segments ->
                    val parts=if(segments.first().multipartId!=0L)segments.sortedBy {it.body.substringAfter('(').substringBefore('/').toIntOrNull()} else segments
                    val first=parts.first()
                    var details by remember {mutableStateOf(false)}
                    MessageBubble(first.outgoing) {
                    if(first.multipartId!=0L) {
                        HelpText(parts.joinToString(""){it.body.substringAfter(") ")})
                        val total=first.body.substringAfter('/').substringBefore(')')
                        HelpText(if(first.outgoing)parts.count {it.status=="ACKNOWLEDGED"}.toString()+"/"+total+" acknowledged" else parts.size.toString()+"/"+total+" received")
                        Command(if(details) "Hide packets" else "Show packets"){details=!details}
                    }
                    if(first.multipartId==0L || details) parts.forEach { row ->
                    if(first.multipartId!=0L) HelpText("Packet ID "+row.wireId)
                    HelpText(if(row.outgoing) "You" else row.peer,color=Accent,fontSize=11.sp)
                    HelpText(row.body,Modifier.padding(vertical=5.dp),fontSize=14.sp)
                    if(row.outgoing && row.status in listOf("NO_ACK","REJECTED")) HelpTextButton(UiHelp.action("Retry as new message"),onClick={scope.launch {model.database.retry(account,row.id)}}) {HelpText("Retry as new message")}
                    val deliveryStatus = when (row.status) {
                        "QUEUED" -> "Queued — waiting for a connection or eligible route"
                        "SENDING" -> "Sending…"
                        "WAITING" -> "Sent — waiting for acknowledgment"
                        "ACKNOWLEDGED" -> "Delivered — acknowledgment received"
                        "SENT" -> "Sent — acknowledgment not requested"
                        "NO_ACK" -> "No acknowledgment — delivery unconfirmed"
                        "REJECTED" -> "Rejected by recipient"
                        "RECEIVED" -> "Received"
                        else -> row.status.replace('_', ' ')
                    }
                    HelpText(deliveryStatus,fontSize=12.sp,color=if(row.status=="ACKNOWLEDGED") Accent else Muted)
                    HelpText(messageTime(row.time)+
                        if(row.outgoing && row.attempts>0) " · ${row.attempts} delivery attempt${if(row.attempts==1) "" else "s"}" else "",
                        fontSize=10.sp,color=Muted)
                } } }
            }
            OutlinedTextField(draft,{drafts[draftKey]=it},Modifier.fillMaxWidth().focusRequester(fieldFocus).onPreviewKeyEvent {event->
                when {
                    event.key==Key.Enter || event.key==Key.NumPadEnter -> {if(event.type==KeyEventType.KeyUp) submitDraft();true}
                    event.type==KeyEventType.KeyDown && event.key==Key.Tab -> {focusManager.moveFocus(if(event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next);true}
                    else -> false
                }
            }.padding(top=8.dp),label={Text("Message")},maxLines=3)
            if(draft.isNotEmpty() && !AprsMessages.validLongText(draft)) HelpText("Use 1–300 printable English characters; no line breaks, {, | or ~.",fontSize=12.sp,color=MaterialTheme.colors.error)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                val parts=if(AprsMessages.validLongText(draft)) AprsMessages.split(draft) else emptyList()
                val used=parts.lastOrNull()?.let {if(parts.size>1) it.substringAfter(") ").length else it.length} ?: 0
                val capacity=if(parts.size>1) 61 else 67
                HelpText(draft.length.toString()+"/300 · $used/$capacity · "+parts.size.coerceAtLeast(1)+" packet(s)",color=Muted,fontSize=10.sp)
                Spacer(Modifier.weight(1f))
                HelpButton(UiHelp.action("Send"),onClick={submitDraft()},enabled=canSubmit) {Icon(AppIcons.Send,null,Modifier.size(16.dp));Spacer(Modifier.width(6.dp));HelpText("Send")}
            }
        }
    }
}

@Composable private fun ConnectionDialog(model: AppModel, dismiss: ()->Unit) {
    var call by remember {mutableStateOf(model.settings.getProperty("callsign",""))}
    var pass by remember {mutableStateOf(model.settings.getProperty("passcode",""))}
    var manual by remember {mutableStateOf(ConnectionSetup.problem(call,pass)==null)}
    var legacy by remember {mutableStateOf<LegacyImport?>(null)}
    var extra by remember {mutableStateOf(true)}
    var devices by remember {mutableStateOf(true)}
    var imported by remember {mutableStateOf(false)}
    var importedPosition by remember {mutableStateOf(false)}
    var importedAltitude by remember {mutableStateOf<Double?>(null)}
    var importMessage by remember {mutableStateOf("")}
    var ssidMenu by remember {mutableStateOf(false)}

    var receiveOnly by remember {mutableStateOf(pass=="-1")}
    var showPasscodeHelp by remember {mutableStateOf(false)}
    var validation by remember {mutableStateOf("")}
    val setupIssue by model.connectionSetupIssue.collectAsState()
    var host by remember {mutableStateOf(model.settings.getProperty("endpoint"))}
    val presets=model.servers
    var preset by remember {mutableStateOf(presets.indexOfFirst {it.endpoint==host})}
    var menu by remember {mutableStateOf(false)}
    val connectionScope=rememberCoroutineScope()
    val clipboard=remember {java.awt.Toolkit.getDefaultToolkit().systemClipboard}
    var copyNotice by remember {mutableStateOf("")}
    var copySequence by remember {mutableStateOf(0)}
    LaunchedEffect(copySequence) {if(copySequence>0) {delay(2000);copyNotice=""}}
    fun copyEmailText(text:String) {
        runCatching {clipboard.setContents(java.awt.datatransfer.StringSelection(text),null)}
            .onSuccess {copyNotice="Copied";copySequence++}
            .onFailure {copyNotice="";validation="Unable to copy right now. Select the address and press Ctrl+C, or try again."}
    }
    var testing by remember {mutableStateOf(false)}
    var testResult by remember {mutableStateOf("")}
    var testJob by remember {mutableStateOf<kotlinx.coroutines.Job?>(null)}
    LaunchedEffect(call,pass,receiveOnly,host) {testJob?.cancel();testing=false;testResult=""}
    var lat by remember {mutableStateOf(model.settings.getProperty("latitude","28.536725"))}
    var lon by remember {mutableStateOf(model.settings.getProperty("longitude","-81.242932"))}
    val bounds=remember {windowBounds(680,780)}
    DialogWindow(icon=AppIcon.window,onCloseRequest=dismiss,title="Station setup",state=rememberDialogState(position=bounds.composePosition,width=bounds.width.dp,height=bounds.height.dp)) {
        Surface {Column(Modifier.fillMaxSize().padding(22.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            HelpText("Station setup",fontSize=22.sp)
            ScrollableForm(Modifier.weight(1f).fillMaxWidth()) {
            HelpButton("Choose the XML saved by APRSIS32",onClick={
                val picker=javax.swing.JFileChooser(model.directory.toFile()).apply {fileSelectionMode=javax.swing.JFileChooser.FILES_AND_DIRECTORIES;dialogTitle="Choose APRSIS32.xml, APRSISCE.xml or its folder";fileFilter=javax.swing.filechooser.FileNameExtensionFilter("APRSIS32 settings (*.xml, *.bak)","xml","bak")}
                if(picker.showOpenDialog(window)==javax.swing.JFileChooser.APPROVE_OPTION) {
                    try {
                        val plan=previewLegacy(picker.selectedFile.toPath(),model.ports,model.entities)
                        legacy=plan
                        val profile=plan.login
                        host=model.settings.getProperty("endpoint")
                        lat=model.settings.getProperty("latitude");lon=model.settings.getProperty("longitude")
                        call=profile.call;pass=profile.pass;receiveOnly=profile.receiveOnly
                        importedAltitude=profile.altitudeMeters
                        profile.endpoint?.let {host=it;preset=presets.indexOfFirst {server->server.endpoint==it}}
                        importedPosition=profile.latitude!=null && profile.longitude!=null
                        if(profile.latitude!=null && profile.longitude!=null){lat=profile.latitude.toString();lon=profile.longitude.toString()}
                        imported=true;manual=false;validation="";importMessage=""
                    } catch(e:Exception) {legacy=null;imported=false;manual=false;importMessage=if(e is IllegalArgumentException && e.message in listOf("Choose an APRSIS32 XML file under 32 MB.","Choose an APRSIS32 configuration XML file.","This XML has no usable station callsign.","The saved APRS-IS passcode is invalid. Use manual setup.")) e.message.orEmpty() else "Choose a single valid APRSIS32.xml or APRSISCE.xml from the original folder. If both exist, select the file directly."}
                }
            }){HelpText("Import APRSIS32 settings…")}
            HelpText("Choose the original APRSIS32 folder or XML. Nothing changes until Save & connect. The XML stays untouched and your current settings.toml is backed up.",fontSize=12.sp)
            legacy?.let {plan->
                HelpText(plan.file.fileName.toString()+" · Station login and receive center",fontWeight=FontWeight.Bold)
                Row {HelpCheckbox("Include compatible preferences",extra,{extra=it});HelpText("Import compatible preferences ("+plan.changes.size+")")}
                if(extra) HelpText(plan.changes.keys.joinToString()+". Verify position, filter, beacon and status before connecting.",fontSize=12.sp)
                Row {HelpCheckbox("Add new disabled devices and objects",devices,{devices=it});HelpText("Add "+plan.ports.size+" ports and "+plan.objects.size+" objects, disabled for review")}
                if(devices)HelpText((plan.ports+plan.objects).joinToString {it.getProperty("name")},fontSize=12.sp)
                HelpText("Existing ports and objects stay unchanged. Review GPS, paths, timing, maps and unsupported options manually.",fontSize=12.sp)
                if(plan.notes.isNotEmpty()) HelpText(plan.notes.take(12).joinToString("\n")+if(plan.notes.size>12)"\nMore skipped entries: "+(plan.notes.size-12) else "",fontSize=12.sp)
            }
            if(importMessage.isNotBlank()) HelpText(importMessage,color=MaterialTheme.colors.error)
            if(imported && !manual) HelpText("$call · "+(if(receiveOnly) "Receive only" else "Saved passcode loaded")+" · $host")
            if(!manual) HelpTextButton("Enter or edit station settings",onClick={manual=true}){HelpText(if(imported) "Edit imported settings" else "Enter settings manually")}
            if(manual && setupIssue!=null) HelpText(setupIssue!!,color=MaterialTheme.colors.error)
            if(validation.isNotBlank()) HelpText(validation,color=MaterialTheme.colors.error)
            if(manual) {
            Row {
                HelpField(UiHelp.field("Callsign-SSID"),call,{call=it.uppercase()},label={HelpText("Callsign-SSID")},singleLine=true,modifier=Modifier.weight(1f),fill=true)
                Box {
                    HelpTextButton(UiHelp.action("SSID"),onClick={ssidMenu=true}) {HelpText("SSID")}
                    DropdownMenu(expanded=ssidMenu,onDismissRequest={ssidMenu=false}) {(0..15).forEach {ssid->
                        HelpMenuItem(UiHelp.action(if(ssid==0) "0 (no suffix)" else "-$ssid"),onClick={runCatching {call=AprsIdentity.callsign(call.substringBefore('-'),ssid)};ssidMenu=false}) {HelpText(if(ssid==0) "0 (no suffix)" else "-$ssid")}
                    }}
                }
            }
            HelpField(UiHelp.field("APRS-IS passcode"),pass.takeUnless {it=="-1"}.orEmpty(),{pass=it},label={HelpText("APRS-IS passcode")},visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation(),enabled=!receiveOnly,singleLine=true,modifier=Modifier.fillMaxWidth(),fill=true)
            Row(verticalAlignment=Alignment.CenterVertically) {
                HelpCheckbox("Receive stations without sending Internet messages or beacons. A passcode is not needed in this mode.",receiveOnly,{receiveOnly=it;if(!it && pass=="-1")pass=""});HelpText("Receive only (no APRS-IS transmissions)")
            }
            Row {
                HelpTextButton("Read APRSISCE/32 wiki guidance for existing and new passcodes.",onClick={showPasscodeHelp=!showPasscodeHelp}){HelpText(if(showPasscodeHelp) "Hide passcode help" else "How do I get a passcode?")}
            }
            if(showPasscodeHelp) {
                HelpText("Already used APRS-IS? Use the same passcode for your callsign; it works across clients and SSIDs. This is not your website password.")
                HelpText("The APRSISCE/32 wiki asks licensed APRSISCE/32 users to email their licensed name and callsign. That service is specifically for APRSISCE/32 users; the draft accurately identifies APRSERJ64. You can choose Receive only while arranging a passcode.")
                val email=model.settings.getProperty("services.passcode_request_email")
                Box {
                    Column {
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(email,modifier=Modifier.clickable {copyEmailText(email)},color=MaterialTheme.colors.primary,textDecoration=androidx.compose.ui.text.style.TextDecoration.Underline)
                        }
                        HelpText("Click the address to copy it, then paste it into the To field in your email app or website.",fontSize=12.sp)
                        Row {
                            HelpTextButton("Copy the passcode-request email address.",onClick={copyEmailText(email)}) {HelpText("Copy address")}
                            HelpTextButton("Copy recipient, subject and suggested message; paste them into your own email app or website.",onClick={copyEmailText(PasscodeRequest.copyRequest(email,call))}) {HelpText("Copy request")}
                        }
                        HelpText("Copy request includes your callsign. Replace the name placeholder before sending:")
                        Text("ENTER YOUR FULL LICENSED NAME HERE",fontWeight=FontWeight.Bold)
                    }
                    if(copyNotice.isNotEmpty()) Popup(alignment=Alignment.TopEnd,properties=PopupProperties(focusable=false)) {
                        Surface(color=MaterialTheme.colors.primary,contentColor=MaterialTheme.colors.onPrimary,elevation=8.dp,shape=MaterialTheme.shapes.small) {
                            Text(copyNotice,Modifier.padding(horizontal=16.dp,vertical=10.dp))
                        }
                    }
                }
                HelpTextButton("Open the preserved APRSISCE/32 wiki passcode instructions.",onClick={runCatching {Desktop.getDesktop().browse(URI(model.settings.getProperty("services.passcode_help_url")))}}){HelpText("Read APRSISCE/32 passcode instructions")}
                HelpTextButton("Open the APRSERJ64 project for maintainer support.",onClick={runCatching {Desktop.getDesktop().browse(URI(model.settings.getProperty("services.source_url")))}}){HelpText("APRSERJ64 project & support")}
            }
            Box {
                HelpOutlinedButton(UiHelp.action(if(preset>=0) presets[preset].name else "Custom server"),onClick={menu=true},modifier=Modifier.fillMaxWidth(),fill=true) {HelpText(if(preset>=0) presets[preset].name else "Custom server",Modifier.weight(1f));Icon(AppIcons.ArrowDropDown,null)}
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                    presets.forEachIndexed { index, server -> HelpMenuItem(UiHelp.action(server.name),onClick={preset=index; host=server.endpoint; menu=false}) {HelpText(server.name)} }
                    HelpMenuItem(UiHelp.action("Custom server"),onClick={preset=-1; menu=false}) {HelpText("Custom server")}
                }
            }
            HelpField(UiHelp.field("Server URL or host:port"),host,{host=it},label={HelpText("Server URL or host:port")},enabled=preset<0,singleLine=true,modifier=Modifier.fillMaxWidth(),fill=true)
            LocationField("Receive-area center",lat,lon) {a,b->lat=a;lon=b}
            HelpText("Save & connect starts your connection and enables reconnect after outages and on restart. Choosing Disconnect keeps it off until you connect again.",fontSize=12.sp)
            HelpOutlinedButton("Check these credentials with APRS-IS without saving them or sending messages or beacons.",enabled=!testing,onClick={
                validation=ConnectionSetup.problem(call,if(receiveOnly) "-1" else pass).orEmpty()
                if(validation.isBlank()) {
                    testing=true;testResult="Testing APRS-IS login…"
                    val testCall=call;val testPass=if(receiveOnly) "-1" else pass;val testHost=host
                    testJob=connectionScope.launch {
                        try {testResult=ConnectionProbe.test(testCall,testPass,testHost,network=model.network)}
                        catch(cancelled:kotlinx.coroutines.CancellationException) {throw cancelled}
                        catch(_:Exception) {testResult="Connection test failed. Check the server address and Internet connection."}
                        finally {testing=false}
                    }
                }
            }) {HelpText(if(testing) "Testing…" else "Test connection")}
            if(testResult.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer {Text(testResult)}
            HelpText("Your beacon position is separate: check Settings → My position before transmitting.",fontSize=12.sp)
            }
            }
            Row {HelpTextButton(UiHelp.action("Cancel"),onClick=dismiss){HelpText("Cancel")}; Spacer(Modifier.weight(1f)); HelpButton("Save your login and connect now. Reconnect automatically until you explicitly disconnect.",enabled=!testing && (manual || imported),onClick={
                val credential=if(receiveOnly) "-1" else pass.trim()
                validation=ConnectionSetup.problem(call,credential).orEmpty()
                if(validation.isBlank() && runCatching {AprsEndpoint.parse(host)}.isFailure) validation="Enter a valid APRS-IS server hostname and port, or choose a server from the list."
                if(validation.isBlank() && runCatching {MapLocation(lat.toDouble(),lon.toDouble())}.isFailure) validation="Enter a valid receive-area center and check its decoded coordinates."
                if(validation.isBlank()) {
                    if(model.connect(call,credential,host,lat.toDoubleOrNull()?:Double.NaN,lon.toDoubleOrNull()?:Double.NaN,true,importFixedPosition=importedPosition,importAltitudeMeters=importedAltitude,
                        migration=legacy?.let {LegacySelection(if(extra)it.changes else emptyMap(),if(devices)it.ports else emptyList(),if(devices)it.objects else emptyList())})) dismiss()
                    else validation=model.error.value
                }
            }){HelpText("Save & connect")}}
        } }
    }
}

private val stationKinds=listOf("all" to "All stations","weather" to "Weather","moving" to "Moving stations","objects" to "Objects & items","rf" to "Heard on radio","message-capable" to "Messaging stations","frequency" to "Repeaters / frequency","frequency-issues" to "Frequency issues","telemetry" to "Telemetry","status" to "Status reports","altitude" to "Altitude reports","direct-rf" to "Direct radio","igates" to "IGates","ambiguous" to "Approximate positions","mic-e" to "Mic-E")

private val stationSort=listOf("callsign" to "Callsign","recent" to "Most recent","distance" to "Nearest first")
