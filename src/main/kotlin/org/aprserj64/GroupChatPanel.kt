package org.aprserj64

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.ui.unit.sp
import androidx.compose.material.DropdownMenu
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.aprsfoundation.core.*

private val announcementGroup = Regex("[A-Z0-9_-]{1,20}")

internal fun groupIn(row:ChatRow,server:String):String? {
    if(row.outgoing && row.peer!=server) return null
    val group = when {
        !row.outgoing && row.body.startsWith("N:") -> row.body.substringAfter("N:").substringBefore(' ')
        row.body.startsWith("CQ ",ignoreCase=true) -> row.body.split(' ',limit=3).takeIf {it.size==3}?.get(1)
        else -> null
    }
    return group?.uppercase()?.takeIf(announcementGroup::matches)
}
internal suspend fun AppModel.queueGroupCommand(account:String,server:String,group:String,command:String,leaveAfter:Boolean=false) {
    val commands=if(leaveAfter) listOf(command,AprsServices.group("U",group)) else listOf(command)
    database.enqueueParts(account,server,commands,internetOnly=true)
    if(server!=settings.getProperty("groups.server")) return
    val saved=names(settings.getProperty("groups.names"))
    if(command.startsWith("J ") && group !in saved) updateFeature("groups.names",encodedNames(saved+group))
    if(leaveAfter || command.startsWith("U ")) updateFeature("groups.names",encodedNames(saved-group))
}

internal fun announcementServer(row:ChatRow,configuredServer:String):String =
    if(row.peer=="ANSRVR" || !row.outgoing && row.body.startsWith("N:")) "ANSRVR" else configuredServer

