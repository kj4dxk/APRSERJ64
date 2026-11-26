package org.aprserj64

import org.aprsfoundation.core.AprsStation
import kotlin.test.*

class StationLabelPlacementTest {
 private fun station(call:String,lon:Double)=AprsStation(call,0.0,lon,'/','>',"",0)
 private fun place(points:List<AprsStation>,center:Double,selected:String?=null,limit:Int=100)=
  placeMapLabels(points,points.map {it.callsign}.toSet(),selected,0.0,center,10.0,640.0,480.0,limit){64 to 22}

 @Test fun offscreenCallsDoNotConsumeTheLimit() {
  val target=station("W4MCO-2",-81.0)
  val points=(1..400).map {station("A$it",0.0)}+target
  assertEquals(listOf(target),place(points,-81.0,limit=1).map {it.station})
  assertTrue(place(points,0.0,limit=1).none {it.station==target})
 }
 @Test fun crowdedCallsTryOtherSidesAndSelectedCallHasPriority() {
  val points=(1..8).map {station("CALL$it",179.99)}
  val labels=place(points,-179.99,"CALL8")
  assertEquals("CALL8",labels.first().station.callsign)
  assertEquals(4,labels.map {it.dx to it.dy}.distinct().size)
  assertEquals(4,labels.size)
 }
}
