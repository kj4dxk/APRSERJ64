package org.aprserj64

import java.awt.Rectangle
import java.nio.file.Files
import java.util.Properties
import kotlin.test.*
import org.aprsfoundation.core.*

class LinuxDecember15Test {
 @Test fun rightEdgeLayoutStaysAnchoredThroughMaximizeAndRestore() {
  val workArea=Rectangle(0,0,1920,1040)
  val expected=Rectangle(480,0,1440,1040)
  val home=Files.createTempDirectory("right-edge")
  AppModel(home).use { it.recordWindowLayout(1440,1040,false,480,0) }
  for(maximized in listOf(true,false,true,false)) {
   AppModel(home).use { model->
    val p=model.settings
    fun value(key:String)=p.getProperty("display.window_"+key).toInt()
    assertEquals(expected,restoreWindow(workArea,value("width"),value("height"),value("x"),value("y")))
    model.recordWindowLayout(1440,1040,maximized,480,0)
   }
  }
 }

 @Test fun windowCoordinatesSurviveCloseAndClampOnlyWhenOffscreen() {
  val secondary=Rectangle(-1920,0,1920,1040)
  assertEquals(Rectangle(-1700,40,1000,700),restoreWindow(secondary,1000,700,-1700,40))
  val home=Files.createTempDirectory("window-position")
  AppModel(home).use {it.recordWindowLayout(1000,700,false,900,40)}
  val p=SettingsStore(home).values
  assertEquals("900",p.getProperty("display.window_x"));assertEquals("40",p.getProperty("display.window_y"))
  assertEquals(Rectangle(900,40,1000,700),restoreWindow(Rectangle(0,0,1920,1040),1000,700,900,40))
  assertEquals(Rectangle(0,0,1000,700),restoreWindow(Rectangle(0,0,1280,720),1000,700,-500,0))
  AppModel(home).use {it.recordWindowLayout(0,0,true)}
  val max=SettingsStore(home).values
  assertEquals("900",max.getProperty("display.window_x"));assertEquals("1000",max.getProperty("display.window_width"));assertEquals("true",max.getProperty("display.window_maximized"))
 }
 @Test fun objectsStartUnsetCannotBeaconAndDraftMovementIsTransactional() {
  val home=Files.createTempDirectory("map-object");val store=SettingsStore(home)
  val unset=newMapObject().apply {setProperty("name","TESTOBJ")}
  assertEquals("false",unset.getProperty("location_set"));assertEquals("false",unset.getProperty("enabled"))
  BeaconConfiguration(store.values,listOf(unset))
  assertFailsWith<IllegalArgumentException> {BeaconConfiguration(store.values,listOf(Properties().apply {putAll(unset);setProperty("enabled","true")}))}
  store.entities=listOf(unset);store.save()
  assertEquals("false",SettingsStore(home).entities.single().getProperty("location_set"))
  AppModel(home).use {model->
   val draft=MapObjectDraft(model.entities.single());assertNull(draft.point())
   draft.place(MapLocation(49.2,-122.9));assertEquals("0.0",model.entities.single().getProperty("latitude"))
   assertTrue(draft.save(model));assertEquals("49.2",SettingsStore(home).entities.single().getProperty("latitude"))
   val zero=MapObjectDraft(model.entities.single())
   zero.place(MapLocation(0.0,0.0))
   assertEquals("true",zero.properties().getProperty("location_set"))
   assertFalse(draft.save(model))
   val cancelled=MapObjectDraft(model.entities.single());cancelled.place(MapLocation(50.0,-120.0))
   assertEquals("49.2",SettingsStore(home).entities.single().getProperty("latitude"))
  }
 }
 @Test fun overlappingSymbolsReturnEveryIdentityButOffsetLabelsRemainSpecific() {
  val a=AprsStation("N1CALL",0.0,0.0,'/','-',"",0);val b=a.copy(callsign="N1CALL-15")
  val labels=listOf(MapLabel(b,0.0,35.0))
  assertEquals(listOf("N1CALL","N1CALL-15"),hitMapStations(listOf(b,a),labels,400.0,300.0,0.0,0.0,8.0,800.0,600.0){80 to 20}.map {it.callsign})
  assertEquals(listOf("N1CALL-15"),hitMapStations(listOf(b,a),labels,400.0,335.0,0.0,0.0,8.0,800.0,600.0){80 to 20}.map {it.callsign})
 }
 @Test fun weatherIdentityChangeClearsOldTemperatureAndStaleLabelsExpire() {
  val home=Files.createTempDirectory("weather-identity")
  AppModel(home).use {model->
   model.settings.setProperty("callsign","N0CALL-1")
   val old=model.settings.getProperty("callsign");val now=System.currentTimeMillis()
   val wx=AprsWeather(old,now,20.0,null,null,null,70.0,null,null,null)
   model.archive.weather.value=mapOf(old to wx)
   val next=Properties().apply {putAll(model.settings);setProperty("weatherstation.callsign",old.substringBefore('-')+"-15")}
   assertTrue(model.savePreferences(next,model.entities));assertFalse(old in model.archive.weather.value)
   next.setProperty("tactical.label_weather","true")
   val s=AprsStation(old,0.0,0.0,'/','-',"",now)
   assertNotEquals(old,stationLabel(s,next,wx))
   assertEquals(old,stationLabel(s,next,wx.copy(time=now-31*60000)))
  }
 }
}
