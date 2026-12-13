package org.aprserj64

import java.util.Properties
import kotlin.test.*

class LinuxTesterFollowupTest {
    @Test fun portApplyKeepsLiveWindowChangesAndCanBeRepeatedWithoutChangingTabs() {
        val live=Properties().apply {setProperty("display.window_width","1000");setProperty("position.source","fixed")}
        val first=PortPreferences.defaults("NMEA").apply {setProperty("name","GPS")}
        var ports=listOf(first)
        var draft=PortWorkspaceDraft(live,ports,emptyList())
        live.setProperty("display.window_width","1200")
        draft.rename(draft.devices.single().id,"GPS receiver")
        val merged=draft.valuesForApply(live,ports,emptyList())
        assertEquals("1200",merged.getProperty("display.window_width"))
        live.clear();live.putAll(merged);ports=draft.portProperties()
        draft=PortWorkspaceDraft(live,ports,emptyList())
        draft.remove(draft.devices.single().id,pauseGps=true)
        assertNotNull(draft.valuesForApply(live,ports,emptyList()))
        assertTrue(draft.portProperties().isEmpty())
    }
    @Test fun editingOneSettingKeepsUnrelatedLiveChangesAndDetectsRealConflicts() {
        val baseline=mapOf("window" to "1000","port" to "A","keep" to "value")
        val edit=baseline+ ("port" to "B")
        assertEquals(mapOf("window" to "1200","port" to "B","keep" to "value"),mergePreferenceEdits(baseline,edit,baseline+("window" to "1200")))
        assertFailsWith<IllegalArgumentException>{mergePreferenceEdits(baseline,edit,baseline+("port" to "C"))}
    }
    @Test fun confirmedActiveGpsDeletionPausesBeaconsAndDoesNotDeleteAnotherPort() {
        val settings=Properties().apply {(BeaconPreferences.fields+PortPreferences.global).forEach {setProperty(it.key,it.default)}
            setProperty("position.source","port");setProperty("position.port_name","GPS two");setProperty("beacon.enabled","true")}
        fun port(name:String)=PortPreferences.defaults("NMEA").apply {setProperty("name",name);setProperty("enabled","false")}
        val radio=PortPreferences.defaults("KISS").apply {setProperty("name","MFJ");setProperty("enabled","false")}
        val draft=PortWorkspaceDraft(settings,listOf(port("GPS one"),port("GPS two"),radio),emptyList())
        draft.remove(draft.devices.first {it.name=="GPS one"}.id,pauseGps=true)
        assertEquals("port",draft.values["position.source"])
        draft.remove(draft.devices.first {it.name=="GPS two"}.id,pauseGps=true)
        assertEquals(listOf("MFJ"),draft.devices.map {it.name})
        assertEquals("fixed",draft.values["position.source"])
        assertEquals("false",draft.values["position.fixed_confirmed"])
        assertEquals("false",draft.values["beacon.enabled"])
        assertTrue(draft.issues().none {it.contains("Choose a GPS")})
        draft.undo();assertEquals("GPS two",draft.values["position.port_name"]);assertEquals("true",draft.values["beacon.enabled"])
    }
    @Test fun weatherSsidRetainsTheStationIdentityAndRejectsOtherCalls() {
        val values=Properties()
        assertEquals("N0CALL-1",weatherStationCall(values,"N0CALL-1"))
        values.setProperty("weatherstation.callsign","n0call-15")
        assertEquals("N0CALL-15",weatherStationCall(values,"N0CALL-1"))
        values.setProperty("weatherstation.callsign","OTHER-15")
        assertFailsWith<IllegalArgumentException>{weatherStationCall(values,"N0CALL-1")}
    }
    @Test fun settingsValidationAcceptsLowercaseWeatherSsid() {
        val values=Properties().apply {FeaturePreferences.fields.forEach {setProperty(it.key,it.default)};setProperty("callsign","N0CALL-1");setProperty("weatherstation.callsign","n0call-15")}
        AdvancedPreferences.validate(values)
    }
    @Test fun homePersistsIndependentLocationAndZoomWithoutChangingStationOrLastView() {
        val values=Properties().apply {setProperty("position.latitude","1.0");setProperty("position.longitude","2.0");setProperty("map.initial_zoom","12.0");setProperty("map.minimum_zoom","0");setProperty("map.maximum_zoom","18")}
        val home=LastMapView(45.0,-120.0,9.0)
        MapHome.save(values,home);LastMapView(30.0,-80.0,7.0).write(values)
        assertEquals(home,MapHome.view(values))
        assertEquals("1.0",values.getProperty("position.latitude"))
        assertEquals(7.0,LastMapView.saved(values)!!.zoom)
    }
}
