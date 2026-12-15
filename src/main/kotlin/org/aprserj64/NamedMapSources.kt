// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.net.URI
import java.nio.file.*
import java.util.Properties
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.*
import androidx.compose.runtime.*
import org.aprserjui.SidebarPanel
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.aprsfoundation.core.Tile

internal data class NamedMapSource(val name:String,val url:String,val attribution:String,val attributionUrl:String="") {
 fun encoded()="$name | $url | $attribution | $attributionUrl"
 companion object {
  fun parse(text:String):NamedMapSource {
   val parts=text.split('|',limit=4).map(String::trim)
   require(parts.size>=2 && parts[0].isNotBlank() && parts[0].length<=60){"Enter a name and tile URL"}
   val url=TileTemplates.normalize(parts[1]);val uri=URI(url.replace("{z}","0").replace("{x}","0").replace("{y}","0"))
   require(uri.scheme in listOf("http","https") && uri.host!=null && listOf("{z}","{x}","{y}").all {it in url}){"Tile URLs need {z}, {x}, {y} and http or https"}
   val credit=parts.getOrNull(3).orEmpty()
   if(credit.isNotBlank()){val link=URI(credit);require(link.scheme in listOf("http","https") && link.host!=null){"Attribution link must use http or https"}}
   return NamedMapSource(parts[0],url,parts.getOrNull(2).orEmpty().ifBlank {parts[0]},credit)
  }
 }
}
internal fun namedMapSources(p:Properties)=names(p.getProperty("display.custom_map_sources")).map(NamedMapSource::parse)
internal fun selectedMapSource(p:Properties,source:NamedMapSource)=Properties().apply {
 putAll(p);setProperty("map.tile_url",source.url);setProperty("map.source_name",source.name)
 setProperty("map.attribution",source.attribution);setProperty("map.online_enabled","true")
 val uri=URI(source.url.replace("{z}","0").replace("{x}","0").replace("{y}","0"))
 setProperty("map.attribution_url",source.attributionUrl.ifBlank {URI(uri.scheme,null,uri.host,uri.port,"/",null,null).toString()})
}

internal fun selectedBuiltinMapSource(p:Properties,label:String,key:String)=selectedMapSource(p,
 NamedMapSource(label,p.getProperty("map.$key"),ServicePreferences.defaultText("map.attribution"),ServicePreferences.defaultText("map.attribution_url"))).apply {
 setProperty("map.tile_size","256");setProperty("map.minimum_zoom","0")
 val maximum=if(key=="osm_preset_url") 19 else 18
 setProperty("map.maximum_zoom",maximum.toString())
 setProperty("map.initial_zoom",getProperty("map.initial_zoom").toDouble().coerceIn(0.0,maximum.toDouble()).toString())
 setProperty("map.overlay_enabled","false");setProperty("map.underlay_enabled","false")
}

/** Standard XYZ interchange is deliberately separate from native database caches and TMS Y numbering. */
internal fun exchangeXyz(cache:Path,folder:Path,export:Boolean,limit:Int,maximumBytes:Long=Long.MAX_VALUE):Int {
 require(Files.isDirectory(if(export)cache else folder)){"Source folder does not exist"}
 val input=if(export)cache else folder;val output=if(export)folder else cache
 require(!output.toAbsolutePath().normalize().startsWith(input.toAbsolutePath().normalize())){"Choose a separate destination folder"}
 var copied=0;var bytesCopied=0L
 Files.walk(input,3).use {files->files.filter(Files::isRegularFile).forEach {file->
  val rel=input.relativize(file);if(rel.nameCount!=3)return@forEach
  val z=rel.getName(0).toString().toIntOrNull()?:return@forEach
  val x=rel.getName(1).toString().toIntOrNull()?:return@forEach
  val y=rel.getName(2).toString().substringBeforeLast('.').toIntOrNull()?:return@forEach
  if(z !in 0..24 || x !in 0 until (1 shl z) || y !in 0 until (1 shl z))return@forEach
  if(!export && file.fileName.toString().substringAfterLast('.').lowercase() !in setOf("png","jpg","jpeg"))return@forEach
  require(copied<limit){"Tile limit reached; choose a smaller folder"}
  require(Files.size(file)<=5_000_000){"Tile is too large"}
  val prefix=Files.newInputStream(file).use {it.readNBytes(12)}
  val ext=when {prefix.size>=8 && prefix[0]==137.toByte() && prefix[1]==80.toByte()->"png"
   prefix.size>=2 && prefix[0]==255.toByte() && prefix[1]==216.toByte()->"jpg"
   else->return@forEach}
  val dest=output.resolve("$z/$x/$y.${if(export)ext else "tile"}")
  if(!Files.exists(dest)){require(bytesCopied+Files.size(file)<=maximumBytes){"Tile storage budget reached"};bytesCopied+=Files.size(file);Files.createDirectories(dest.parent);Files.copy(file,dest);copied++}
 }}
 return copied
}

