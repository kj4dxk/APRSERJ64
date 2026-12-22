// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import org.aprsfoundation.core.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class DiscoveryList(val label:String) {
    PRESENT("Operator present"), CAPABLE("Messaging capable"), REPLIES("Recent replies")
}

internal data class ChatCandidate(val call:String, val time:Long, val detail:String)
internal const val PRESENCE_WINDOW = 15 * 60_000L
private const val REPLY_WINDOW = 15 * 60_000L

// A symbol-table overlay changes the meaning of primary symbols. Keep presence in the comment.
private const val OPERATOR_MARKER = "[OP]"
internal fun operatorBeaconComment(comment:String,enabled:Boolean,lastInput:Long,now:Long):String {
    if(!enabled || lastInput<=0 || now-lastInput !in 0 until PRESENCE_WINDOW) return comment
    val marked = if(comment.isEmpty()) OPERATOR_MARKER else comment+" "+OPERATOR_MARKER
    return if(marked.length<=120) marked else comment
}

internal class ChatDiscovery {
    private val present = mutableMapOf<String,ChatCandidate>()
    private val capable = mutableMapOf<String,ChatCandidate>()
    private val replyRevision = MutableStateFlow(0L)
    val replyChanges = replyRevision.asStateFlow()
    private val replies = mutableMapOf<String,ChatCandidate>()
    private val directed = mutableMapOf<Pair<String,String>,Long>()
    private val duplicates = mutableMapOf<AprsMessage,Long>()
    private var lastSweep = 0L

    @Synchronized fun observe(line:String, now:Long) {
        if(now-lastSweep >= 60_000) {
            present.values.removeIf {now-it.time > PRESENCE_WINDOW}
            capable.values.removeIf {now-it.time > 24*60*60_000L}
            replies.values.removeIf {now-it.time > REPLY_WINDOW}
            directed.values.removeIf {now-it > REPLY_WINDOW}
            duplicates.values.removeIf {now-it > REPLY_WINDOW}
            lastSweep=now
        }
        val packet=RadioPacket.parse(line,receiveOnly=true)?.content(receiveOnly=true) ?: return
        val call=packet.source
        if(!AprsProtocol.validCallsign(call)) return
        when(val type=packet.payload.firstOrNull()) {
            '!', '=', '/', '@', '\'', '`' -> {
                val station=AprsProtocol.parse(packet.line(),now) ?: return
                if(station.comment.endsWith(OPERATOR_MARKER)) present[call]=ChatCandidate(call,now,"Operator present")
                else if(station.symbolTable=='O') present[call]=ChatCandidate(call,now,"O overlay reported")
                else present.remove(call)
                val messaging=when(type) {
                    '=', '@' -> true
                    '!', '/' -> false
                    else -> MicE.messagingCapability(packet.payload)
                }
                if(messaging==true) capable[call]=ChatCandidate(call,now,"Advertised messaging")
                else if(messaging==false) capable.remove(call)
            }
            ':' -> {
                val msg=AprsMessages.parse(packet.line()) ?: return
                val to=msg.recipient
                if(msg.acknowledgement!=null || !AprsProtocol.validCallsign(to) || call==to ||
                    to.startsWith("BLN") || to.startsWith("NWS-") || msg.text.startsWith("AA:",true) ||
                    msg.text.startsWith('?') || msg.text.startsWith(')') ||
                    listOf("PARM.","UNIT.","EQNS.","BITS.").any(msg.text::startsWith)) return
                val key=msg.copy(replyAck=null,acknowledgementId=null)
                val previous=duplicates[key]
                if(previous!=null && now-previous in 0..(if(msg.id==null) 30_000L else REPLY_WINDOW)) return
                duplicates[key]=now
                directed[to to call]?.let {first ->
                    if(now-first in 0..REPLY_WINDOW) {
                        val minutes=(now-first)/60_000
                        val lag=if(minutes==0L) "under 1 min" else "$minutes min"
                        replies[call]=ChatCandidate(call,now,"Replied to $to in $lag")
                        replyRevision.value++
                    }
                }
                directed[call to to]=now
            }
        }
    }

    @Synchronized fun list(kind:DiscoveryList,now:Long,own:String):List<ChatCandidate> {
        val (rows,lifetime)=when(kind) {
            DiscoveryList.PRESENT -> present to PRESENCE_WINDOW
            DiscoveryList.CAPABLE -> capable to 24*60*60_000L
            DiscoveryList.REPLIES -> replies to REPLY_WINDOW
        }
        return rows.values.filter {it.call!=own && now-it.time in 0..lifetime}
            .sortedWith(compareByDescending<ChatCandidate>{it.time}.thenBy {it.call})
    }
}
