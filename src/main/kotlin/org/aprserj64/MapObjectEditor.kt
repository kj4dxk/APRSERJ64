// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.util.Properties
import org.aprsfoundation.core.AprsStation
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.aprserjui.SidebarPanel

internal fun newMapObject(location:MapLocation?=null)=Properties().apply {
    BeaconPreferences.entityFields.forEach {setProperty(it.key,it.default)}
    setProperty("enabled","false")
    setProperty("latitude",(location?.latitude?:0.0).toString())
    setProperty("longitude",(location?.longitude?:0.0).toString())
    setProperty("location_set",(location!=null).toString())
}

internal class MapObjectDraft(val original:Properties?,location:MapLocation?=null) {
    val baseline=original?.entriesMap()
    val values=mutableStateMapOf<String,String>().apply {putAll((original?:newMapObject(location)).entriesMap())}
    var choosing by mutableStateOf(location==null && original==null)
    var error by mutableStateOf("")
    var locationRevision by mutableStateOf(0)
    fun point()=if(values["location_set"]=="false")null else runCatching {MapLocation(values.getValue("latitude").toDouble(),values.getValue("longitude").toDouble())}.getOrNull()
    fun place(p:MapLocation,refresh:Boolean=true){values["latitude"]=p.latitude.toString();values["longitude"]=p.longitude.toString();values["location_set"]="true";if(refresh)locationRevision++}
    fun properties()=Properties().apply {putAll(this@MapObjectDraft.values)}
    fun preview():AprsStation?=point()?.let {AprsStation(values["name"].orEmpty().ifBlank {"New object"},it.latitude,it.longitude,values["symbol_table"]?.singleOrNull()?:'/',values["symbol"]?.singleOrNull()?:'-',values["comment"].orEmpty(),System.currentTimeMillis())}
    fun save(model:AppModel):Boolean {
        val current=model.entities
        val index=original?.let {o->current.indexOfFirst {it.getProperty("name")==o.getProperty("name")}}
        if(original!=null && (index==null || index<0 || current[index].entriesMap()!=baseline)) {error="This object changed in Settings. Cancel and reopen it.";return false}
        if(point()==null){error="Choose an object location first.";return false}
        val next=current.toMutableList()
        if(index!=null) next[index]=properties() else next.add(properties())
        return try {BeaconConfiguration(model.settings,next);model.savePreferences(Properties().apply {putAll(model.settings)},next).also {if(!it)error=model.error.value}}
        catch(e:Exception){error=e.message?:"Check the object settings.";false}
    }
}

@Composable internal fun MapObjectEditor(draft:MapObjectDraft,modifier:Modifier,save:()->Unit,cancel:()->Unit) {
    SidebarPanel(if(draft.original==null)"Create object" else "Move object",modifier,onClose=cancel) {
        ScrollableForm(Modifier.weight(1f).fillMaxWidth()) {
            HelpText("Choose a position on the map or drag the object symbol. Changes apply only after Save.")
            HelpField("Object name (3–9 characters)",draft.values["name"].orEmpty(),{draft.values["name"]=it},label={HelpText("Object name")},singleLine=true)
            key(draft.locationRevision) {LocationField("Object location",draft.point()?.latitude?.toString().orEmpty(),draft.point()?.longitude?.toString().orEmpty(),allowUnset=true) {a,b->
                val point=runCatching {MapLocation(a.toDouble(),b.toDouble())}.getOrNull()
                if(point==null)draft.values["location_set"]="false" else draft.place(point,false)
            }}
            HelpTextButton("Select the next map click as this object's location",onClick={draft.choosing=true}){HelpText(if(draft.choosing)"Click a location on the map…" else "Choose from map")}
            HelpField("Object comment",draft.values["comment"].orEmpty(),{draft.values["comment"]=it},label={HelpText("Comment")})
            Row {HelpCheckbox("Enable this object's configured APRS outputs after Save",draft.values["enabled"]=="true",{draft.values["enabled"]=it.toString()});HelpText("Enable object")}
            HelpText("New objects start disabled. Configure symbol, routing and timing under Settings → Objects.")
            if(draft.error.isNotEmpty())HelpText(draft.error,color=MaterialTheme.colors.error)
        }
        Row {
            HelpTextButton("Discard this draft without changing settings or transmitting it",onClick=cancel){HelpText("Cancel")}
            Spacer(Modifier.weight(1f))
            HelpButton("Save this object and its chosen location",enabled=draft.point()!=null,onClick=save){HelpText("Save")}
        }
    }
}
