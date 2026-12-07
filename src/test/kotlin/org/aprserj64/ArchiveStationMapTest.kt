// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.nio.file.Files
import java.sql.DriverManager
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class ArchiveStationMapTest {
    @Test fun radiusInput() {
        assertEquals(1609.344,archiveRadiusMeters("1",true))
        assertEquals(500.0,archiveRadiusMeters("0.5",false))
        assertEquals(Double.POSITIVE_INFINITY,archiveRadiusMeters(" ∞ ",true))
        for(invalid in listOf("","NaN","Infinity","0","-10","1e309"))
            assertNull(archiveRadiusMeters(invalid,true))
    }

    @Test fun newestPositionPerCallAndSmallerRadiusReplaceWorldSelection() = runBlocking {
        val path=Files.createTempDirectory("archive map").resolve("archive.sqlite")
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:$path").use { db ->
            db.createStatement().use {it.execute("create table frames(id integer primary key, received_ms integer,raw blob)")}
            fun put(time:Long,line:String) {
                db.prepareStatement("insert into frames(received_ms,raw) values(?,?)").use {
                    it.setLong(1,time);it.setBytes(2,line.toByteArray(Charsets.ISO_8859_1));it.executeUpdate()
                }
            }
            put(1,"MOVE>APRS:!0000.00N/17959.00E>")
            put(2,"MOVE>APRS:!4500.00N/04000.00E>")
            put(1,"MOVE>APRS:!0000.00N/17959.00E>")
            put(3,"GATE>APRS:}NEAR-1>APRS:!0000.00N/17959.00W>")
            put(4,"OBJTX>APRS:;MARKER   *070001z0000.00N/17959.00E>")
            put(5,"BAD>APRS:!9900.00N/00000.00E>")
            put(6,"OTHER>APRS:>status only")
            val index=FeedPositionIndex(path)
            assertEquals(setOf("MOVE","NEAR-1"),index.within(null,Double.POSITIVE_INFINITY).map {it.callsign}.toSet())
            val center=MapLocation(0.0,179.99)
            assertEquals("NEAR-1",index.within(center,5000.0).single().callsign)
            assertTrue(index.within(center,10.0).isEmpty())
            put(7,"NEW>APRS:!0000.00N/17959.40E>")
            assertEquals("NEW",index.within(center,10.0).single().callsign)
        }
    }
}
