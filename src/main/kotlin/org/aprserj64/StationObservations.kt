// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.aprsfoundation.core.*
import java.text.NumberFormat
import java.time.Instant
import java.util.Properties

internal data class StationObservation(val title:String,val time:Long,val rows:List<Pair<String,String>>)

/** Match the full identity, including SSID or object name; observations need no position. */
internal fun stationObservations(call:String,settings:Properties,weather:Map<String,AprsWeather>,
    telemetry:Map<String,List<TelemetrySample>>,definitions:Map<String,Map<String,TelemetryDefinition>>):List<StationObservation> = buildList {
    fun number(value:Double?)=value?.let {NumberFormat.getNumberInstance().apply {maximumFractionDigits=2}.format(it)} ?: "—"
    weather[call]?.takeIf {it.call==call}?.let {w->
        val units=WeatherDisplay.from(settings)
        add(StationObservation("Weather",w.time,listOf(
            "Temperature" to "${units.temperature(w.temperatureC)} ${units.temperatureUnit}",
            "Wind" to "${w.windDegrees?.let {"$it°"} ?: "—"} · ${units.wind(w.windKph)} ${units.windUnit}",
            "Gust" to "${units.wind(w.gustKph)} ${units.windUnit}",
            "Humidity" to "${number(w.humidity)}%",
            "Pressure" to "${units.pressure(w.pressureHpa)} ${units.pressureUnit}",
            "Rain · last hour" to "${units.rain(w.rainHourMm)} ${units.rainUnit}",
            "Rain · last 24 hours" to "${units.rain(w.rainDayMm)} ${units.rainUnit}",
            "Rain · since midnight" to "${units.rain(w.rainMidnightMm)} ${units.rainUnit}"
        )))
    }
    telemetry[call]?.asReversed()?.filter {it.call==call}?.maxByOrNull {it.time}?.let {sample->
        val defs=definitions[call].orEmpty().filterValues {it.call==call}
        val names=defs["PARM"]?.values.orEmpty();val units=defs["UNIT"]?.values.orEmpty()
        val rows=buildList {
            add("Sequence" to sample.sequence)
            (0..4).forEach {i->
                val label=names.getOrNull(i)?.takeIf {it.isNotBlank()} ?: "Analog ${i+1}"
                val unit=units.getOrNull(i).orEmpty()
                val value=AprsObservations.engineering(sample.analog.getOrNull(i),i,defs["EQNS"])
                add(label to (number(value)+if(unit.isBlank()) "" else " $unit"))
            }
            val sense=defs["BITS"]?.values?.firstOrNull()
            sample.bits?.take(8)?.forEachIndexed {i,bit->
                val label=names.getOrNull(i+5)?.takeIf {it.isNotBlank()} ?: "Digital ${i+1}"
                val active=sense?.getOrNull(i)?.takeIf {it in "01"}?.let {it==bit}
                add(label to when(active){true->"On (bit $bit)";false->"Off (bit $bit)";null->bit.toString()})
            }
        }
        add(StationObservation("Telemetry",sample.time,rows))
    }
}

@Composable internal fun StationObservationDetails(sections:List<StationObservation>) {
    sections.forEach {section->
        Divider(Modifier.padding(vertical=8.dp))
        HelpText(section.title,fontWeight=FontWeight.Bold,color=MaterialTheme.colors.primary)
        HelpText("Received ${Instant.ofEpochMilli(section.time)}")
        section.rows.forEach {(label,value)->
            Row(Modifier.fillMaxWidth().padding(vertical=3.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                HelpText(label,Modifier.weight(1f));HelpText(value,Modifier.weight(1f))
            }
        }
    }
}
