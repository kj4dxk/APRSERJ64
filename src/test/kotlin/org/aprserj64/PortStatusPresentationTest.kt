package org.aprserj64
import kotlin.test.*

class PortStatusPresentationTest {
    @Test fun gpsAndRadio() {
        val gps = PortStatus("USB receiver","Connected",connected=true,gpsOnly=true)
        val radio = PortStatus("VHF","Retry in 5s",4,2)
        fun view(ports:List<PortStatus>,expanded:Boolean=false,fix:Boolean=false)=
            portStatusPresentation(ports,expanded,"USB receiver",fix)
        assertEquals(PortStatusPresentation(null,emptyList()),view(emptyList()))
        assertEquals(listOf("USB receiver: Connected · Waiting for fix"),view(listOf(gps)).rows)
        assertEquals(PortStatusPresentation(null,listOf("USB receiver: Connected · Fix available")),view(listOf(gps),true,true))
        assertEquals(listOf("USB receiver: Disconnected"),view(listOf(gps.copy(connected=false,detail="Disconnected")),fix=true).rows)
        val both=listOf(gps,radio)
        assertTrue(view(both).toggle!!.contains("1/2"))
        assertTrue(view(both).rows.isEmpty())
        assertEquals(listOf("USB receiver: Connected · Fix available","VHF: Retry in 5s · RX 4 / TX 2"),view(both,true,true).rows)
    }
}
