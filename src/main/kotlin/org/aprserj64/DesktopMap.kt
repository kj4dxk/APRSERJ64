// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.awt.ComposeWindow

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.maplibre.compose.camera.CameraUpdate
import org.maplibre.compose.desktop.*
import org.maplibre.compose.map.*
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.util.MaplibreComposable
import org.maplibre.spatialk.geojson.Position
import kotlin.math.*

internal val SoftwareMap = compositionLocalOf { false }

@Composable internal fun DesktopMapHost(window: ComposeWindow, snapshots: Boolean = true, content: @Composable () -> Unit) {
    val software by produceState(snapshots, window, snapshots) {
        while (true) {
            // Snapshots avoid Vulkan/OpenGL external-memory interop, which is
            // unavailable with common Mesa/VM graphics drivers.
            value = snapshots || System.getenv("APRSERJ64_SOFTWARE_MAP") == "1" || window.renderApi.name.contains("SOFTWARE")
            delay(1000)
        }
    }
    CompositionLocalProvider(SoftwareMap provides software) {
        if (MapEngineAvailability.available) {
            ProvideMapPresentationHost(host=rememberAwtComposeMapPresentationHost(window), content=content)
        } else content()
    }
}

internal suspend fun MapState.moveDesktopCamera(software: Boolean, update: CameraUpdate) {
    if (software) setCameraPosition(cameraPosition.copy(center=update.center ?: cameraPosition.center,
        zoom=update.zoom ?: cameraPosition.zoom))
    else animateCamera(update)
}

internal fun offsetPosition(center: Position, zoom: Double, dx: Double, dy: Double): Position {
    val world = 512.0 * 2.0.pow(zoom)
    val longitude = ((center.longitude + dx / world * 360 + 180) % 360 + 360) % 360 - 180
    val mercator = asinh(tan(Math.toRadians(center.latitude.coerceIn(-85.05113,85.05113)))) - dy/world*2*PI
    return Position(longitude, Math.toDegrees(atan(sinh(mercator.coerceIn(-PI, PI)))))
}

@Composable internal fun SoftwareMapImage(
    state: MapState, style: BaseStyle, revision: Any?, minZoom: Double, maxZoom: Double,
    foreground: @Composable (org.maplibre.compose.camera.CameraPosition) -> Unit,
    tapped: (Position) -> Unit = {}, layers: @Composable @MaplibreComposable () -> Unit = {}
) {
    val currentLayers = rememberUpdatedState(layers)
    val snapshotter = remember(style) { DefaultMapRuntime.instance.createSnapshotter(style) { currentLayers.value() } }
    DisposableEffect(snapshotter) { onDispose { snapshotter.close() } }
    var frame by remember { mutableStateOf<Pair<ImageBitmap,org.maplibre.compose.camera.CameraPosition>?>(null) }
    var failure by remember { mutableStateOf("") }
    val density = LocalDensity.current
    val camera = state.cameraPosition
    val tap by rememberUpdatedState(tapped)
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().pointerInput(state) {
        detectDragGestures { change, delta ->
            change.consume()
            val c = state.cameraPosition
            state.setCameraPosition(c.copy(center=offsetPosition(c.center,c.zoom,-delta.x/density.density.toDouble(),-delta.y/density.density.toDouble())))
        }
    }.pointerInput(state) {
        detectTapGestures { p ->
            val c=state.cameraPosition
            tap(offsetPosition(c.center,c.zoom,(p.x-size.width/2.0)/density.density,(p.y-size.height/2.0)/density.density))
        }
    }.pointerInput(state,minZoom,maxZoom) {
        awaitPointerEventScope {
            while (true) {
                val event=awaitPointerEvent()
                if(event.type==PointerEventType.Scroll){
                    val change=event.changes.first()
                    val c=state.cameraPosition
                    val zoom=(c.zoom-change.scrollDelta.y).coerceIn(minZoom,maxZoom)
                        val center=cursorZoomCenter(c.center,c.zoom,zoom,(change.position.x-size.width/2)/density.density.toDouble(),(change.position.y-size.height/2)/density.density.toDouble())
                        state.setCameraPosition(c.copy(center=center,zoom=zoom))
                    change.consume()
                }
            }
        }
    }) {
        val extent = DpSize(maxWidth,maxHeight)
        LaunchedEffect(snapshotter,extent,camera,revision,density) {
            if(extent.width.value<=0 || extent.height.value<=0) return@LaunchedEffect
            delay(80)
            while (true) {
              try {
                val image=snapshotter.capture(extent) { cameraPosition=camera; this.density=density }
                frame=image to camera
                failure=""
                if(System.getProperty("aprserj64.probe")=="true") println("MAP_SOFTWARE_FRAME ${image.width}x${image.height}")
                break
              } catch (e: CancellationException) { throw e }
              catch (e: Exception) {
                failure=e.message ?: "Map image unavailable"
                if (frame?.second != camera) frame=null
                delay(30000)
              }
            }
        }
        val current=frame
        if(current!=null) Image(current.first,"Station map",Modifier.fillMaxSize())
        foreground(current?.second ?: camera)
        if(failure.isNotBlank()) HelpText(failure,Modifier.align(androidx.compose.ui.Alignment.BottomStart).padding(start=10.dp,bottom=72.dp))
    }
}

/** A camera-only state: MapLibre explicitly supports this without starting its native engine. */
@Composable internal fun rememberDesktopMapState(
    baseStyle: BaseStyle, initialCameraPosition: org.maplibre.compose.camera.CameraPosition,
    content: @Composable @MaplibreComposable () -> Unit = {}
): MapState {
    var result: MapState? = null
    CompositionLocalProvider(LocalInspectionMode provides !MapEngineAvailability.available) {
        result = rememberMapState(baseStyle=baseStyle, initialCameraPosition=initialCameraPosition, content=content)
    }
    return checkNotNull(result)
}

internal fun mapModeLabel(basic:Boolean)=if(basic) "Map: Basic" else "Map: Full"
internal fun mapModeHelp(basic:Boolean)="Switch to ${if(basic) "Full" else "Basic"} map. Both modes use your selected map source. Full also draws map layers; Basic is a lightweight fallback."

internal fun cursorZoomCenter(center:Position,oldZoom:Double,newZoom:Double,dx:Double,dy:Double):Position {
    val target=offsetPosition(center,oldZoom,dx,dy)
    return offsetPosition(target,newZoom,-dx,-dy)
}
