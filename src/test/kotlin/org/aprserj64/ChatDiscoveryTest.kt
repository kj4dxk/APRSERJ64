package org.aprserj64

import kotlin.test.*
import org.aprsfoundation.core.*

class ChatDiscoveryTest {
    private val tracker=ChatDiscovery()
    private fun calls(kind:DiscoveryList,t:Long)=tracker.list(kind,t,"").map {it.call}
    private fun message(from:String,to:String,text:String,t:Long) =
        tracker.observe(AprsMessages.unnumbered(from,to,text).trimEnd(),t)

    @Test fun activityNeverReplacesSymbolsOrTruncatesComments() {
        val position=BeaconPosition(AprsFix(28.5,-81.2,1000))
        for(code in listOf("/l","/$","/R","5#","\\Q")) {
            val format=BeaconFormat(table=code[0],symbol=code[1])
            val line=BeaconPackets.position("W1AAA",position,format,operatorBeaconComment("Test",true,1,1))
            val station=assertNotNull(AprsProtocol.parse(line.trimEnd(),1))
            assertEquals(code,station.symbolTable.toString()+station.symbol)
            assertTrue(line.trimEnd().endsWith("Test [OP]"))
        }
        assertEquals("x".repeat(120),operatorBeaconComment("x".repeat(120),true,1,1))
        assertEquals("",operatorBeaconComment("",true,1,PRESENCE_WINDOW+1))
        assertEquals("",operatorBeaconComment("",false,1,1))
        assertEquals("",operatorBeaconComment("",true,0,10))
    }

    @Test fun ownBeaconReportsMessagingWhileActiveAndIdle() {
        val position=BeaconPosition(AprsFix(28.5,-81.2,1000))
        for(format in listOf(BeaconFormat(timestamp=BeaconTimestamp.NONE),BeaconFormat(),
            BeaconFormat(compressed=true),BeaconFormat(micE=true))) {
            for(elapsed in listOf(899_999L,900_000L)) {
                val now=1000+elapsed
                val wire=BeaconPackets.position("W1AAA",position,format,operatorBeaconComment("",true,1000,now)).trimEnd()
                val payload=wire.substringAfter(':')
                when {
                    format.micE -> assertEquals('`',payload[9])
                    format.timestamp==BeaconTimestamp.NONE -> assertEquals('=',payload.first())
                    else -> assertEquals('@',payload.first())
                }
                assertEquals(format.table,AprsProtocol.parse(wire,now)?.symbolTable)
                tracker.observe(wire,now)
                assertEquals(elapsed<900_000, calls(DiscoveryList.PRESENT,now).contains("W1AAA"),wire)
                assertEquals(listOf("W1AAA"),calls(DiscoveryList.CAPABLE,now))
            }
        }
    }

    @Test fun overlayAndCapabilityAreIndependentAndExpire() {
        tracker.observe("GATE01>APRS:}W1AAA-2>APRS:=4903.50NO07201.75W-Test",1)
        assertEquals(listOf("W1AAA-2"),calls(DiscoveryList.PRESENT,1))
        assertEquals(listOf("W1AAA-2"),calls(DiscoveryList.CAPABLE,1))
        assertTrue(calls(DiscoveryList.PRESENT,PRESENCE_WINDOW+2).isEmpty())
        tracker.observe("W1AAA-2>APRS:=4903.50N/07201.75W-Test",2)
        assertTrue(calls(DiscoveryList.PRESENT,2).isEmpty())
        tracker.observe("W1AAA-2>APRS:!4903.50NO07201.75W-Test",3)
        assertTrue(calls(DiscoveryList.CAPABLE,3).isEmpty())
        assertEquals(listOf("W1AAA-2"),calls(DiscoveryList.PRESENT,3))
    }

    @Test fun onlyReciprocalTextWithinFifteenMinutesCounts() {
        message("W1AAA","W2BBB-1","Hello",1)
        message("W2BBB-1","W1AAA","ack37",2)
        message("W2BBB-1","W1AAA","AA: Away",3)
        message("W2BBB-1","W3CCC","Wrong recipient",4)
        message("W2BBB-2","W1AAA","Other SSID",5)
        assertTrue(calls(DiscoveryList.REPLIES,5).isEmpty())
        assertEquals(0L,tracker.replyChanges.value)
        message("W2BBB-1","W1AAA","Hello there",900001)
        assertEquals(1L,tracker.replyChanges.value)
        assertEquals(listOf("W2BBB-1"),calls(DiscoveryList.REPLIES,900001))
        assertTrue(calls(DiscoveryList.REPLIES,1800002).isEmpty())
    }

    @Test fun duplicateCannotExtendReplyWindowOrCreateReverseReply() {
        val packet=AprsMessages.packet("W1AAA","W2BBB","Hello","33").trimEnd()
        tracker.observe(packet,1)
        tracker.observe(packet,800001)
        message("W2BBB","W1AAA","Late reply",900002)
        assertTrue(calls(DiscoveryList.REPLIES,900002).isEmpty())
        message("W3CCC","W4DDD","Hi",1000000)
        message("W4DDD","W3CCC","Hi too",1000001)
        message("W3CCC","W4DDD","Hi",1000002)
        assertEquals(listOf("W4DDD"),calls(DiscoveryList.REPLIES,1000002))
    }
}
