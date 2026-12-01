package org.aprserj64
import org.aprsfoundation.core.TilePlan
import org.aprsfoundation.core.framedTiles
import org.aprsfoundation.core.radiusTiles

import kotlin.math.*
import kotlin.test.*

class OfflineAreaChooserTest {
    @Test fun regionalPresetCoversCircleAndExcludesCorners(){
        val lat=28.5
        val lon=-81.25
        val bands=radiusTiles(lat,lon,200.0,0,16)
        assertEquals((0..16).toList(),bands.map {it.z}.distinct())
        fun covered(y:Double,x:Double):Boolean {
            val tile=TilePlan.region(y,x,y,x,16,16,1).single()
            return bands.any {it.z==16 && tile.x in it.x && tile.y in it.y}
        }
        assertTrue(covered(lat,lon))
        assertTrue(covered(lat+2.8,lon))
        assertTrue(covered(lat,lon+3.2))
        assertFalse(covered(lat+2.8,lon+3.2))
        assertTrue(bands.sumOf {it.count}>1000000)
    }
    @Test fun wrappedLocalPresetCountsEachTileOnce(){
        val bands=radiusTiles(0.0,179.99,5.0,0,10)
        val tiles=TilePlan.tiles(bands,1000)
        assertEquals(tiles.toSet().size,tiles.size)
        assertEquals(1,tiles.count {it.z==0})
        assertTrue(tiles.any {it.z==10 && it.x==0})
        assertTrue(tiles.any {it.z==10 && it.x==1023})
        val saved=tiles.associateWith {1000L}
        assertEquals(DownloadEstimate(tiles.size.toLong(),tiles.size.toLong(),0),estimateDownload(bands,saved,emptyMap()))
    }
    @Test fun estimateUsesDepthAndExcludesDownloadedTiles(){
        val frame=framedTiles(0.0,0.0,8.0,500.0,350.0,9,10)
        val tiles=TilePlan.tiles(frame,1000)
        val estimates=mapOf(9 to 2000L,10 to 3000L)
        val first=tiles.first()
        assertEquals(tiles.drop(1).sumOf {estimates.getValue(it.z)},
            estimateDownload(frame,mapOf(first to estimates.getValue(first.z)),estimates).bytes)
        assertTrue(framedTiles(0.0,0.0,8.0,500.0,350.0,9,11).sumOf {it.count}>tiles.size)
    }
}
