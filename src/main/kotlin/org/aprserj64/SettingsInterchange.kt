// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import kotlinx.serialization.json.JsonPrimitive
import org.tomlj.Toml
import org.tomlj.TomlArray
import org.tomlj.TomlTable

/** Retain extensions from a sibling/newer desktop without reviving deleted known entries. */
internal object SettingsInterchange {
    private val ownedLists=setOf(listOf("ports"),listOf("objects"),listOf("port_presets"),listOf("aprs","servers"))
    internal fun tree(value: Any): Any = when(value) {
        is TomlTable -> value.keySet().associateWith { tree(checkNotNull(value.get(listOf(it)))) }
        is TomlArray -> (0 until value.size()).map {tree(value.get(it))}
        else -> value
    }
    private fun merge(old: Any?, fresh: Any, path: List<String>): Any {
        if(old is Map<*,*> && fresh is Map<*,*>) {
            val result=linkedMapOf<String,Any>()
            old.forEach { (key,value) ->
                val child=path+key.toString()
                if(child !in ownedLists && child!=listOf("map","compatibility_mode")) result[key.toString()]=checkNotNull(value)
            }
            fresh.forEach { (key,value) ->
                val name=key.toString()
                result[name]=merge(old[name],checkNotNull(value),path+name)
            }
            return result
        }
        if(path in ownedLists && old is List<*> && fresh is List<*>) {
            return fresh.map { entry ->
                val name=(entry as? Map<*,*>)?.get("name")
                val previous=if(name==null) null else old.firstOrNull {(it as? Map<*,*>)?.get("name")==name}
                merge(previous,checkNotNull(entry),path+"[]")
            }
        }
        return fresh
    }
    private fun quoted(value: String)=JsonPrimitive(value).toString()
    private fun key(path: List<String>)=path.joinToString(".") {quoted(it)}
    private fun literal(value: Any): String = when(value) {
        is String -> quoted(value)
        is Double -> when {value.isNaN()->"nan"; value==Double.POSITIVE_INFINITY->"inf"; value==Double.NEGATIVE_INFINITY->"-inf"; else->value.toString()}
        is java.time.LocalTime -> java.time.format.DateTimeFormatter.ISO_LOCAL_TIME.format(value)
        is java.time.LocalDateTime -> java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(value)
        is java.time.OffsetDateTime -> java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(value)
        is List<*> -> value.joinToString(", ","[","]") {literal(checkNotNull(it))}
        is Map<*,*> -> value.entries.joinToString(", ","{","}") {quoted(it.key.toString())+" = "+literal(checkNotNull(it.value))}
        else -> value.toString() // Boolean, integer and TOML date/time types.
    }
    fun preserve(original: TomlTable?, generated: String): String {
        val parsed=Toml.parse(generated)
        check(!parsed.hasErrors()) {"Cannot serialize desktop settings."}
        val merged=merge(original?.let(::tree),tree(parsed),emptyList()) as Map<*,*>
        return serialize(merged)
    }
    internal fun serialize(merged:Map<*,*>):String = buildString {
            append("# APRSERJ desktop portable settings\n")
            fun table(entries: Map<*,*>, path: List<String>) {
                entries.filterValues {it !is Map<*,*> && !(it is List<*> && it.isNotEmpty() && it.all {item->item is Map<*,*>})}.forEach {(name,value)->
                    append(quoted(name.toString())).append(" = ").append(literal(checkNotNull(value))).append('\n')
                }
                entries.forEach {(name,value)->
                    val child=path+name.toString()
                    if(value is Map<*,*>) {
                        append("\n[").append(key(child)).append("]\n");table(value,child)
                    } else if(value is List<*> && value.isNotEmpty() && value.all {it is Map<*,*>}) {
                        value.forEach {item->append("\n[[").append(key(child)).append("]]\n");table(item as Map<*,*>,child)}
                    }
                }
            }
            table(merged,emptyList())
        }.also { check(!Toml.parse(it).hasErrors()) {"Cannot serialize portable settings extensions."} }
}
