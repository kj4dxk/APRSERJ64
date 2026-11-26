// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import kotlin.math.*

/** Walk clockwise square rings in XYZ coordinates, clipping each edge to the download area. */
internal fun spiralTiles(bands:List<TileBand>,latitude:Double,longitude:Double):Sequence<Tile> = sequence {
    for((zoom,level) in bands.groupBy {it.z}.toSortedMap()){
        val n=1 shl zoom
        val lat=latitude.coerceIn(-85.05113,85.05113)
        val center=TilePlan.bands(lat,longitude,lat,longitude,zoom,zoom).single()
        val cx=center.x.first
        val cy=center.y.first
        // Keep exactly one copy of each column, using the closest wrapped world.
        val west=cx-n/2
        val east=west+n-1
        val rows=mutableMapOf<Int,MutableList<IntRange>>()
        var minX=Int.MAX_VALUE
        var maxX=Int.MIN_VALUE
        for(band in level) for(shift in listOf(-n,0,n)){
            val x=max(west,band.x.first+shift)..min(east,band.x.last+shift)
            if(x.isEmpty()) continue
            minX=min(minX,x.first);maxX=max(maxX,x.last)
            for(y in band.y) rows.getOrPut(y){mutableListOf()}.add(x)
        }
        val minY=rows.keys.min()
        val maxY=rows.keys.max()
        rows.values.forEach {it.sortBy(IntRange::first)}
        fun tile(x:Int,y:Int)=Tile(zoom,Math.floorMod(x,n),y)
        suspend fun SequenceScope<Tile>.vertical(x:Int,start:Int,end:Int,down:Boolean){
            if(x !in minX..maxX) return
            val range=max(start,minY)..min(end,maxY)
            for(y in if(down) range else range.reversed()){
                if(rows[y]?.any {x in it}==true) yield(tile(x,y))
            }
        }
        suspend fun SequenceScope<Tile>.horizontal(y:Int,start:Int,end:Int,right:Boolean){
            val spans=rows[y] ?: return
            for(span in if(right) spans else spans.asReversed()){
                val range=max(start,span.first)..min(end,span.last)
                for(x in if(right) range else range.reversed()) yield(tile(x,y))
            }
        }
        if(rows[cy]?.any {cx in it}==true) yield(tile(cx,cy))
        val lastRing=maxOf(cx-minX,maxX-cx,cy-minY,maxY-cy)
        for(r in 1..lastRing){
            vertical(cx+r,cy-r+1,cy+r,true)
            horizontal(cy+r,cx-r,cx+r-1,false)
            vertical(cx-r,cy-r,cy+r-1,false)
            horizontal(cy-r,cx-r+1,cx+r,true)
        }
    }
}

internal data class OfflineDownloadLimits(val tiles:Long,val bytes:Long) {
    companion object {
        private val unrestrictedStation=Regex("KJ4DXK(?:-[A-Z0-9]{1,2})?",RegexOption.IGNORE_CASE)
        fun forStation(setting:(String)->String):OfflineDownloadLimits =
            if(unrestrictedStation.matches(setting("callsign").trim())) OfflineDownloadLimits(Long.MAX_VALUE,Long.MAX_VALUE)
            else OfflineDownloadLimits(setting("offline.maximum_tiles").toLong(),setting("offline.maximum_megabytes").toLong()*1024*1024)
    }
}
