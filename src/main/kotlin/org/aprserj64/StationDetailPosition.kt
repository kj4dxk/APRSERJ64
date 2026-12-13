// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.util.Properties
import org.aprsfoundation.core.*

internal data class StationDetailPosition(val station: AprsStation, val description: String)
internal fun stationDetailPosition(call: String, account: String, stations: List<AprsStation>,
    settings: Properties, live: BeaconPosition?, now: Long): StationDetailPosition? {
    if(call==account && call.isNotBlank()) {
        val position=live?.takeIf {it.current} ?: if(settings.getProperty("position.source")=="fixed") runCatching {
            BeaconPosition(AprsFix(settings.getProperty("position.latitude").toDouble(),settings.getProperty("position.longitude").toDouble(),now),
                altitudeMeters=settings.getProperty("position.altitude_meters").toDouble())
        }.getOrNull() else null
        if(position!=null) return StationDetailPosition(AprsStation(call,position.fix.latitude,position.fix.longitude,
            settings.getProperty("beacon.symbol_table").first(),settings.getProperty("beacon.symbol").first(),"",now,
            position.course,position.speedKnots,position.altitudeMeters),
            if(settings.getProperty("position.source")=="fixed") "Configured station position" else "Current GPS position")
    }
    return stations.firstOrNull {it.callsign==call}?.let {StationDetailPosition(it,"Received position")}
}
