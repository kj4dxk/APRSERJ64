// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.nio.file.Files
import java.sql.DriverManager
import kotlin.test.*

class FullFeedStorageTest {
    @Test fun measuresCommittedPagesRegardlessOfWalCheckpoint() {
        val folder=Files.createTempDirectory("archive metrics # ")
        val path=folder.resolve("aprs-is-feed.sqlite")
        assertEquals(ArchiveSize(0,null),readArchiveSize(path))
        assertFalse(Files.exists(path))
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:$path").use { db ->
            db.createStatement().use { st ->
                st.execute("pragma journal_mode=WAL")
                st.execute("pragma wal_autocheckpoint=0")
                st.execute("create table frames(id integer primary key, raw blob)")
                val initial=readArchiveSize(path)
                st.execute("insert into frames(raw) values(zeroblob(200000))")
                val pending=readArchiveSize(path)
                assertTrue(assertNotNull(pending.committedBytes)>assertNotNull(initial.committedBytes))
                val expected=Files.list(folder).use { files->files.mapToLong(Files::size).sum() }
                assertEquals(expected,pending.diskBytes)
                st.execute("pragma wal_checkpoint(truncate)")
                assertEquals(pending.committedBytes,readArchiveSize(path).committedBytes)
            }
        }
    }

    @Test fun projectionsUseElapsedTimeAndRestartAfterGapsOrReplacement() {
        val growth=ArchiveGrowth()
        assertNull(growth.sample(0,100L))
        val rate=assertNotNull(growth.sample(5_000_000_000L,5100L))
        assertEquals(1000.0,rate)
        val expected=listOf(.0036,.0864,.6048,2.592,31.536)
        ArchivePeriod.entries.zip(expected).forEach {(period,gb)->assertEquals(gb,period.gigabytes(rate),1e-9)}
        assertNull(growth.sample(10_000_000_000L,50L))
        assertEquals(0.0,growth.sample(15_000_000_000L,50L))
        assertNull(growth.sample(80_000_000_000L,120L))
        assertNull(growth.sample(85_000_000_000L,null))
        assertNull(growth.sample(90_000_000_000L,200L))
    }
}
