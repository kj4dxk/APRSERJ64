// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.util.Properties
import org.aprsfoundation.core.*

internal data class StationDistanceOrigin(val fix:AprsFix,val label:String)

internal fun stationDistanceOrigin(beacon:BeaconState,settings:Properties,mapCenter:()->AprsFix?):StationDistanceOrigin {
    fun saved(prefix:String)=AprsFix(settings.getProperty(prefix+"latitude").toDouble(),
        settings.getProperty(prefix+"longitude").toDouble(),0)
    if(settings.getProperty("position.source")=="fixed") {
        if(settings.getProperty("position.fixed_confirmed").toBoolean())
            return StationDistanceOrigin(saved("position."),"fixed position")
    } else if(beacon.source=="GPS") {
        beacon.position?.takeIf {it.current}?.fix?.let {
            return StationDistanceOrigin(AprsFix(it.latitude,it.longitude,0),"GPS")
        }
    }
    return mapCenter()?.let {StationDistanceOrigin(it,"map center")}
        ?: StationDistanceOrigin(saved(""),"receive-area center")
}

internal fun stationDistances(stations:List<AprsStation>,origin:AprsFix)=stations.associate {
    it.callsign to AdaptiveBeaconPolicy.distance(origin,AprsFix(it.latitude,it.longitude,0))
}

internal fun nearestStations(stations:List<AprsStation>,distances:Map<String,Double>)=
    stations.sortedWith(compareBy<AprsStation> {distances.getValue(it.callsign)}.thenBy {it.callsign})
