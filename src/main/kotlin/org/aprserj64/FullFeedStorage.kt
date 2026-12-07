// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.sql.DriverManager
import java.sql.SQLException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal enum class ArchivePeriod(val label:String,val days:Double) {
    HOUR("Hour",1.0/24), DAY("Day",1.0), WEEK("Week",7.0), MONTH("Month",30.0), YEAR("Year",365.0);

    fun gigabytes(bytesPerSecond:Double) = bytesPerSecond * 86400 * days / 1_000_000_000
}

internal data class ArchiveSize(val diskBytes:Long,val committedBytes:Long?)

internal fun readArchiveSize(path:Path):ArchiveSize {
    fun fileSize(file:Path):Long = try { Files.size(file) } catch (_:NoSuchFileException) { 0L }
    val main=fileSize(path)
    val disk=main+fileSize(path.resolveSibling("${path.fileName}-wal"))+fileSize(path.resolveSibling("${path.fileName}-shm"))
    if (main==0L) return ArchiveSize(disk,null)
    // Page count reflects committed WAL frames. Checkpointing and recycling a WAL must not inflate the projected rate.
    val committed=try {
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${path.toUri().toASCIIString()}?mode=ro").use { db ->
            db.createStatement().use { st ->
                st.execute("PRAGMA busy_timeout=500")
                st.executeQuery("SELECT page_count * page_size FROM pragma_page_count(), pragma_page_size()").use { r ->
                    check(r.next())
                    r.getLong(1)
                }
            }
        }
    } catch (_:SQLException) { null }
    return ArchiveSize(disk,committed)
}

internal class ArchiveGrowth {
    private val samples=ArrayDeque<Pair<Long,Long>>()
    fun sample(timeNanos:Long,bytes:Long?):Double? {
        if (bytes==null) { samples.clear(); return null }
        val last=samples.lastOrNull()
        if (last!=null && (bytes<last.second || timeNanos<=last.first || timeNanos-last.first>60_000_000_000L)) samples.clear()
        samples.addLast(timeNanos to bytes)
        // Retain the sample straddling the one-minute boundary despite normal timer jitter.
        while(samples.size>1 && timeNanos-samples[1].first>=60_000_000_000L) samples.removeFirst()
        val (start,baseline)=samples.first()
        return if(timeNanos==start) null else (bytes-baseline)*1e9/(timeNanos-start)
    }
}

internal const val RECENT_FEED_SQL="SELECT id, datetime(received_ms / 1000, 'unixepoch') AS utc, source, hex(raw) AS packet_hex FROM packets ORDER BY id DESC LIMIT 10;"

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun FullFeedStorage(home:Path) {
    val path=remember(home) {home.resolve("aprs-is-feed.sqlite").toAbsolutePath()}
    var size by remember(path) {mutableStateOf<ArchiveSize?>(null)}
    var rate by remember(path) {mutableStateOf<Double?>(null)}
    var period by remember {mutableStateOf(ArchivePeriod.MONTH)}
    LaunchedEffect(path) {
        val growth=ArchiveGrowth()
        while(true) {
            size=withContext(Dispatchers.IO) {
                try {readArchiveSize(path)} catch (_:java.io.IOException) {null}
            }
            rate=growth.sample(System.nanoTime(),size?.committedBytes)
            delay(5000)
        }
    }
    val bytes=size?.diskBytes
    val diskText=when {
        bytes==null -> "Unavailable"
        bytes>=1_000_000_000 -> String.format(Locale.getDefault(),"%.3f GB",bytes/1e9)
        else -> String.format(Locale.getDefault(),"%.2f MB",bytes/1e6)
    }
    HelpText("Archive on disk · $diskText",help="Combined sizes of the database, write-ahead log and shared-memory files. Refreshed every five seconds.")
    val estimate=rate?.let { String.format(Locale.getDefault(),"%.3f GB/%s",period.gigabytes(it),period.label.lowercase()) }
        ?: if(bytes==0L) "Waiting for the archive" else if(size?.committedBytes==null) "Waiting for a readable archive" else "Measuring…"
    HelpText("Estimated growth · $estimate",help="Based on committed database growth over the last minute of observations. Month uses 30 days and year uses 365 days.")
    FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        for(option in ArchivePeriod.entries) {
            OutlinedButton(onClick={period=option},contentPadding=PaddingValues(horizontal=9.dp),
                colors=ButtonDefaults.outlinedButtonColors(backgroundColor=if(option==period) MaterialTheme.colors.primary.copy(alpha=.2f) else Color.Transparent)) {
                Text(option.label)
            }
        }
    }
    HelpText("Query the archive from this computer",style=MaterialTheme.typography.subtitle1)
    HelpText("Open the file below in a SQLite client in read-only mode. For the SQLite command line, run this command and then the query to see the ten latest packets. Times are UTC and packet bytes are shown in hexadecimal.")
    HelpText("sqlite3 -readonly \"$path\"",fontFamily=FontFamily.Monospace)
    HelpText(RECENT_FEED_SQL,fontFamily=FontFamily.Monospace)
}

@Composable internal fun ArchiveMapControls(model:AppModel,mapCenter:()->MapLocation?) {
    val archive=model.archiveMap
    val miles=model.settings.getProperty("display.units")=="imperial"
    val unit=if(miles) "mi" else "km"
    var radius by remember(archive,miles) {mutableStateOf(archive.lastRadius?.let {
        if(it.isInfinite()) "∞" else java.math.BigDecimal.valueOf(it/(if(miles) 1609.344 else 1000.0)).stripTrailingZeros().toPlainString()
    } ?: "100")}
    val meters=archiveRadiusMeters(radius,miles)
    val center=mapCenter()
    val status by archive.status.collectAsState()
    HelpText("Map archived stations",style=MaterialTheme.typography.subtitle1)
    HelpText("Show the latest recorded position for each callsign within the radius of the main map center.")
    HelpField("Use a positive distance, or choose Everything for an unlimited radius.",radius,{radius=it},
        label={HelpText("Radius ($unit)")},singleLine=true)
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        HelpOutlinedButton("Use an unlimited radius",onClick={radius="∞"}) {HelpText("Everything")}
        HelpButton("Replace the previous archive selection on the main map",onClick={meters?.let {archive.show(center,it)}},
            enabled=meters!=null && (meters.isInfinite() || center!=null)) {HelpText("Show on map")}
        HelpTextButton("Remove the archive selection from the main map",onClick=archive::clear) {HelpText("Clear")}
    }
    if(meters==null) HelpText("Enter a radius greater than zero.")
    else if(meters.isFinite() && center==null) HelpText("Waiting for the main map center.")
    if(status.isNotBlank()) HelpText(status)
}
