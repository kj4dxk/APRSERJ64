// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.Headers
import java.io.IOException
import java.net.*
import java.net.http.*
import java.nio.file.*
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

data class Tile(val z:Int,val x:Int,val y:Int)
object TilePlan {
 fun region(south:Double,west:Double,north:Double,east:Double,minZoom:Int,maxZoom:Int,limit:Int):List<Tile> {
  require(east>=west)
  return tiles(bands(south,west,north,east,minZoom,maxZoom),limit)
 }
 internal fun bands(south:Double,west:Double,north:Double,east:Double,minZoom:Int,maxZoom:Int):List<TileBand> {
  require(listOf(south,west,north,east).all {it.isFinite()} && south in -85.05113..85.05113 && north in south..85.05113 && west in -180.0..180.0 && east in -180.0..180.0)
  require(minZoom in 0..18 && maxZoom in minZoom..18)
  val result=mutableListOf<TileBand>()
  for(z in minZoom..maxZoom) {
   val n=1 shl z
   fun x(lon:Double)=floor((lon+180)/360*n).toInt().coerceIn(0,n-1)
   fun y(lat:Double)=floor((1-asinh(tan(lat*PI/180))/PI)/2*n).toInt().coerceIn(0,n-1)
   val xa=x(west);val xb=x(east);val ya=y(north);val yb=y(south)
   if(west<=east) result.add(TileBand(z,xa..xb,ya..yb))
   else if(xa<=xb+1) result.add(TileBand(z,0 until n,ya..yb))
   else {result.add(TileBand(z,xa until n,ya..yb));result.add(TileBand(z,0..xb,ya..yb))}
  }
  return result
 }
 internal fun tiles(bands:List<TileBand>,limit:Int):List<Tile> {
  require(bands.sumOf {it.count}<=limit) {"Area exceeds $limit tiles; reduce its size or zoom range"}
  return buildList {for(b in bands) for(x in b.x) for(y in b.y) add(Tile(b.z,x,y))}
 }
}
internal data class TileBand(val z:Int,val x:IntRange,val y:IntRange){
 val count=(x.last-x.first+1L)*(y.last-y.first+1L)
}
class OfflineMaps(private val home:Path,private val scope:CoroutineScope,private val network:NetworkRoutes=NetworkRoutes(),
 private val setting:(String)->String):AutoCloseable {
 val status=MutableStateFlow("Choose an area to download")
 val running=MutableStateFlow(false)
 private var job:Job?=null
 private val pool=Executors.newFixedThreadPool(6) {r->Thread(r,"map-tiles").apply {isDaemon=true}}
 private val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
 private val onlineTemplates=java.util.concurrent.ConcurrentHashMap<String,String>()
 private val adaptiveTemplates=java.util.concurrent.ConcurrentHashMap<String,AdaptiveTileSource>()
 private val onlinePrefix=java.util.UUID.randomUUID().toString()
 private val adaptiveTiles=AdaptiveRasterTiles(home.resolve("cache"),
  { (setting("map.cache_megabytes").toLongOrNull() ?: 512) * 1024 * 1024 },::tileRequest,network::getTile,
  { source,tile -> path(source,tile).takeIf(Files::isRegularFile)?.let(Files::readAllBytes) })
 private fun path(url:String,t:Tile)=home.resolve("cache/offline/${tileSourceKey(url)}/${t.z}/${t.x}/${t.y}.tile")
 internal val previewSizes=MutableStateFlow("" to emptyMap<Int,Long>())
 @Synchronized private fun sample(source:String,tile:Tile,bytes:Int){
  if(source!=setting("map.tile_url")) return
  val (sampleSource,sizes)=previewSizes.value
  val previous=if(sampleSource==source) sizes else emptyMap()
  previewSizes.value=source to (previous+(tile.z to ((previous[tile.z]?.let {(it*7+bytes)/8}) ?: bytes.toLong())))
 }
 internal fun savedTileSizes(source:String):Map<Tile,Long>{
  val folder=home.resolve("cache/offline/${tileSourceKey(source)}")
  if(!Files.isDirectory(folder)) return emptyMap()
  return buildMap {Files.walk(folder,3).use {files->files.filter {it.fileName.toString().endsWith(".tile")}.forEach {file->
   val parts=folder.relativize(file)
   if(parts.nameCount==3){
    val z=parts.getName(0).toString().toIntOrNull()
    val x=parts.getName(1).toString().toIntOrNull()
    val y=parts.getName(2).toString().removeSuffix(".tile").toIntOrNull()
    if(z!=null && x!=null && y!=null) put(Tile(z,x,y),Files.size(file))
   }
  }}}
 }
 fun template()="http://127.0.0.1:${server.address.port}/${tileSourceKey(setting("map.tile_url"))}/{z}/{x}/{y}"
 internal fun onlineTemplate(source:String):String {
  val id=tileSourceKey(source)
  onlineTemplates[id]=source
  return "http://127.0.0.1:${server.address.port}/$onlinePrefix/$id/{z}/{x}/{y}"
 }
 internal fun adaptiveTemplate(variants:TileVariants,detailed:Boolean,offline:Boolean):AdaptiveTileSource {
  val id=java.util.UUID.randomUUID().toString()
  val url="http://127.0.0.1:${server.address.port}/$onlinePrefix/adaptive-$id/{z}/{x}/{y}"
  return AdaptiveTileSource(url,variants,detailed,offline).also {adaptiveTemplates["adaptive-$id"]=it}
 }
 internal fun removeAdaptiveTemplate(source:AdaptiveTileSource) {
  adaptiveTemplates.entries.removeIf {it.value===source}
 }
 internal fun tileRequest(template:String,t:Tile):HttpRequest {
  val url=template.replace("{z}",t.z.toString()).replace("{x}",t.x.toString()).replace("{y}",t.y.toString())
  return HttpRequest.newBuilder(URI(url)).timeout(java.time.Duration.ofSeconds(5))
   .header("User-Agent","APRSERJ64/${AppVersion.value} (+${setting("services.source_url")})").build()
 }
 private fun onlineTile(source:String,tile:Tile,headers:Headers):MapTile {
  val builder=HttpRequest.newBuilder(tileRequest(source,tile),{_,_->true})
  listOf("If-None-Match","If-Modified-Since").forEach {name->
   headers.getFirst(name)?.let {builder.header(name,it)}
  }
  return network.getTile(builder.build()).also {if(it.valid) sample(source,tile,it.bytes.size)}
 }
 init {
  server.executor=pool
  server.createContext("/") {exchange->try {
   val parts=exchange.requestURI.path.trim('/').split('/')
   if(parts.size==5 && parts[0]==onlinePrefix) {
    require(exchange.requestMethod=="GET")
    val tile=Tile(parts[2].toInt(),parts[3].toInt(),parts[4].toInt())
    require(tile.z in 0..24 && tile.x in 0 until (1 shl tile.z) && tile.y in 0 until (1 shl tile.z))
    val adaptive=adaptiveTemplates[parts[1]]
    if(adaptive!=null) {
     val raster=adaptiveTiles.get(adaptive,tile)
     if(raster==null) {
      exchange.sendResponseHeaders(if(adaptive.selection.offline) 404 else 503,-1)
     } else {
      exchange.responseHeaders.set("Cache-Control","max-age=2")
      exchange.responseHeaders.set("Expires",ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(2).format(DateTimeFormatter.RFC_1123_DATE_TIME))
      exchange.responseHeaders.set("ETag",raster.tag)
      if(exchange.requestHeaders.getFirst("If-None-Match")==raster.tag) exchange.sendResponseHeaders(304,-1)
      else {
       exchange.responseHeaders.set("Content-Type",raster.type)
       exchange.sendResponseHeaders(200,raster.bytes.size.toLong())
       exchange.responseBody.use {it.write(raster.bytes)}
      }
     }
     return@createContext
    }
    val source=onlineTemplates.getValue(parts[1])
    val response=onlineTile(source,tile,exchange.requestHeaders)
    response.headers.forEach { (name,value)->exchange.responseHeaders.set(name,value) }
    if(response.valid) {
     exchange.responseHeaders.set("Content-Type",response.type)
     exchange.sendResponseHeaders(200,response.bytes.size.toLong())
     exchange.responseBody.use {it.write(response.bytes)}
    } else exchange.sendResponseHeaders(if(response.status==200) 502 else response.status,-1)
    return@createContext
   }
   require(parts.size==4 && parts[0]==tileSourceKey(setting("map.tile_url")))
   val t=Tile(parts[1].toInt(),parts[2].toInt(),parts[3].toInt());require(t.z in 0..18 && t.x in 0 until (1 shl t.z) && t.y in 0 until (1 shl t.z))
   val file=path(setting("map.tile_url"),t)
   if(!Files.exists(file)) exchange.sendResponseHeaders(404,-1)
   else {val bytes=Files.readAllBytes(file);exchange.responseHeaders.set("Content-Type","image/png");exchange.sendResponseHeaders(200,bytes.size.toLong());exchange.responseBody.use {it.write(bytes)}}
  }catch(_:IOException){runCatching {exchange.sendResponseHeaders(502,-1)}}
   catch(_:Exception){runCatching {exchange.sendResponseHeaders(404,-1)}}finally{exchange.close()}}
  server.start()
 }
 fun download(tiles:List<Tile>) {
  download(tiles.size.toLong(),tiles.asSequence())
 }
 internal fun downloadArea(bands:List<TileBand>,latitude:Double,longitude:Double) {
  download(bands.sumOf {it.count},spiralTiles(bands,latitude,longitude))
 }
 private fun download(total:Long,tiles:Sequence<Tile>) {
  if(running.value)return
  val limits=OfflineDownloadLimits.forStation(setting)
  require(total<=limits.tiles)
  val url=setting("map.tile_url");val budget=limits.bytes
  running.value=true
  job=scope.launch(Dispatchers.IO) {try {
   val folder=home.resolve("cache/offline");Files.createDirectories(folder)
   var bytesOnDisk=if(budget==Long.MAX_VALUE) 0L else Files.walk(folder).use {stream->stream.filter {Files.isRegularFile(it)}.mapToLong {Files.size(it)}.sum()}
   var failed=0L
   var completed=0L
   for(t in tiles){
    ensureActive();val target=path(url,t)
    if(!Files.exists(target)) {
     try {
      val response=network.getTile(tileRequest(url,t))
      require(response.valid)
      val bytes=response.bytes
      check(bytesOnDisk+bytes.size<=budget) {"Storage budget reached"}
      Files.createDirectories(target.parent);val temp=Files.createTempFile(target.parent,"tile-",".tmp")
      try {Files.write(temp,bytes);Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING)}finally{Files.deleteIfExists(temp)}
      bytesOnDisk+=bytes.size
     }catch(cancelled:CancellationException){throw cancelled}catch(e:IllegalStateException){throw e}catch(e:java.nio.file.FileSystemException){throw e}catch(_:Exception){failed++}
     delay(150)
    }
    completed++
    status.value="$completed/$total tiles · $failed failed"
   }
   status.value="Download complete: ${total-failed}/$total available"
  }catch(_:CancellationException){status.value="Download cancelled; completed tiles kept"}
   catch(e:Exception){status.value=e.message ?: "Download failed"}
   finally{running.value=false}
  }
 }
 fun cancel(){job?.cancel()}
 override fun close(){cancel();server.stop(0);pool.shutdownNow();adaptiveTiles.close()}
}
