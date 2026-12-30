// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.util.Properties
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.aprsfoundation.core.*

/** Routing decisions are serialized; socket/serial readers never wait for their own transmit lock. */
class RadioPorts(val call: String, values: Properties, configs: List<Properties>, parent: CoroutineScope,
    private val traffic: (String,String,String)->Unit = {_,_,_->}, private val network: NetworkRoutes = NetworkRoutes()) : AutoCloseable, AprsMessageTransport {
    private val scope=CoroutineScope(parent.coroutineContext+SupervisorJob(parent.coroutineContext[Job]))
    private val savedSettings=values
    private val router=RadioRouter(call,PortPreferences.rules(values))
    private val routing=Mutex()
    private val events=Channel<Pair<String,RadioPacket>>(128)
    private val incoming=Channel<AprsMessage>(128)
    override val messages=incoming.receiveAsFlow()
    private val localForChat=java.util.concurrent.ConcurrentHashMap<String,Pair<String,Long>>()
    private val directHeard=java.util.concurrent.ConcurrentHashMap<String,Long>()
    private val localHeard=java.util.concurrent.ConcurrentHashMap<String,Pair<Int,Long>>()
    private val maximumHops=values.getProperty("radio.maximum_hops").toInt()
    private val heardHours=java.util.concurrent.ConcurrentHashMap<String,LongArray>()
    private val replies=java.util.concurrent.ConcurrentHashMap<String,Pair<String,Long>>()
    private val heardForChat=java.util.concurrent.ConcurrentHashMap<String,Pair<String,Long>>()
    private val heardMillis=values.getProperty("radio.heard_seconds").toLong()*1000
    @Volatile private var devices: Map<String,DevicePort> = emptyMap()
    private val positions=java.util.concurrent.ConcurrentHashMap<String,AprsFix>()
    private val igates=java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val weatherReadings=java.util.concurrent.ConcurrentHashMap<String,AprsWeather>()
    private val fixes=java.util.concurrent.ConcurrentHashMap<String,GpsReading>()
    private val store=AprsStationStore()
    val stations=MutableStateFlow<List<AprsStation>>(emptyList())
    val statuses=MutableStateFlow<List<PortStatus>>(emptyList())
    private val deviceStatuses=MutableStateFlow<List<PortStatus>>(emptyList())
    private val internetStatus=MutableStateFlow<PortStatus?>(null)
    private var statusObserver: Job?=null
    @Volatile private var client: AprsIsClient?=null
    private var internetJob: Job?=null
    init {
        scope.launch {combine(deviceStatuses,internetStatus) {ports,internet->listOfNotNull(internet)+ports}.collect {statuses.value=it}}
        updatePorts(configs)
        scope.launch {for((name,packet) in events) routing.withLock {
            val now=System.currentTimeMillis()
            traffic(name,"RX",packet.line())
            store.receive(packet.line(),now);stations.value=store.snapshot(now)
            AprsProtocol.parse(packet.line(),now)?.let {positions[it.callsign]=AprsSpatial.fix(it)}
            if(positions.size>10000){positions.entries.removeIf {now-it.value.timeMillis>1800000};while(positions.size>10000)positions.keys.firstOrNull()?.let {positions.remove(it)}}
            val device=devices[name] ?: return@withLock
            if(!device.config.isRf) {
                localForChat.entries.removeIf {now-it.value.second>heardMillis}
                if(localForChat.size<4096)localForChat[packet.source]=name to now
            }
            if(!device.config.isRf) {
                if(device.config.flag("rf_to_is") && client?.canSend()==true && !router.duplicate("local",packet,now)) {
                    router.toInternet(packet,false)?.let {line->runCatching {checkNotNull(client).sendGated(call,line);internetTraffic("TX",line);router.transmitted("local",packet,now)}}
                }
                if(device.config.flag("is_to_rf"))for((target,rf) in devices.filter {it.value.config.isRf}) {
                    val action="local:$target"
                    if(rf.config.flag("is_to_rf") && !rf.config.flag("passall") && !router.duplicate(action,packet,now))
                        router.toRadio(target,packet,now,rf.config.path("message_path"),rf.config.list("gate_calls"),rf.config.list("gate_objects"),rf.config.gateFilter.matches(packet,positions[call],positions,igates))?.let {if(rf.transmit(it)){router.transmitted(action,packet,now);router.gatedToRadio(target,packet,now)}}
                }
                AprsMessages.parse(packet.line())?.takeIf {it.recipient==call && it.sender!=call}?.let {incoming.send(it)}
                return@withLock
            }
            router.observeRf(name,packet,now)
            if(AprsSpatial.heardOnRadio(packet)) {
                if(packet.usedHops<=maximumHops)localHeard[packet.source]=packet.usedHops to now
                localHeard.entries.removeIf {now-it.value.second>heardMillis}
                if(AprsSpatial.directlyHeard(packet))directHeard[packet.source]=now
                directHeard.entries.removeIf {now-it.value>heardMillis}
                if(heardHours.size<4096 || heardHours.containsKey(packet.source)) {
                    val h=heardHours.getOrPut(packet.source){LongArray(48)};val hour=now/3600000;val index=(hour%24).toInt()*2
                    synchronized(h){if(h[index]!=hour){h[index]=hour;h[index+1]=0};h[index+1]++}
                }
                heardForChat[packet.source]=name to now
                if(heardForChat.size>values.getProperty("radio.maximum_entries").toInt()) heardForChat.entries.minByOrNull {it.value.second}?.let {heardForChat.remove(it.key,it.value)}
            }
            val messagePacket=if(packet.payload.startsWith('}')) RadioPacket.parse(packet.payload.drop(1)) else packet
            val identity=device.config.plan.source(call)
            messagePacket?.let {AprsMessages.parse(it.line())}?.takeIf {it.recipient==identity && it.sender!=identity && it.sender!=call}?.let {
                if(it.acknowledgement==null && AprsSpatial.heardOnRadio(packet)) {
                    replies.entries.removeIf {entry->now-entry.value.second>heardMillis}
                    if(replies.size<4096 || it.sender in replies.keys) replies[it.sender]=name to now
                }
                incoming.send(it.copy(recipient=call,replyPort=name))
            }
            if(!RadioPacket.address(call)) return@withLock
            val config=device.config
            if(config.flag("digipeater") && !config.flag("passall") && !router.duplicate("digi",packet,now)) {
                router.digipeat(packet,config.list("digi_transforms"))?.let {
                    val outputs=config.list("digi_outputs").ifEmpty {listOf(name)}
                    for(target in outputs) if(devices[target]?.transmit(it)==true) router.transmitted("digi",packet,now)
                }
            }
            val isClient=client
            if(config.flag("rf_to_is") && !(config.flag("no_gate_me") && (packet.source==call || packet.source==identity)) && !config.flag("passall") && isClient?.state?.value==AprsConnectionState.VERIFIED && !router.duplicate("igate",packet,now)) {
                router.toInternet(packet,config.canTransmit && config.flag("is_to_rf"))?.let {
                    try {isClient.sendGated(call,it);internetTraffic("TX",it);router.transmitted("igate",packet,now)}
                    catch(cancelled: CancellationException) {throw cancelled} catch(_: Exception) { /* No offline queue. */ }
                }
            }
        } }
        scope.launch {while(isActive) {routing.withLock {stations.value=store.snapshot(System.currentTimeMillis())};delay(1000)}}
    }
    @Synchronized fun updatePorts(configs: List<Properties>) {
        val enabled=configs.filter {it.getProperty("enabled").toBoolean()}.map {PortConfig(FeedConfiguration.effective(it,savedSettings,call))}
        val previous=devices
        val unchanged=enabled.filter {previous[it.name]?.config?.values==it.values}.map {it.name}.toSet()
        val retiring=previous.filterKeys {it !in unchanged}
        if(retiring.isNotEmpty())runBlocking {
            withTimeoutOrNull(2500) {coroutineScope {retiring.values.forEach {port->launch(Dispatchers.IO){runCatching {port.shutdown()}}}}}
        }
        previous.filterKeys {it !in unchanged}.forEach {(name,port)->
            port.close()
            fixes.remove(name)
            weatherReadings.remove(name)
        }
        devices=enabled.associate {config->
            val name=config.name
            name to (previous[name]?.takeIf {name in unchanged} ?: DevicePort(config,scope,{events.send(name to it);true},{reading->
                fixes[name]=if(!reading.valid && reading.position==null) fixes[name]?.copy(valid=false,detail=reading.detail) ?: reading else reading
            },{packet->traffic(name,"TX",packet.line())},{sample->weatherReadings[name]=sample},network,{message->traffic(name,"LOG",message)},{message->traffic(name,"RAW",message)}))
        }
        statusObserver?.cancel()
        val current=devices
        deviceStatuses.value=current.values.map {it.status.value}
        if(current.isNotEmpty()) statusObserver=scope.launch {
            combine(current.values.map {it.status}) {it.toList()}.collect {latest->
                if(devices===current) deviceStatuses.value=latest
            }
        }
    }
    fun attach(value: AprsIsClient?) {
        internetJob?.cancel();client=value
        internetStatus.value=if(value==null)internetStatus.value?.copy(detail="Station APRS-IS disconnected",connected=false)
            else (internetStatus.value?:PortStatus("Station APRS-IS","",connection="Station setup")).copy(detail="Connecting to APRS-IS",connected=false)
        if(value!=null) internetJob=scope.launch {
            launch {value.state.collect {state->internetStatus.update {it?.copy(detail=connectionLabel(state),connected=state in listOf(AprsConnectionState.RECEIVING,AprsConnectionState.VERIFIED))}}}
            launch {value.messages.collect {incoming.send(it)}}
            value.packets.collect {line->
            internetTraffic("RX",line)
            val packet=RadioPacket.parse(line) ?: return@collect
            routing.withLock {
                val now=System.currentTimeMillis();router.observeInternet(packet,now)
                AprsProtocol.parse(line,now)?.let {positions[it.callsign]=AprsSpatial.fix(it)}
                if(positions.size>10000){positions.entries.removeIf {now-it.value.timeMillis>1800000};while(positions.size>10000)positions.keys.firstOrNull()?.let {positions.remove(it)}}
                packet.path.indexOfFirst {it in listOf("qAR","qAr","qAo")}.takeIf {it>=0}?.let {index->packet.path.getOrNull(index+1)?.let {if(igates.size<4096)igates.add(it)}}
                if(!RadioPacket.address(call)) return@withLock
                for((name,device) in devices) {
                    val config=device.config;val action="is:$name"
                    if(!config.isRf || !config.flag("is_to_rf") || !config.canTransmit || config.flag("passall") || router.duplicate(action,packet,now)) continue
                    router.toRadio(name,packet,now,config.path("message_path"),config.list("gate_calls"),config.list("gate_objects"),config.gateFilter.matches(packet,positions[call],positions,igates))?.let {
                        if(device.transmit(it)) {router.transmitted(action,packet,now);router.gatedToRadio(name,packet,now)}
                    }
                }
            }
        } }
    }
    private fun internetTraffic(direction:String,line:String) {
        internetStatus.update {status->status?.copy(received=status.received+if(direction=="RX")1 else 0,transmitted=status.transmitted+if(direction=="TX")1 else 0)}
        traffic("APRS-IS",direction,line)
    }
    suspend fun queryModem(name: String)=devices[name]?.queryModem()==true
    fun isService(name:String)=devices[name]?.config?.protocol in PortPreferences.services
    fun weather(name:String)=weatherReadings[name]
    fun sky()=devices.mapValues {it.value.gpsSky.value}.filterValues {it.time>0}
    fun heardCalls()=heardForChat.filterValues {System.currentTimeMillis()-it.second in 0..heardMillis}.keys.sorted()
    fun positions()=positions.toMap()
    fun localCalls()=localHeard.filterValues {System.currentTimeMillis()-it.second in 0..heardMillis}.toSortedMap().map {(call,h)->if(h.first==0)call else "$call(${h.first})"}
    fun directCalls()=directHeard.filterValues {System.currentTimeMillis()-it in 0..heardMillis}.keys.sorted()
    fun heardReport(call:String):String {
        val h=heardHours[call]?:return "$call not heard on RF"
        val hour=System.currentTimeMillis()/3600000
        return synchronized(h){"$call HEARD: "+(0L..7L).joinToString(" "){ago->val index=((hour-ago)%24).toInt()*2;if(h[index]==hour-ago)h[index+1].toString() else "."}}
    }
    suspend fun answer(port:String,line:String,recipient:String?=null):Boolean {
        if(port=="APRS-IS")return broadcast(line,true,false)
        val device=devices[port]?.takeIf {it.config.flag("messages")}?:return false
        val packet=RadioPacket.parse(line.trimEnd('\r','\n'))?:return false
        if(!device.config.isRf)return recipient?.let {device.replyTo(it,packet)}?:false
        return device.transmit(packet.copy(source=device.config.plan.source(call),path=device.config.path("message_path")))
    }
    suspend fun publishServices(port:String,line:String) {
        val packet=RadioPacket.parse(line)?:return
        devices.filter {it.key!=port && it.value.config.protocol in PortPreferences.services && it.value.config.protocol!="CWOP"}.values.forEach {it.transmit(packet)}
    }
    fun gps(name: String)=fixes[name] ?: GpsReading(detail="Waiting for GPS port")
    override fun canSend()=client?.canSend()==true || RadioPacket.address(call) && devices.values.any {it.ready && it.config.canTransmit && it.config.flag("messages")}
    override suspend fun sendMessage(account: String, recipient: String, text: String, id: String) {
        check(account==call);sendChat(recipient,AprsMessages.packet(account,recipient,text,id))
    }
    override suspend fun acknowledgeReceived(account:String,message:AprsMessage) {
        val port=message.replyPort ?: return super.acknowledgeReceived(account,message)
        val device=devices[port] ?: return
        if(!device.config.isRf || !device.config.flag("messages") || !device.config.canTransmit)return
        val id=message.acknowledgementId ?: message.id ?: return
        check(device.transmit(AprsTnc.acknowledge(device.config.plan.source(account),message.sender,id,device.config.path("message_path"))))
    }
    override suspend fun acknowledge(account: String, recipient: String, id: String) {
        check(account==call);sendChat(recipient,AprsMessages.ack(account,recipient,id))
    }
    override suspend fun sendPending(account:String,message:PendingChat) {
        check(account==call)
        sendChat(message.peer,if(message.requestAck) AprsMessages.packet(account,message.peer,message.body,message.wireId)
            else AprsMessages.unnumbered(account,message.peer,message.body),message.route)
    }
    private suspend fun sendChat(recipient: String, line: String, route:String="best") {
        require(route in listOf("best","rf","is"))
        val local=localForChat[recipient]?.takeIf {System.currentTimeMillis()-it.second in 0..heardMillis}
        if(route=="best" && local!=null) {
            check(devices[local.first]?.replyTo(recipient,requireNotNull(RadioPacket.parse(line.trimEnd('\r','\n'))))==true){"Local client unavailable"}
            return
        }
        val candidates=devices.values.filter {it.config.isRf && route!="is" && it.ready && it.config.canTransmit && it.config.flag("messages")}
        val preferred=replies[recipient]?.takeIf {System.currentTimeMillis()-it.second in 0..heardMillis}
        val heard=preferred ?: heardForChat[recipient]?.takeIf {System.currentTimeMillis()-it.second in 0..heardMillis}
        val device=candidates.firstOrNull {it.config.name==heard?.first}
        val packet=requireNotNull(RadioPacket.parse(line.trimEnd('\r','\n')))
        if(device!=null) {check(device.transmit(packet.copy(source=device.config.plan.source(call),path=device.config.path("message_path"))));return}
        check(preferred==null || route=="is") {"Receiving port is unavailable for replies"}
        val connection=client
        if(route!="rf" && connection?.canSend()==true) {
            // Message framing is already validated above, including its APRS destination.
            connection.sendBroadcast(call,line);internetTraffic("TX",line);return
        }
        val fallback=checkNotNull(candidates.firstOrNull()) {"No messaging output"}
        check(fallback.transmit(packet.copy(source=fallback.config.plan.source(call),path=fallback.config.path("message_path"))))
    }
    fun beaconAvailable(useIs: Boolean, useRf: Boolean)=
        useIs && client?.canSend()==true || useRf && devices.values.any {
            it.ready && it.config.isRf && it.config.canTransmit && it.config.flag("beacon")
        }
    fun available()=client?.state?.value==AprsConnectionState.VERIFIED || devices.values.any {it.ready && it.config.canTransmit}
    /** Immediate directed Internet item reply: never queue a stale object or fall back to RF. */
    suspend fun queryItem(recipient:String,text:String):Boolean {
        val connection=client?.takeIf {it.canSend()} ?: return false
        val line=AprsMessages.unnumbered(call,recipient,text)
        connection.sendBroadcast(call,line);internetTraffic("TX",line);return true
    }
    /** A report can target IS, selected RF ports, or both. Empty ports means all eligible RF ports. */
    suspend fun broadcast(line: String, useIs: Boolean=true, useRf: Boolean=true, selected: List<String> = emptyList(), rfPath: String?=null): Boolean {
        val packet=RadioPacket.parse(line.trimEnd('\r','\n')) ?: return false
        AprsProtocol.parse(packet.line(),System.currentTimeMillis())?.let {positions[it.callsign]=AprsSpatial.fix(it)}
        var sent=false
        val connection=client
        if(useIs && connection?.state?.value==AprsConnectionState.VERIFIED) {
            try {connection.sendBroadcast(call,line);internetTraffic("TX",line);sent=true}
            catch(cancelled: CancellationException) {throw cancelled} catch(_: Exception) { }
        }
        if(useRf && RadioPacket.address(call)) for((name,device) in devices) {
            val objectReport=packet.payload.firstOrNull() in listOf(';',')')
            if(selected.isNotEmpty() && name !in selected || !device.config.flag(if(objectReport) "objects" else "beacon")) continue
            val path=rfPath?.split(',')?.filter {it.isNotBlank()} ?: device.config.path("beacon_path")
            val station=device.config.isRf && packet.source==call && !objectReport
            val rotate=station && rfPath==null && packet.payload.firstOrNull() in listOf('!', '=', '/', '@', '>', '_')
            val source=if(station)device.config.plan.source(call) else packet.source
            if(device.transmit(packet.copy(source=source,path=path),rotate)) sent=true
        }
        return sent
    }
    suspend fun shutdown() {
        try {coroutineScope {devices.values.forEach {port->launch {port.shutdown()}}}}
        finally {close()}
    }
    override fun close() {internetJob?.cancel();devices.values.forEach {it.close()};events.close();incoming.close();scope.cancel()}
}
