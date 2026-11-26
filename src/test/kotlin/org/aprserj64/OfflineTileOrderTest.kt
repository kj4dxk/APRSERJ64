// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import kotlin.test.*

class OfflineTileOrderTest {
    @Test fun centerThenClockwiseRings() {
        val order = spiralTiles(listOf(TileBand(3, 3..5, 3..5)), -20.0, 10.0)
        assertEquals(listOf(44,54,55,45,35,34,33,43,53), order.map { it.x*10+it.y }.toList())
    }

    @Test fun wrappedAreaVisitsEachTileOnceInZoomOrder() {
        val bands = TilePlan.bands(-62.0, 160.0, 62.0, -135.0, 0, 8)
        val tiles = spiralTiles(bands.reversed(), 0.0, 179.0).toList()
        assertEquals(TilePlan.tiles(bands,100000).toSet(), tiles.toSet())
        assertEquals(tiles.size, tiles.toSet().size)
        assertEquals(tiles.map { it.z }.sorted(), tiles.map { it.z })
    }

    @Test fun onlyMatchingStationGetsUnlimitedDownloads() {
        fun limits(call:String) = OfflineDownloadLimits.forStation {
            when(it) { "callsign" -> call; "offline.maximum_tiles" -> "50"; else -> "2" }
        }
        for(call in listOf("KJ4DXK", " kj4dxk-13 ")) assertEquals(OfflineDownloadLimits(Long.MAX_VALUE,Long.MAX_VALUE),limits(call))
        for(call in listOf("", "KJ4DXK2", "W1ABC-7")) assertEquals(OfflineDownloadLimits(50,2097152),limits(call))
    }
}
