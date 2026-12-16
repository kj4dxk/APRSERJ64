// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import java.nio.file.*
import kotlinx.serialization.json.*
import org.aprsfoundation.core.*
import java.time.ZoneId

/** File bridge for hardware collectors. Input must be fresh; no stale sensor retransmission. */
object LocalSensors {
 fun read(home:Path,file:String,maxAgeSeconds:Int,now:Long):String {
  val path=home.resolve(file).toAbsolutePath().normalize()
  try {
   require(Files.isRegularFile(path) || !Files.exists(path)) {"Not a regular file"}
   require(Files.size(path)<=65536) {"Sensor file too large"}
   val modified=Files.getLastModifiedTime(path)
   require(now-modified.toMillis() in -5000..maxAgeSeconds*1000L) {
    "File modification timestamp is outside the freshness window: "+modified.toInstant()+" (maximum age "+maxAgeSeconds+"s, future allowance 5s)"
   }
   return Files.readString(path).trim()
  } catch(error: NoSuchFileException) {
   throw IllegalArgumentException("File missing: "+path,error)
  } catch(error: java.nio.charset.CharacterCodingException) {
   throw IllegalArgumentException("File is not valid UTF-8: "+path,error)
  } catch(error: java.io.IOException) {
   throw IllegalArgumentException("File unreadable: "+path+" ("+error.message+")",error)
  } catch(error: IllegalArgumentException) {
   throw IllegalArgumentException(path.toString()+" · "+error.message,error)
  }
 }
 fun telemetry(model:AppModel,now:Long):Map<String,Double> {
  val p=model.settings;val doc=Json.parseToJsonElement(read(model.directory,p.getProperty("telemetry.input_file"),p.getProperty("telemetry.input_age_seconds").toInt(),now)).jsonObject
  return doc.mapValues {(_,v)->v.jsonPrimitive.double.also {require(it.isFinite() && it in 0.0..255.0)}}
 }
 fun weatherInputLocation(model:AppModel):String {
  val settings=model.settings
  return if(settings.getProperty("weatherstation.source")=="port") "Port "+settings.getProperty("weatherstation.port")
  else runCatching {model.directory.resolve(settings.getProperty("weatherstation.file")).toAbsolutePath().normalize().toString()}
   .getOrElse {"Invalid path: "+settings.getProperty("weatherstation.file")}
 }
 private fun zone(model:AppModel) = if(model.settings.getProperty("weatherstation.wxnow_zone")=="utc") "UTC" else ZoneId.systemDefault().id
 fun checkWeatherInput(model:AppModel,now:Long):String {
  val sample=weatherSample(model,now)
  return "Weather input valid · "+model.settings.getProperty("weatherstation.report_type")+" report · observation "+java.time.Instant.ofEpochMilli(sample.time)+" · wxnow clock setting "+zone(model)
 }
 private fun weatherSample(model:AppModel,now:Long): AprsWeather = try { readWeatherSample(model,now) }
 catch(error: Exception) { throw IllegalArgumentException(weatherInputLocation(model)+" · "+(error.message ?: "Invalid weather input"),error) }
 private fun readWeatherSample(model:AppModel,now:Long):AprsWeather {
  val p=model.settings;val input=if(p.getProperty("weatherstation.source")=="port")"" else read(model.directory,p.getProperty("weatherstation.file"),p.getProperty("weatherstation.maximum_age_seconds").toInt(),now)
  return if(p.getProperty("weatherstation.source")=="port") {
   val sample=model.localWeather(p.getProperty("weatherstation.port"))?:error("Waiting for weather port")
   require(now-sample.time in 0..p.getProperty("weatherstation.maximum_age_seconds").toLong()*1000){"Weather port data is stale"};sample
  }else if(input.startsWith('{')) {
   val json=Json.parseToJsonElement(input).jsonObject
   fun n(key:String,min:Double,max:Double)=json[key]?.jsonPrimitive?.double?.also {require(it.isFinite() && it in min..max){"Invalid weather $key"}}
   AprsWeather(model.account.value,now,n("temperature_c",-90.0,80.0),n("wind_degrees",0.0,360.0)?.toInt(),n("wind_kph",0.0,500.0),n("gust_kph",0.0,500.0),n("humidity",0.0,100.0),n("pressure_hpa",100.0,1200.0),n("rain_hour_mm",0.0,253.0),n("rain_day_mm",0.0,253.0))
  }else (WxNow.decode(model.account.value,input,now,p.getProperty("weatherstation.maximum_age_seconds").toInt(),zone(model)) ?: UltimeterWeather.decode(model.account.value,input,now) ?: AprsObservations.weather(input,now))?:error("Expected SI weather JSON or an APRS weather packet")
 }
 fun weather(model:AppModel,now:Long):String {
  val weather=weatherSample(model,now)
  val p=model.settings
  val position=model.beaconState.value.position?.takeIf {it.current}?:error("Weather needs a current position")
  val name=if(p.getProperty("weatherstation.report_type")=="object")p.getProperty("weatherstation.object").also {require(it.isNotBlank()) {"Enter the remote weather object's name, or select station weather reports"}} else ""
  return weatherPacket(weatherStationCall(p,model.account.value),position,weather,name) {format->model.stationBeaconFormat(format.copy(messaging=p.getProperty("beacon.messaging","true").toBoolean()),now)}
 }
}

internal fun weatherPacket(call:String,position:BeaconPosition,weather:AprsWeather,name:String="",formatForActivity:(BeaconFormat)->BeaconFormat={it}):String {
 // Presence overlays used by ordinary position beacons must not change the standard WX symbol table.
 val format=formatForActivity(BeaconFormat(table='/',symbol='_',timestamp=BeaconTimestamp.DHM,compressed=false,courseSpeed=false,altitude=false)).copy(table='/',symbol='_')
 val fields=WxNow.weatherFields(weather)
 return if(name.isBlank())BeaconPackets.position(call,position,format,fields)
 else BeaconPackets.entity(call,name,false,true,position,format,fields)
}

internal fun weatherIdentity(settings:java.util.Properties):String {
 if(settings.getProperty("weatherstation.report_type")=="object") return settings.getProperty("weatherstation.object","").trim()
 return settings.getProperty("weatherstation.callsign","").ifBlank {settings.getProperty("callsign","")}.trim().uppercase()
}

internal fun weatherStationCall(settings:java.util.Properties,account:String):String {
 val call=settings.getProperty("weatherstation.callsign","").trim().uppercase().ifBlank {account}
 require(AprsProtocol.validCallsign(call) && call.substringBefore('-')==account.substringBefore('-')) {"Use your station callsign with an optional weather SSID"}
 return call
}
