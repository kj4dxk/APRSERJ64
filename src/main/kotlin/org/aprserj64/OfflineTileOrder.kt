// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64


internal data class OfflineDownloadLimits(val tiles:Long,val bytes:Long) {
    companion object {
        private val unrestrictedStation=Regex("KJ4DXK(?:-[A-Z0-9]{1,2})?",RegexOption.IGNORE_CASE)
        fun forStation(setting:(String)->String):OfflineDownloadLimits =
            if(unrestrictedStation.matches(setting("callsign").trim())) OfflineDownloadLimits(Long.MAX_VALUE,Long.MAX_VALUE)
            else OfflineDownloadLimits(setting("offline.maximum_tiles").toLong(),setting("offline.maximum_megabytes").toLong()*1024*1024)
    }
}