internal class MapSourceDraft {
    val name=mutableStateOf("")
    val url=mutableStateOf("")
    val credit=mutableStateOf("")
    val creditUrl=mutableStateOf("")
    val folder=mutableStateOf("")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun MapSourceManager(model:AppModel,modifier:Modifier,draft:MapSourceDraft,dismiss:()->Unit) {
 val revision by model.settingsRevision.collectAsState();val scope=rememberCoroutineScope()
 val sources=remember(revision){namedMapSources(model.settings)}
 var name by draft.name
 var url by draft.url
 var credit by draft.credit
 var creditUrl by draft.creditUrl
 var folder by draft.folder
 var notice by remember {mutableStateOf("")};var busy by remember {mutableStateOf(false)}
 val cache=model.directory.resolve("cache/offline/"+tileSourceKey(model.settings.getProperty("map.tile_url")))
 SidebarPanel("Sources",modifier,onClose=dismiss) {
  ScrollableForm(Modifier.fillMaxWidth().weight(1f)) {
  HelpText("Current source: "+model.settings.getProperty("map.source_name"))
  FlowRow {for((label,key) in listOf("pdeffenb" to "project_preset_url","OpenStreetMap" to "osm_preset_url"))HelpTextButton("Select the saved $label preset",onClick={model.savePreferences(selectedBuiltinMapSource(model.settings,label,key),model.entities)}){HelpText(label)}}
  HelpText("Saved custom sources")
  sources.forEach {source->FlowRow {
   HelpTextButton("Use this source without replacing the other saved sources",onClick={model.savePreferences(selectedMapSource(model.settings,source),model.entities)}){HelpText(source.name)}
   HelpTextButton("Load this source into the editor",onClick={name=source.name;url=source.url;credit=source.attribution;creditUrl=source.attributionUrl}){HelpText("Edit")}
   HelpTextButton("Remove the saved source; currently displayed tiles remain selected",onClick={model.updateFeature("display.custom_map_sources",encodedNames(sources.filter {it!=source}.map {it.encoded()}))}){HelpText("Remove")}
  }}
  HelpField("A distinct source name",name,{name=it},label={HelpText("Name")},singleLine=true,fill=true)
  HelpField("XYZ URL with {z}, {x}, {y}; legacy percent placeholders are accepted",url,{url=it},label={HelpText("Tile URL")},singleLine=true,fill=true)
  HelpField("Provider attribution",credit,{credit=it},label={HelpText("Attribution")},singleLine=true,fill=true)
  HelpField("Provider attribution link; blank uses the tile server website",creditUrl,{creditUrl=it},label={HelpText("Attribution link")},singleLine=true,fill=true)
  HelpButton("Save or replace this named source",onClick={runCatching {
   val source=NamedMapSource.parse("$name | $url | $credit | $creditUrl")
   val next=sources.filter {!it.name.equals(source.name,true)}+source
   check(model.updateFeature("display.custom_map_sources",encodedNames(next.map {it.encoded()})))
  }.onSuccess {notice="Source saved"}.onFailure {notice=it.message?:"Check the source"}},enabled=!busy){HelpText("Save source")}
  HelpText("Tile cache: ${model.directory.resolve("cache")}")
  HelpText("Offline XYZ tiles for the selected source: $cache")
  HelpText("Import/export uses standard XYZ PNG/JPEG files. Select Offline maps to display imported tiles. Native SQLite and TMS caches need conversion first.")
  HelpTextButton("Open the cache folder",onClick={runCatching {Files.createDirectories(model.directory.resolve("cache"));java.awt.Desktop.getDesktop().open(model.directory.resolve("cache").toFile())}.onFailure {notice="Unable to open the cache folder"}}){HelpText("Open cache folder")}
  HelpField("Standard XYZ folder containing z/x/y.png, .jpg or .jpeg. Existing files are preserved.",folder,{folder=it},label={HelpText("XYZ exchange folder")},singleLine=true,fill=true)
  Row {for(export in listOf(false,true)) HelpTextButton("${if(export)"Export" else "Import"} standard XYZ tiles; native SQLite caches and TMS numbering are not imported",enabled=!busy && folder.isNotBlank(),onClick={busy=true;scope.launch {
   val result=withContext(Dispatchers.IO){runCatching {exchangeXyz(cache,Path.of(folder),export,model.settings.getProperty("offline.maximum_tiles").toInt(),model.settings.getProperty("offline.maximum_megabytes").toLong()*1024*1024)}}
   notice=result.fold({"$it tiles ${if(export)"exported" else "imported"}; existing files preserved"},{it.message?:"Tile exchange failed"});busy=false
  }}){HelpText(if(export)"Export XYZ" else "Import XYZ")}}
  if(notice.isNotBlank())HelpText(notice)
  }
 }
}
