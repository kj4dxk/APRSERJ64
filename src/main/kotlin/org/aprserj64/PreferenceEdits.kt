package org.aprserj64

/** Merge only the edited keys; background layout changes must not invalidate an editor. */
internal fun mergePreferenceEdits(baseline:Map<String,String>, edited:Map<String,String>, live:Map<String,String>):Map<String,String> {
    val result=live.toMutableMap()
    (baseline.keys+edited.keys).filter {baseline[it]!=edited[it]}.forEach {key->
        require(live[key]==baseline[key] || live[key]==edited[key]) {"This setting changed elsewhere: $key. Reload saved settings before applying."}
        if(key in edited) result[key]=edited.getValue(key) else result.remove(key)
    }
    return result
}
