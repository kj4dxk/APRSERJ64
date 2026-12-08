// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableSharedFlow
import org.aprsfoundation.core.AprsFix
import org.aprserjui.SidebarPanel
import java.time.Instant

internal class LocationSearchDraft {
 var input by mutableStateOf("")
 var reference by mutableStateOf<MapLocation?>(null)
}
@Composable internal fun LocationSearchPanel(model:AppModel,modifier:Modifier=Modifier,draft:LocationSearchDraft,
 mapCenter:()->MapLocation?,onGo:(MapLocation)->Unit,dismiss:()->Unit) {
 val result=remember(draft.input,draft.reference){CoordinateInput.parse(draft.input,draft.reference)}
 val requests=remember {MutableSharedFlow<Unit>(extraBufferCapacity=1)}
 SidebarPanel("Find a location",modifier,onClose=dismiss) {
  ScrollableForm(Modifier.fillMaxWidth().weight(1f)) {
   HelpField("Enter an address, coordinates, map link or Plus Code. This moves the map, not your beacon position.",draft.input,
    {draft.reference=mapCenter();draft.input=it},Modifier.fillMaxWidth().onPreviewKeyEvent {event->
     if(result.location!=null && event.type==KeyEventType.KeyUp && event.key in listOf(Key.Enter,Key.NumPadEnter)){onGo(result.location);true}else false
    }.submitPlaceOnEnter(requests,result.location==null && draft.input.isNotBlank()),
    label={HelpText("Location")},placeholder={HelpText("Address, coordinates, map link or Plus Code")},singleLine=true,fill=true)
   HelpButton("Center this map on the decoded location",enabled=result.location!=null,onClick={result.location?.let(onGo)}){HelpText("Go to location")}
   if(draft.input.isNotBlank()) {
    result.location?.let {HelpText("Decoded location: "+it.display())}
    if(result.explanation.isNotBlank())HelpText(result.explanation)
    if(result.error.isNotBlank())HelpText(result.error,color=MaterialTheme.colors.error)
    if(result.location==null) CompositionLocalProvider(LocalLocationModel provides model) {
     PlaceSearch(draft.input,requests){point->draft.input=point.latitude.toString()+", "+point.longitude}
    }
   }
  }
 }
}
@Composable internal fun TrackHistoryPanel(model:AppModel,call:String,modifier:Modifier=Modifier,dismiss:()->Unit) {
 val points by produceState(emptyList<AprsFix>(),model,call){value=model.archive.track(call)}
 val list=rememberLazyListState()
 SidebarPanel("$call track history",modifier,onClose=dismiss) {
  Box(Modifier.weight(1f).fillMaxWidth()) {
   LazyColumn(Modifier.fillMaxSize().padding(end=14.dp),state=list) {
    if(points.isEmpty())item {HelpText("No recorded positions")}
    items(points){fix->HelpText(Instant.ofEpochMilli(fix.timeMillis).toString()+" · "+fix.latitude+", "+fix.longitude,Modifier.padding(vertical=6.dp));Divider()}
   }
   VerticalScrollbar(rememberScrollbarAdapter(list),Modifier.align(Alignment.CenterEnd).fillMaxHeight())
  }
 }
}
@Composable internal fun MapDetailPanel(detail:Pair<String,String>,modifier:Modifier=Modifier,dismiss:()->Unit) {
 SidebarPanel(detail.first,modifier,onClose=dismiss) {ScrollableForm(Modifier.fillMaxWidth().weight(1f)){HelpText(detail.second)}}
}
