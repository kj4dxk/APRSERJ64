// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.util.Properties
import org.aprsfoundation.core.AprsProtocol

/** Resolve an empty feed subscription from the saved receive region, never an RF route. */
internal object FeedConfiguration {
    fun effective(port: Properties, settings: Properties, call: String): Properties {
        if(port.getProperty("protocol")!="APRS-IS feed") return port
        return Properties().apply {
            putAll(port)
            if(getProperty("service_call","").isBlank() && AprsProtocol.validCallsign(call)) setProperty("service_call",call)
            if(getProperty("service_filter","").isBlank()) {
                setProperty("service_filter",AprsProtocol.rangeFilter(settings.getProperty("latitude").toDouble(),
                    settings.getProperty("longitude").toDouble(),settings.getProperty("radiusKm").toInt()))
            }
        }
    }
}
