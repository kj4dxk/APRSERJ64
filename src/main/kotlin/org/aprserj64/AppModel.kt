// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.nio.file.Path
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.aprsfoundation.core.*

class AppModel(val directory: Path, demoMode: Boolean = false) : AutoCloseable {
    private val store = SettingsStore(directory)
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Default)
    internal val chatDiscovery = ChatDiscovery()
    @Volatile internal var lastOperatorInput = 0L
    internal fun stationBeaconComment(comment:String,now:Long):String =
        operatorBeaconComment(comment,settings.getProperty("beacon.operator_present").toBoolean(),lastOperatorInput,now)
    val database = ChatDatabase(directory.resolve("data/chats.sqlite"))
    val account = MutableStateFlow("")
    val state = MutableStateFlow(AprsConnectionState.STOPPED)
    val stations = MutableStateFlow<List<AprsStation>>(emptyList())
    val error = MutableStateFlow("")
    val settingsNotice=MutableStateFlow(if(store.convertedLegacySettings)"Older settings were converted to the portable format. The original file is preserved as settings-before-conversion-*.toml in your settings folder." else "")
    val serverMessages=MutableStateFlow<List<String>>(emptyList())
    val connectionSetupIssue=MutableStateFlow<String?>(null)
    val demo = MutableStateFlow(demoMode)
    private var client: AprsIsClient? = null
    private var baseFilter=""
    private var trackedCalls=emptySet<String>()
    private val lookupCalls=linkedSetOf<String>()
    @Synchronized fun requestStation(call:String):Boolean {
        if(!AprsProtocol.validCallsign(call))return false
        lookupCalls.remove(call);lookupCalls.add(call);while(lookupCalls.size>8)lookupCalls.remove(lookupCalls.first())
        refreshReceiveFilter();return state.value!=AprsConnectionState.STOPPED
    }
    private var followedCall:String?=null
    private val recentAreas=ViewportSubscriptions()
    @Synchronized internal fun viewAreas(window:Any,areas:List<ReceiveArea>) {
        recentAreas.update(window,areas)
        refreshReceiveFilter()
    }
    @Synchronized fun followCall(call:String?) {
        followedCall=call
        refreshReceiveFilter()
    }
    @Synchronized fun trackCalls(calls:Set<String>) {
        trackedCalls=calls
        refreshReceiveFilter()
    }
    @Synchronized private fun refreshReceiveFilter() {
        val connection=client ?: return
        val contacts=names(settings.getProperty("display.messaged_calls")).filter(AprsProtocol::validCallsign).map {it.substringBefore('-')}.distinct()
        val calls=contacts.flatMap {listOf(it,it+"-*")}+(trackedCalls+lookupCalls+listOfNotNull(followedCall)).filter(AprsProtocol::validCallsign)
        val desired=if(calls.isEmpty()) baseFilter else baseFilter+" b/"+calls.distinct().joinToString("/")
        if(desired.length<=AprsFilters.MAX_FILTER_LENGTH) {
            connection.receiveFilter.value=if(settings.getProperty("operating.filter_mode")=="custom") desired else recentAreas.compose(desired,AprsFilters.MAX_FILTER_LENGTH)
        }
        else error.value="Receive filter is full. Remove saved calls or shorten the custom filter."
    }
    private var chat: ChatSession? = null
    private var observing: Job? = null
    private var server: DemoServer? = null
    private var broadcaster: BeaconController? = null
    private var beaconObserver: Job? = null
    private var radio: RadioPorts?=null
    private var radioObserver: Job?=null
    val digitalStations=MutableStateFlow<List<AprsStation>>(emptyList())
    private val internetStations=MutableStateFlow<List<AprsStation>>(emptyList())
    val portStatuses=MutableStateFlow<List<PortStatus>>(emptyList())
    @Volatile private var stress = false
    val settings = store.values
    @Volatile private var lastMapView: LastMapView? = null
    private var windowLayoutDirty=false
    @Synchronized internal fun recordWindowLayout(width:Int,height:Int,maximized:Boolean,x:Int?=null,y:Int?=null) {
        val updates=linkedMapOf("display.window_maximized" to maximized.toString())
        if(!maximized && width in 200..32768 && height in 200..32768) {
            updates["display.window_width"]=width.toString();updates["display.window_height"]=height.toString()
            if(x!=null && y!=null) {updates["display.window_x"]=x.toString();updates["display.window_y"]=y.toString();updates["display.window_position_saved"]="true"}
        }
        updates.forEach {(key,value)->if(settings.getProperty(key)!=value){settings.setProperty(key,value);windowLayoutDirty=true}}
    }
    private var mapViewShutdownHook: Thread? = null
    internal fun currentMapView()=lastMapView ?: LastMapView.initial(settings)
    @Synchronized internal fun recordMapView(latitude: Double, longitude: Double, zoom: Double) {
        if(!latitude.isFinite() || latitude !in -90.0..90.0 || !longitude.isFinite() || !zoom.isFinite()) return
        val wrapped=if(longitude in -180.0..180.0) longitude else ((longitude+180)%360+360)%360-180
        lastMapView=LastMapView(latitude,wrapped,zoom.coerceIn(0.0,24.0))
        if(!demo.value && mapViewShutdownHook==null) {
            val hook=Thread({saveLastMapView();runBlocking {withTimeoutOrNull(3000){radio?.shutdown()}}},"aprserj64-save-map-view")
            Runtime.getRuntime().addShutdownHook(hook)
            mapViewShutdownHook=hook
        }
    }
    @Synchronized internal fun saveLastMapView(): Boolean {
        val view=lastMapView
        if(!windowLayoutDirty && (view==null || view==LastMapView.saved(settings))) return true
        val keys=listOf("map.last_latitude","map.last_longitude","map.last_zoom")
        val previous=keys.associateWith {settings.getProperty(it)}
        return try {
            view?.write(settings)
            store.save()
            windowLayoutDirty=false
            true
        } catch(_:Exception) {
            previous.forEach {(key,value)->if(value==null) settings.remove(key) else settings.setProperty(key,value)}
            error.value="Unable to save the last map view. Check that the settings folder is writable."
            false
        }
    }
    internal val network=NetworkRoutes(settings::getProperty)
    val servers get() = store.servers
    val entities get() = store.entities
    val ports get() = store.ports
    val portPresets get() = store.portPresets.let { saved ->
        saved + PortPresets.defaults().filter { preset ->
            when (val name = preset.getProperty("name")) {
                "HF KISS", "VHF KISS" -> saved.none { it.getProperty("name").equals(name,true) }
                else -> preset.getProperty("protocol")==PortPreferences.PK88 && saved.none { it.getProperty("protocol")==PortPreferences.PK88 }
            }
        }
    }
    val settingsRevision=MutableStateFlow(0L)
    val beaconState=MutableStateFlow(BeaconState(settings.getProperty("beacon.enabled").toBoolean()))
    val offline=OfflineMaps(directory,scope,network) {settings.getProperty(it)}
    val weatherAlerts=WeatherAlerts({settings.getProperty(it)},scope,network)
    val activity=ActivityAlerts(directory) {settings.getProperty(it)}
    val groups=GroupMembership(directory) {settings.getProperty(it)}
    private val hotgJoinLock=kotlinx.coroutines.sync.Mutex()
    suspend fun joinHotg(account:String):String {
        hotgJoinLock.lock()
        try {
            val last=database.rows(account,"ANSRVR").lastOrNull {it.outgoing && it.body in listOf("J HOTG","U HOTG")}
            if(last?.body=="J HOTG" && last.status in setOf("QUEUED","SENDING","WAITING")) return "Join request pending"
            val membership=groups.entries.value.firstOrNull {it.group=="HOTG"}
            if(last?.body!="U HOTG" && settings.getProperty("groups.server")=="ANSRVR" &&
                membership?.state=="Confirmed member" && System.currentTimeMillis()-membership.time in 0 until 12*60*60_000L)
                return "Membership confirmed"
            queueGroupCommand(account,"ANSRVR","HOTG",AprsServices.group("J","HOTG"))
            return "Quiet join queued for ANSRVR"
        } finally {hotgJoinLock.unlock()}
    }
    private val kioskReplies=java.util.concurrent.ConcurrentHashMap<String,Long>()
    val archive=StationArchive(directory,scope) {settings.getProperty(it)}
    private val positionCandidates=MutableStateFlow<List<AprsStation>>(emptyList())
    private val stationClock=flow {
        while(currentCoroutineContext().isActive){emit(System.currentTimeMillis());delay(1000)}
    }.stateIn(scope,SharingStarted.Eagerly,archive.startedAt)
    internal fun stationsForAge(minutes:Long):Flow<List<AprsStation>> =
        combine(positionCandidates,stationClock,settingsRevision){positions,now,_->
            val cleared=settings.getProperty("display.cleared_before_millis","0").toLong()
            positions.filter {it.heardAtMillis>cleared && stationVisibleAt(it.heardAtMillis,archive.startedAt,now,minutes)}
        }.distinctUntilChanged()
    val tactical=TacticalHistory(directory,scope) {settings.getProperty(it)}
    private val queries=QueryResponder(this,scope) {radio}
    val monitor=PacketMonitor(directory,scope)
    val beaconCenter=MutableStateFlow<AprsFix?>(null)
    val views=StationViews(directory) {settings.getProperty(it)}
    val imports=MapImports(this,scope)
    val satellites=SatelliteTracking(this,scope)
    val legacyWeather=LegacyWeather(directory,scope) {settings.getProperty(it)}
    private val automation=OperatingAutomation(this,scope) {radio}
    internal val peerGroup=MutableStateFlow<PeerGroup?>(null)
    private fun openPeerGroup() {
        peerGroup.value?.close()
        peerGroup.value=null
        if(demo.value || !settings.getProperty("groups.peer_enabled").toBoolean()) return
        try {
            val config=PeerGroupConfig.parse(settings,account.value)
            peerGroup.value=PeerGroup(config,directory.resolve("data/peer-"+config.name+"-"+config.call+".sqlite"))
        } catch(e:Exception){error.value="Unable to open independent group: "+e.javaClass.simpleName}
    }
    internal val archiveMap = ArchiveStationMap(directory,scope)
    internal val fullFeed = FullFeedRecorder(directory)
    init {
        if (!demoMode) DeviceRegistryFiles.start(scope,directory) {
            val url=java.net.URI.create(settings.getProperty("platforms.registry_url",DeviceRegistry.sourceUrl))
            require(url.scheme=="https")
            val request=java.net.http.HttpRequest.newBuilder(url).timeout(java.time.Duration.ofSeconds(30)).GET().build()
            network.getWeb(request,2_000_000).toString(Charsets.UTF_8)
        }
        fullFeed.configure(settings,demoMode); account.value = settings.getProperty("callsign","");groups.activate(account.value);startPorts();imports.reload();satellites.reload();openPeerGroup() }
    private fun startPorts() {
        chat?.close();chat=null
        beaconObserver?.cancel();broadcaster?.close();broadcaster=null
        radioObserver?.cancel()
        radio?.let {old->runBlocking {try {withTimeoutOrNull(3000){old.shutdown()}}finally{old.close()}}}
        monitor.configure(settings,demo.value)
        weatherAlerts.configure(demo.value)
        activity.configure()
        val current=RadioPorts(account.value,Properties().apply {putAll(settings)},if(demo.value) emptyList() else store.ports,scope,::recordTraffic,network)
        radio=current;current.attach(client)
        if(AprsProtocol.validCallsign(account.value)) chat=ChatSession(account.value,current,database,scope) {error.value=it}
        radioObserver=scope.launch {
            launch {
                val live=combine(current.stations,internetStations,digitalStations){rf,inet,digital->rf+inet+digital}
                val remembered=stationClock.map {
                    if(demo.value) emptyList() else {
                        val positions=archive.lastPositions()
                        if(settings.getProperty("display.restore_stations").toBoolean()) positions
                        else positions.filter {it.heardAtMillis>=archive.startedAt}
                    }
                }.distinctUntilChanged()
                combine(live,remembered){reports,saved->
                    val latest=LinkedHashMap<String,AprsStation>()
                    fun include(s:AprsStation) {
                        if((latest[s.callsign]?.heardAtMillis ?: Long.MIN_VALUE)<s.heardAtMillis) latest[s.callsign]=s
                    }
                    reports.forEach(::include)
                    saved.forEach(::include)
                    latest.values.toList()
                }.collect {if(!stress) positionCandidates.value=it}
            }
            launch {
                settingsRevision.map {settings.getProperty("display.maximum_age_minutes").toLong()}.distinctUntilChanged()
                    .collectLatest {minutes->stationsForAge(minutes).collect {if(!stress) stations.value=it}}
            }
            launch {current.statuses.collect {portStatuses.value=it}}
        }
        startBeacons(current,account.value)
    }
    fun connect(call: String, password: String, endpoint: String, latitude: Double, longitude: Double, autoConnect: Boolean = true, importFixedPosition: Boolean = false, importAltitudeMeters:Double? = null, migration:LegacySelection?=null): Boolean {
        val before=Properties().apply {putAll(settings)}
        val oldPorts=store.ports
        val oldObjects=store.entities
        var committed=false
        try {
            if(migration!=null) {
                val file=directory.resolve("settings.toml")
                if(Files.exists(file)) Files.copy(file,directory.resolve("settings-before-aprsis32-"+System.currentTimeMillis()+".toml"))
                settings.putAll(migration.values)
                store.ports=oldPorts+migration.ports
                store.entities=oldObjects+migration.objects
            }
            val address = AprsEndpoint.parse(endpoint)
            val config = AprsIsConfig(ConnectionSetup.normalizedCall(call),password.trim().ifBlank { "-1" },address.host,address.port,
                latitude,longitude,radiusKm=settings.getProperty("radiusKm").toInt(),application="APRSERJ64",applicationVersion=AppVersion.value,
                filterMode=settings.getProperty("operating.filter_mode"),customFilter=OperatingPreferences.filterTerms(settings),
                fallbackServers=if(settings.getProperty("connectivity.failover").toBoolean()) servers.take(16).map {AprsEndpoint(it.host,it.port)} else emptyList())
            val oldWeather=weatherIdentity(settings)
            settings.setProperty("callsign", config.callsign); settings.setProperty("endpoint",endpoint)
            settings.setProperty("passcode", config.passcode)
            settings.setProperty("autoConnect", autoConnect.toString())
            if(importFixedPosition && settings.getProperty("position.source")=="fixed") {
                settings.setProperty("position.latitude",latitude.toString())
                settings.setProperty("position.longitude",longitude.toString())
                importAltitudeMeters?.takeIf {it.isFinite()}?.let {settings.setProperty("position.altitude_meters",it.toString())}
            }
            settings.setProperty("latitude",latitude.toString()); settings.setProperty("longitude",longitude.toString())
            store.save()
            committed=true
            if(migration!=null) {settingsRevision.value++;refreshReceiveFilter()}
            if(oldWeather!=weatherIdentity(settings)) archive.retireWeather(oldWeather)
            disconnect()
            fullFeed.configure(settings)
            start(config)
            return true
        } catch (_: Exception) {
            if(!committed){settings.clear();settings.putAll(before);store.ports=oldPorts;store.entities=oldObjects}
            error.value=if(committed)"Settings saved. Check the connection." else if(migration!=null)"Import not saved. Check login and folder access or deselect optional settings and retry." else "Check connection settings and that this folder is writable."
            return false
        }
    }
    fun connectSaved() {
        if(!settings.getProperty("autoConnect", "true").toBoolean()) return
        connectionSetupIssue.value=ConnectionSetup.problem(settings.getProperty("callsign",""),settings.getProperty("passcode",""))
        if(connectionSetupIssue.value!=null) return
        if(settings.getProperty("autoConnect", "true").toBoolean())
            connect(settings.getProperty("callsign"), settings.getProperty("passcode", "-1"),
                settings.getProperty("endpoint"),
                settings.getProperty("latitude", "28.536725").toDoubleOrNull() ?: Double.NaN,
                settings.getProperty("longitude", "-81.242932").toDoubleOrNull() ?: Double.NaN)
    }
    fun localDemo() {
        disconnect()
        fullFeed.configure(settings,true)
        server = DemoServer()
        demo.value = true
        start(AprsIsConfig("N0CALL-12","12345","127.0.0.1",server!!.port,28.536725,-81.242932,application="APRSERJ64",applicationVersion=AppVersion.value))
    }
    private fun start(config: AprsIsConfig) {
        connectionSetupIssue.value=null
        val groupIdentityChanged=account.value!=config.callsign || demo.value
        account.value = config.callsign;groups.activate(account.value); error.value = ""
        if(groupIdentityChanged)openPeerGroup()
        val connection = network.aprsClient(); client = connection
        baseFilter=AprsFilters.compose(config.callsign,config.latitude,config.longitude,config.radiusKm,config.filterMode,config.customFilter)
        refreshReceiveFilter()
        if(radio?.call==config.callsign && !demo.value) radio?.attach(connection) else startPorts()
        observing = scope.launch {
            launch {connection.serverMessages.collect {messages->
                serverMessages.value=messages
                val login=messages.lastOrNull {it.startsWith("# logresp",ignoreCase=true)}
                if(!demo.value && config.passcode!="-1" && login!=null && ConnectionSetup.rejected(login,config.callsign))
                    connectionSetupIssue.value="The APRS-IS server did not verify your login. Check your callsign and passcode. You can receive, but messages and beacons cannot be sent through APRS-IS."
                else if(login!=null && AprsProtocol.verifiedLogin(login,config.callsign)) connectionSetupIssue.value=null
            }}
            launch { connection.state.collect { if(state.value!=it)activity.event("connection",it.name,"Connection: $it");state.value=it; println("APRS_CONNECTION ${config.callsign} $it ${connection.activeEndpoint.value?.host}:${connection.activeEndpoint.value?.port}") } }
            launch { connection.stations.collect { internetStations.value=it; if(it.size == 1 || it.size % 50 == 0) println("APRS_STATIONS ${it.size}") } }
        }
        connection.start(config)
    }
    fun disconnect(remember: Boolean = false) {
        if(remember) {
            settings.setProperty("autoConnect", "false")
            try { store.save() } catch (_: Exception) { error.value="Unable to save settings." }
        }
        observing?.cancel(); observing=null
        radio?.attach(null)
        client?.stop(); client=null; server?.close(); server=null
        state.value=AprsConnectionState.STOPPED; demo.value=false; stress=false; internetStations.value=emptyList()
    }
    private fun startBeacons(connection: RadioPorts, call: String) {
        beaconObserver?.cancel(); broadcaster?.close()
        val snapshot=Properties().apply {putAll(settings)}
        if(demo.value) {
            snapshot.setProperty("position.source","fixed")
            snapshot.setProperty("position.fixed_confirmed","true")
        }
        val entities=store.entities.map {Properties().apply {putAll(it)}}
        val odometer=directory.resolve("data/odometer-$call.txt")
        val distance=runCatching {Files.readString(odometer).trim().toDouble().takeIf {it.isFinite() && it>=0}}.getOrNull() ?: 0.0
        val controller=BeaconController(call,connection,BeaconConfiguration(snapshot,entities),scope,distance,{meters ->
            val temp=Files.createTempFile(directory.resolve("data"),"odometer-",".tmp")
            try {Files.writeString(temp,meters.toString());Files.move(temp,odometer,StandardCopyOption.REPLACE_EXISTING)}
            finally {Files.deleteIfExists(temp)}
        },BeaconJournal(directory.resolve("data/kills-$call")),network,::stationBeaconComment) {beaconCenter.value=it.fix}
        broadcaster=controller
        controller.extraStatus={if(settings.getProperty("tactical.dx_status").toBoolean()) tactical.summary() else null}
        beaconObserver=scope.launch {
            var recordedTime:Long?=null
            controller.state.collect {value->
                beaconState.value=value
                val position=value.position
                if(snapshot.getProperty("position.source")!="fixed" && position?.current==true && position.fix.timeMillis!=recordedTime) {
                    recordedTime=position.fix.timeMillis
                    if(AprsProtocol.validCallsign(call)) archive.offer(BeaconPackets.position(call,position,BeaconFormat()).trimEnd('\r','\n'),position.fix.timeMillis,received=false)
                }
            }
        }
    }
    fun savePreferences(values: Properties, entities: List<Properties>, ports: List<Properties> = store.ports): Boolean {
        val previous=Properties().apply {putAll(settings)}
        val previousEntities=store.entities
        val previousPorts=store.ports
        try {
            BeaconConfiguration(values,entities); ServicePreferences.validate(values); OperatingPreferences.validate(values); FeaturePreferences.validate(values)
            PortPreferences.validateAll(values,ports,entities)
            settings.clear(); settings.putAll(values); store.entities=entities;store.ports=ports
            store.save(); settingsRevision.value++;refreshReceiveFilter();imports.reload();satellites.reload()
            val oldWeather=weatherIdentity(previous)
            if(oldWeather!=weatherIdentity(settings)) archive.retireWeather(oldWeather)
            val changed=(previous.stringPropertyNames()+values.stringPropertyNames()).filter {previous.getProperty(it)!=values.getProperty(it)}
            val radioChanged=changed.any {it.startsWith("radio.") || it==NetworkResource.TCP_DEVICES.key}
            val beaconChanged=previousEntities!=entities || changed.any {key->
                listOf("position.","beacon.","status.","odometer.").any(key::startsWith)
            }
            val internetChanged=OperatingPreferences.filterTerms(previous)!=OperatingPreferences.filterTerms(settings) || changed.any {it in setOf("endpoint","passcode","latitude","longitude","radiusKm","connectivity.failover",NetworkResource.APRS_IS.key) || it.startsWith("operating.filter")}
            if(radioChanged) startPorts()
            else radio?.let {current->
                if(previousPorts!=ports && !demo.value) current.updatePorts(ports)
                if(beaconChanged) startBeacons(current,account.value)
            }
            fullFeed.configure(settings,demo.value)
            monitor.configure(settings,demo.value)
            weatherAlerts.configure(demo.value)
            activity.configure()
            if(client!=null && !demo.value && internetChanged) {
                val config=AprsIsConfig(account.value,settings.getProperty("passcode").ifBlank {"-1"},
                    AprsEndpoint.parse(settings.getProperty("endpoint")).host,AprsEndpoint.parse(settings.getProperty("endpoint")).port,
                    settings.getProperty("latitude").toDouble(),settings.getProperty("longitude").toDouble(),
                    radiusKm=settings.getProperty("radiusKm").toInt(),application="APRSERJ64",applicationVersion=AppVersion.value,
                    filterMode=settings.getProperty("operating.filter_mode"),customFilter=OperatingPreferences.filterTerms(settings),
                fallbackServers=if(settings.getProperty("connectivity.failover").toBoolean()) servers.take(16).map {AprsEndpoint(it.host,it.port)} else emptyList())
                disconnect();start(config)
            }
            beaconState.value=beaconState.value.copy(enabled=settings.getProperty("beacon.enabled").toBoolean())
            error.value=""
            if(changed.any {it.startsWith("groups.peer_") || it=="groups.relay_eligible"})openPeerGroup()
            return true
        } catch(_: Exception) {settings.clear();settings.putAll(previous);store.entities=previousEntities;store.ports=previousPorts;error.value="Check the settings values and folder write access.";return false}
    }
    private fun recordTraffic(port:String,direction:String,line:String) {
        val packet=line.trimEnd('\r','\n');monitor.record(port,direction,packet)
        if(direction in setOf("LOG","RAW")) return
        if(direction=="RX" || port=="APRS-IS")scope.launch {radio?.publishServices(port,packet)}
        if(!demo.value && (direction=="RX" || direction=="TX")) chatDiscovery.observe(packet,System.currentTimeMillis())
        automation.observe(direction,packet)
        groups.observe(account.value,direction,packet)
        if(direction=="RX" || port=="APRS-IS") archive.offer(packet,received=direction=="RX" && !demo.value)
        if(direction=="RX") {
            val rf=ports.any {it.getProperty("name")==port && it.getProperty("protocol") !in PortPreferences.services && it.getProperty("protocol") !in PortPreferences.gpsProtocols && it.getProperty("protocol")!="Weather"}
            views.receive(port,packet,rf=rf);legacyWeather.offer(packet)
            if(rf || port=="APRS-IS")tactical.offer(port,packet,beaconState.value.position?.takeIf {it.current}?.fix)
            queries.receive(port,packet)
            activity.incoming(packet,account.value,beaconState.value.position?.takeIf {it.current}?.fix)
            val message=AprsMessages.parse(packet)
            if(message!=null && message.recipient==account.value && message.acknowledgement==null && settings.getProperty("kiosk.enabled").toBoolean() && !demo.value &&
                !(settings.getProperty("tactical.qru_enabled").toBoolean() && (message.text.trim().uppercase().substringBefore(' ')=="INFO" || entities.any {it.getProperty("qru_group","")==message.text.trim().uppercase().substringBefore(' ')} ))) {
                val entries=names(settings.getProperty("kiosk.entries")).associate {it.substringBefore('=') to it.substringAfter('=')}
                val query=message.text.trim().uppercase()
                val reply=if(query=="INFO") entries.keys.joinToString(" ").take(67) else entries[query]
                if(!reply.isNullOrBlank()) {
                    val now=System.currentTimeMillis();val last=kioskReplies[message.sender] ?: 0
                    if(now-last>=settings.getProperty("kiosk.minimum_seconds").toLong()*1000) {
                        if(kioskReplies.size>1000)kioskReplies.clear()
                        kioskReplies[message.sender]=now
                        scope.launch {runCatching {send(message.sender,reply)}}
                    }
                }
            }
        }
    }
    private val notificationClock=scope.launch {
        val warned=mutableSetOf<String>()
        while(isActive){delay(10000);activity.tick();refreshReceiveFilter()
            (weatherAlerts.alerts.value+legacyWeather.alerts.value).filter {it.severity in listOf("Severe","Extreme")}.forEach {alert->
                if(warned.add(alert.id))activity.event("weather",alert.id,"${alert.severity}: ${alert.event}")
            }
            if(warned.size>1000)warned.clear()
        }
    }
    private val groupRefresh=scope.launch {
        while(isActive) {
            delay(settings.getProperty("groups.keepalive_minutes").toLong()*60000)
            if(!demo.value && state.value==AprsConnectionState.VERIFIED && settings.getProperty("groups.keepalive").toBoolean())
                names(settings.getProperty("groups.names")).forEach {group->runCatching {database.enqueueParts(account.value,settings.getProperty("groups.server"),listOf(AprsServices.group("K",group)),internetOnly=true)}}
        }
    }
    suspend fun sendBulletin(slot:String,group:String,text:String):Boolean =
        radio?.broadcast(AprsServices.bulletin(account.value,slot,group,text)) ?: false
    fun updateFeature(key:String,value:String):Boolean {
        val values=Properties().apply {putAll(settings);setProperty(key,value)}
        return savePreferences(values,entities)
    }
    fun localWeather(name:String)=radio?.weather(name)
    fun gpsSky()=radio?.sky().orEmpty() + listOfNotNull(broadcaster?.gpsSky()?.let {"Position" to it}).toMap()
    suspend fun queryModem(name: String)=radio?.queryModem(name)==true
    fun transmitBeacon() {broadcaster?.transmit()}
    suspend fun reportDx():Boolean {
        if(!settings.getProperty("beacon.enabled").toBoolean())return false
        val summary=tactical.summary() ?: return false
        return radio?.broadcast(BeaconPackets.status(account.value,summary,System.currentTimeMillis()),
            settings.getProperty("beacon.internet").toBoolean(),settings.getProperty("beacon.radio").toBoolean()) ?: false
    }
    fun transmitStatus() {broadcaster?.transmitStatus()}
    fun reportOdometer(reset: Boolean=false) {broadcaster?.reportOdometer(reset)}
    fun stressStations(count: Int) {
        if(!demo.value) return
        stress=true
        stations.value = (0 until count).map { i ->
            AprsStation("S$i",28.536725 + ((i/100)%100-50)*0.0005,
                -81.242932+(i%100-50)*0.0005,'/','>',"Synthetic render test",System.currentTimeMillis())
        }
        positionCandidates.value=stations.value
    }
    suspend fun send(peer: String, text: String) {
        database.enqueue(account.value,peer,text)
        if(!demo.value && AprsProtocol.validCallsign(peer)) synchronized(this) {
            val contacts=names(settings.getProperty("display.messaged_calls"))
            val base=peer.substringBefore('-')
            if(base !in contacts) {
                settings.setProperty("display.messaged_calls",encodedNames(contacts+base))
                try {store.save()} catch(_:Exception) {
                    settings.setProperty("display.messaged_calls",encodedNames(contacts))
                    error.value="Message queued. Unable to save its receive subscription."
                    return
                }
                settingsRevision.value++
                refreshReceiveFilter()
            }
        }
    }
    override fun close() {
        saveLastMapView()
        mapViewShutdownHook?.let {runCatching {Runtime.getRuntime().removeShutdownHook(it)}}
        mapViewShutdownHook=null
        fullFeed.close()
        peerGroup.value?.close();peerGroup.value=null
        runBlocking {withTimeoutOrNull(3000) {runCatching {broadcaster?.beforeExit()}}}
        disconnect()
        broadcaster?.close();radioObserver?.cancel()
        runBlocking {try {withTimeoutOrNull(3000) {radio?.shutdown()}} finally {radio?.close()}}
        automation.close();legacyWeather.close();monitor.close();offline.close();weatherAlerts.close();network.close();activity.close()
        runBlocking {archive.finish();tactical.finish()}
        runBlocking { scope.coroutineContext[Job]?.cancelAndJoin() }
        database.close()
    }
}