@Composable internal fun GroupChatPanel(
    model:AppModel, account:String, rows:List<ChatRow>, initialGroup:String,
    stationMenu:(String)->List<ContextMenuItem>, server:String, hotgStatus:String,
) {
    var group by remember(server,initialGroup) {mutableStateOf(initialGroup)}
    val drafts=remember(account,server){mutableStateMapOf<String,String>()}
    val body=drafts[group].orEmpty()
    var independentDraft by remember(account){mutableStateOf("")}
    var showActions by remember(server){mutableStateOf(false)}
    val entries by model.groups.entries.collectAsState()
    val independent by model.peerGroup.collectAsState()
    var useIndependent by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    var busy by remember {mutableStateOf(false)}
    val validGroup=announcementGroup.matches(group)
    fun send(command:String,leaveAfter:Boolean=false) {
        if(busy)return
        val submittedGroup=group
        val submittedBody=body
        busy=true
        scope.launch {try {
            model.queueGroupCommand(account,server,submittedGroup,command,leaveAfter)
            if(command.startsWith("CQ ") && drafts[submittedGroup]==submittedBody) drafts.remove(submittedGroup)
        }
            catch(_:Exception){model.error.value="Unable to queue the group command"} finally {busy=false}}
    }
    Column(Modifier.fillMaxSize().padding(top=8.dp)) {
        independent?.let {service->
            HelpTextButton("Switch group service",onClick={useIndependent=!useIndependent}){HelpText(if(useIndependent) "Open "+server else "Open "+model.settings.getProperty("groups.peer_name"))}
            if(useIndependent){
                val state by service.view.collectAsState()
                val issue by service.issue.collectAsState()
                HelpText(model.settings.getProperty("groups.peer_name")+" · relay "+(state.primary ?: "waiting"))
                HelpText("Members: "+state.members.sorted().joinToString(", "))
                val member=account in state.members
                HelpTextButton("Change your group membership",onClick={service.append(if(member)"leave" else "join")}){HelpText(if(member)"Leave" else "Join")}
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(state.history) {event->ContextMenuArea(items={stationMenu(event.author)}){
                        MessageBubble(event.author==account){HelpText(event.author,fontWeight=FontWeight.Bold);HelpText(event.body)}
                    }}
                }
                HelpField("Independent group message",independentDraft,{independentDraft=it},label={HelpText("Message")})
                HelpTextButton("Send to independent group",enabled=member && independentDraft.isNotBlank() && independentDraft.length<=300,onClick={runCatching {service.append("text",independentDraft);independentDraft=""}.onFailure {model.error.value="Unable to submit group message"}}){HelpText("Send to group")}
                if(issue.isNotEmpty())HelpText(issue)
                return@Column
            }
        }
        val configuredServer=model.settings.getProperty("groups.server")
        HelpText(if(group.isBlank()) "Groups · "+server else group+" · "+server,fontSize=16.sp,fontWeight=FontWeight.Bold)
        HelpText("Internet only",fontSize=12.sp)
        if(group=="HOTG" && server=="ANSRVR" && hotgStatus.isNotEmpty()) HelpText(hotgStatus,fontSize=12.sp)
        HelpField("Announcement group name",group,{group=it.trim().uppercase()},
            modifier=Modifier.fillMaxWidth(),label={HelpText("Group name")},singleLine=true,fill=true)
        val saved=if(server==configuredServer) names(model.settings.getProperty("groups.names")) else emptyList()
        val rooms=(listOf("HOTG")+saved+rows.mapNotNull {row->
            groupIn(row,server).takeIf {announcementServer(row,configuredServer)==server}
        }).distinct()
        val ready=!busy && AprsProtocol.validCallsign(account)
        Row(verticalAlignment=Alignment.CenterVertically) {
            val choices=listOf("" to "Server replies")+rooms.map {it to if(it=="HOTG") "HOTG (APRS Thursday)" else it}
            ChoiceMenu("Conversation",group,choices,Modifier.weight(1f)) {group=it}
            Box {
                HelpTextButton("Group membership and directory commands",onClick={showActions=true}){HelpText("Actions")}
                DropdownMenu(expanded=showActions,onDismissRequest={showActions=false}) {
                    val directory=listOf("?" to "Discover groups","L" to "Membership list") +
                        if(server=="ANSRVR") listOf("D" to "Group directory") else emptyList()
                    val roomActions=listOf("J" to "Join quietly","U" to "Leave") +
                        if(server=="ANSRVR") listOf("?" to "Member count","D" to "Group details","K" to "Keep alive") else emptyList()
                    for((action,label) in directory) {
                        HelpMenuItem(label,enabled=ready,onClick={showActions=false;send(if(action=="D") "D" else AprsServices.group(action))}){HelpText(label)}
                    }
                    if(validGroup) for((action,label) in roomActions) {
                        HelpMenuItem(label,enabled=ready,onClick={showActions=false;send(AprsServices.group(action,group))}){HelpText(label)}
                    }
                }
            }
        }
        val membership=entries.firstOrNull {it.group==group && server==configuredServer}
        val now by produceState(System.currentTimeMillis()) {while(true){value=System.currentTimeMillis();kotlinx.coroutines.delay(60_000)}}
        if(validGroup) {
            val membershipLabel=if(membership?.state=="Confirmed member") {
                val minutesLeft=(membership.time+12*60*60_000L-now)/60_000
                if(minutesLeft>0) "Confirmed member · estimated expiry in "+minutesLeft/60+"h "+minutesLeft%60+"m"
                else "Confirmation expired · request the membership list"
            } else membership?.state ?: "Membership unconfirmed"
            HelpText(membershipLabel,fontSize=12.sp)
        }
        if(server=="CQSRVR") HelpText("Membership expires after 12 hours. One CQ announcement per group every 30 minutes.",fontSize=12.sp)
        val messages=rows.filter {row->
            val namedGroup=groupIn(row,server)
            if(namedGroup==null) group.isBlank() && row.peer==server
            else namedGroup==group && announcementServer(row,configuredServer)==server
        }.takeLast(100)
        val unread=messages.filter {it.unread}
        LaunchedEffect(account,unread){unread.groupBy {it.peer}.forEach {(peer,seen)->model.database.markDisplayed(account,peer,seen.map {it.id})}}
        val list=rememberLazyListState()
        LaunchedEffect(group,messages.lastOrNull()?.id){if(messages.isNotEmpty()) list.scrollToItem(messages.lastIndex)}
        LazyColumn(Modifier.weight(1f).padding(vertical=8.dp),state=list,verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(messages.isEmpty()) item {HelpText(if(group.isBlank()) "Choose a group or view server replies here." else "No messages in this group yet.")}
            items(messages,key={it.id}) {row->
                val sender=if(row.outgoing) "You" else row.peer
                val bodyText=when {
                    row.outgoing && row.body.startsWith("CQ ") -> row.body.substringAfter(" ", "").substringAfter(" ", "")
                    row.body.startsWith("N:$group ") -> row.body.substringAfter(" ")
                    else -> row.body
                }
                ContextMenuArea(items={stationMenu(if(row.outgoing) account else row.peer)}) {
                    MessageBubble(row.outgoing) {
                        HelpText(sender,fontWeight=FontWeight.Bold,fontSize=12.sp)
                        HelpText(bodyText,Modifier.padding(vertical=4.dp))
                        HelpText(messageTime(row.time)+(if(row.outgoing) " · "+row.status.lowercase().replace('_',' ') else ""),fontSize=11.sp)
                    }
                }
            }
        }
        if(!validGroup) return@Column
        HelpField("Group message",body,{drafts[group]=it},Modifier.fillMaxWidth(),label={HelpText("Message")},maxLines=3,fill=true)
        val command=runCatching {AprsServices.group("CQ",group,body)}.getOrNull()
        val allowed=server!="CQSRVR" || rows.none {it.outgoing && groupIn(it,server)==group && now-it.time<1_800_000}
        val canSend=ready && validGroup && command!=null && body.isNotBlank() && allowed
        FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            HelpTextButton("Send a group message",enabled=canSend,onClick={command?.let {send(it)}}){HelpText("Send")}
            HelpTextButton("Queue the announcement followed by a leave request",enabled=canSend,onClick={command?.let {send(it,true)}}){HelpText("Check in and leave")}
        }
        HelpText(body.encodeToByteArray().size.toString()+"/"+(63-group.length)+" bytes",fontSize=11.sp)
    }
}
