package org.aprserj64

import org.maplibre.compose.logging.*
import org.maplibre.compose.util.DelicateMaplibreComposeApi

internal class RepeatedMapLogs(private val intervalMillis:Long,private val now:()->Long=System::currentTimeMillis) {
    private val last=linkedMapOf<String,Long>()
    @Synchronized fun accept(message:String):Boolean {
        val key=message.replace(Regex("\\b\\d+/\\d+/\\d+(?:=>\\d+)?"),"tile")
            .replace(Regex("_source_\\d+"),"_source")
        val time=now();val previous=last[key]
        if(previous!=null && time-previous in 0 until intervalMillis)return false
        last.remove(key);last[key]=time
        while(last.size>256)last.remove(last.keys.first())
        return true
    }
}

@OptIn(DelicateMaplibreComposeApi::class)
internal fun configureMapDiagnostics(repeatSeconds:Long,probe:Boolean) {
    val gate=RepeatedMapLogs(repeatSeconds*1000)
    MapLogging.logger=object:MapLogger {
        override val minLevel=if(probe)MapLogLevel.Debug else MapLogLevel.Warning
        override fun log(record:MapLogRecord) {
            if(probe || gate.accept("${record.level}:${record.category}:${record.message}"))
                MapLogging.platformLogger.log(record)
        }
    }
}
