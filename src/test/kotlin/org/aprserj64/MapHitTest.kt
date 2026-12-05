package org.aprserj64
import org.aprsfoundation.core.AprsStation
import kotlin.test.*

class MapHitTest {
 @Test fun offsetLabelSelectsItsStationInsteadOfAnOverlappingOwnStation() {
  val own=AprsStation("N0CALL",0.0,0.0,'/','-',"",0)
  val peer=own.copy(callsign="N1CALL")
  val labels=listOf(MapLabel(peer,0.0,35.0))
  fun hit(x:Double,y:Double)=hitMapStation(listOf(own,peer),labels,x,y,0.0,0.0,8.0,800.0,600.0){80 to 20}
  assertEquals("N1CALL",hit(400.0,335.0)?.callsign)
  assertEquals("N1CALL",hit(439.0,344.0)?.callsign)
  assertNull(hit(442.0,335.0))
  assertEquals("N0CALL",hit(400.0,300.0)?.callsign)
  assertNull(hit(400.0,250.0))
 }
 @Test fun wrappedLongitudeAndViewportBoundsMatchVisibleMap() {
  val peer=AprsStation("N1CALL",0.0,-179.99,'/','>',"",0)
  val (x,y)=mapScreenPoint(peer.latitude,peer.longitude,0.0,179.99,4.0,800.0,600.0)
  assertTrue(x in 400.0..402.0)
  assertEquals(peer,hitMapStation(listOf(peer),emptyList(),x,y,0.0,179.99,4.0,800.0,600.0){80 to 20})
  assertNull(hitMapStation(listOf(peer),emptyList(),-1.0,y,0.0,179.99,4.0,800.0,600.0){80 to 20})
 }
}
