// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.nio.file.*
import kotlinx.serialization.json.*
import org.tomlj.Toml
import org.tomlj.TomlParseResult

/** Convert only known legacy representations; never guess invalid values or discard extensions. */
internal class SettingsCompatibility private constructor(val document:TomlParseResult?,val original:ByteArray?) {
    private var backedUp=false
    fun backup(path:Path) {
        if(original==null || backedUp)return
        val backup=Files.createTempFile(path.parent,"settings-before-conversion-",".toml")
        Files.write(backup,original);backedUp=true
    }
    companion object {
        fun read(path:Path):SettingsCompatibility {
            if(!Files.exists(path))return SettingsCompatibility(null,null)
            val bytes=Files.readAllBytes(path)
            val utf16=bytes.size>=2 && (bytes[0]==0xff.toByte() && bytes[1]==0xfe.toByte() || bytes[0]==0xfe.toByte() && bytes[1]==0xff.toByte())
            val text=(if(utf16)Files.readString(path,Charsets.UTF_16) else Files.readString(path)).removePrefix("\uFEFF")
            val parsed=Toml.parse(text)
            require(!parsed.hasErrors()) {"Invalid settings.toml; check TOML syntax."}
            val root=mutableTree(SettingsInterchange.tree(parsed)) as MutableMap<String,Any>
            var changed=!bytes.contentEquals(text.toByteArray(Charsets.UTF_8))
            // A nonempty legacy weather name explicitly selected an object; retain that intent.
            (root["weatherstation"] as? MutableMap<String,Any>)?.let {weather->
                if(weather["report_type"]==null && (weather["object"] as? String)?.isNotBlank()==true){weather["report_type"]="object";changed=true}
            }
            fun normalize(table:MutableMap<String,Any>,fields:List<BeaconField>) {
                for(field in fields) {
                    val keys=field.key.split('.')
                    var parent:MutableMap<String,Any> = table
                    var found=true
                    for(key in keys.dropLast(1)) {
                        val nested=parent[key] as? MutableMap<String,Any>
                        if(nested==null){found=false;break};parent=nested
                    }
                    if(!found)continue
                    val key=keys.last();val old=parent[key]?:continue
                    val converted:Any?=when(field.kind) {
                        SettingKind.BOOLEAN -> when(old) {is String->old.lowercase().toBooleanStrictOrNull();is Long->when(old){0L->false;1L->true;else->null};else->null}
                        SettingKind.INTEGER -> when(old) {is String->old.toLongOrNull();is Double->old.takeIf {it.isFinite() && it==it.toLong().toDouble()}?.toLong();else->null}
                        SettingKind.DECIMAL -> (old as? String)?.toDoubleOrNull()?.takeIf {it.isFinite()}
                        SettingKind.TEXT -> if(old is Number)old.toString() else null
                        SettingKind.STRINGS -> if(old is String)runCatching {Json.parseToJsonElement(old).jsonArray.map {require(it is JsonPrimitive && it.isString);it.content}}.getOrNull() else null
                    }
                    var result=converted
                    if(old is String && old !in field.choices && field.choices.isNotEmpty())
                        field.choices.singleOrNull {it.equals(old,ignoreCase=true)}?.let {result=it}
                    if(result!=null && result!=old){parent[key]=result;changed=true}
                }
            }
            val top=BeaconPreferences.fields+ServicePreferences.fields+PortPreferences.global+OperatingPreferences.fields+FeaturePreferences.fields+listOf(
                BeaconField("aprs.passcode","",""),BeaconField("aprs.port","","14580",SettingKind.INTEGER),
                BeaconField("aprs.radius_km","","100",SettingKind.INTEGER),BeaconField("aprs.connect_on_startup","","true",SettingKind.BOOLEAN),
                BeaconField("map.latitude","","0",SettingKind.DECIMAL),BeaconField("map.longitude","","0",SettingKind.DECIMAL))
            normalize(root,top)
            for(name in listOf("ports","port_presets","objects"))for(entry in (root[name] as? List<*>)?:emptyList<Any>()) {
                @Suppress("UNCHECKED_CAST") val table=entry as? MutableMap<String,Any>?:continue
                normalize(table,if(name=="objects")BeaconPreferences.entityFields else PortPreferences.fields)
            }
            @Suppress("UNCHECKED_CAST") val desktop=root["desktop"] as? MutableMap<String,Any>
            val legacy=(desktop?.get("schema_version") as? Long ?: 0L)<1L
            if(legacy){root.getOrPut("desktop"){linkedMapOf<String,Any>()}.let {(it as MutableMap<String,Any>)["schema_version"]=1L}}
            return SettingsCompatibility(if(changed || legacy)Toml.parse(SettingsInterchange.serialize(root)) else parsed,if(changed || legacy)bytes else null)
        }
        private fun mutableTree(value:Any):Any=when(value) {
            is Map<*,*>->value.entries.associateTo(linkedMapOf<String,Any>()){it.key.toString() to mutableTree(checkNotNull(it.value))}
            is List<*>->value.map {mutableTree(checkNotNull(it))}
            else->value
        }
    }
}
