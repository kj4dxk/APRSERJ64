// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import kotlin.test.*
import java.util.Properties
import org.aprsfoundation.core.*

class StationObservationsTest {
    private fun settings(units:String="metric")=Properties().apply {setProperty("weather.units",units);setProperty("display.units","metric")}
    @Test fun positionlessWeatherDecodesForTheSelectedSsidWithUnitsAndMissingValues() {
        val packet="N0CALL-15>APRS:_12120900c090s010g020t068h00b10132r001p002P003"
        val w=assertNotNull(AprsObservations.weather(packet,1000))
        val sections=stationObservations("N0CALL-15",settings(),mapOf(w.call to w),emptyMap(),emptyMap())
        val section=sections.single();val rows=section.rows.toMap()
        assertEquals("Weather",section.title);assertEquals(1000L,section.time)
        assertEquals("20.0 °C",rows["Temperature"]);assertEquals("100%",rows["Humidity"])
        assertEquals("1013.2 hPa",rows["Pressure"])
        assertTrue(stationObservations("N0CALL",settings(),mapOf(w.call to w),emptyMap(),emptyMap()).isEmpty())
        val us=stationObservations(w.call,settings("us"),mapOf(w.call to w),emptyMap(),emptyMap()).single().rows.toMap()
        assertEquals("68.0 °F",us["Temperature"])
        val missing=w.copy(temperatureC=null,humidity=null)
        val blank=stationObservations(w.call,settings(),mapOf(w.call to missing),emptyMap(),emptyMap()).single().rows.toMap()
        assertEquals("— °C",blank["Temperature"]);assertEquals("—%",blank["Humidity"])
    }
    @Test fun latestTelemetryUsesChannelNamesEquationsUnitsAndDigitalSense() {
        val call="N0CALL-7"
        val old=assertNotNull(AprsObservations.telemetry("$call>APRS:T#001,010,020,030,040,050,10101010",1000))
        val fresh=old.copy(time=2000,sequence="002",analog=listOf(20.0,null,30.0,40.0,50.0))
        val defs=mapOf(
            "PARM" to TelemetryDefinition(call,"PARM",listOf("Battery","Temperature","","","","Door")),
            "UNIT" to TelemetryDefinition(call,"UNIT",listOf("V","C")),
            "EQNS" to TelemetryDefinition(call,"EQNS",listOf("0","0.5","1")+List(4){listOf("0","1","0")}.flatten()),
            "BITS" to TelemetryDefinition(call,"BITS",listOf("00101010"))
        )
        val section=stationObservations(call,settings(),emptyMap(),mapOf(call to listOf(fresh,old,fresh.copy(sequence="003"))),mapOf(call to defs)).single()
        val rows=section.rows.toMap()
        assertEquals(2000L,section.time);assertEquals("003",rows["Sequence"])
        assertEquals("11 V",rows["Battery"]);assertEquals("— C",rows["Temperature"])
        assertEquals("Off (bit 1)",rows["Door"])
        assertTrue(stationObservations("N0CALL-8",settings(),emptyMap(),mapOf(call to listOf(fresh)),mapOf(call to defs)).isEmpty())
    }
    @Test fun weatherAndTelemetryCanBeShownTogetherAndSelectionDoesNotReuseOtherData() {
        val call="N0CALL-7";val w=AprsWeather(call,1000,0.0,null,null,null,null,null,null,null)
        val t=TelemetrySample(call,2000,"MIC",listOf(1.0),null)
        val sections=stationObservations(call,settings(),mapOf(call to w),mapOf(call to listOf(t)),emptyMap())
        assertEquals(listOf("Weather","Telemetry"),sections.map {it.title})
        assertTrue(stationObservations("",settings(),mapOf(call to w),mapOf(call to listOf(t)),emptyMap()).isEmpty())
    }
}
