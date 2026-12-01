// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import kotlin.test.*

class OfflineTileOrderTest {
    @Test fun onlyMatchingStationGetsUnlimitedDownloads() {
        fun limits(call:String) = OfflineDownloadLimits.forStation {
            when(it) { "callsign" -> call; "offline.maximum_tiles" -> "50"; else -> "2" }
        }
        for(call in listOf("KJ4DXK", " kj4dxk-13 ")) assertEquals(OfflineDownloadLimits(Long.MAX_VALUE,Long.MAX_VALUE),limits(call))
        for(call in listOf("", "KJ4DXK2", "W1ABC-7")) assertEquals(OfflineDownloadLimits(50,2097152),limits(call))
    }
}
