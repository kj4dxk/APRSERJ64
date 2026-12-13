// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class BrowserEntry(val path:Path,val directory:Boolean)
internal fun browserEntries(directory:Path,hidden:Boolean,extensions:Set<String>):List<BrowserEntry> = Files.list(directory).use {stream->
    stream.filter {hidden || !Files.isHidden(it)}.map {BrowserEntry(it,Files.isDirectory(it))}
        .filter {it.directory || extensions.isEmpty() || it.path.fileName.toString().substringAfterLast('.',"").lowercase() in extensions}
        .limit(500).toList().sortedWith(compareBy<BrowserEntry> {!it.directory}.thenBy {it.path.fileName.toString().lowercase()})
}

/** Inline chooser includes dot-directories such as .wine; selecting a file does not import it. */
@Composable internal fun InlineFileBrowser(extensions:Set<String>,initial:Path=Path.of(System.getProperty("user.home")),
    selected:(Path)->Unit,dismiss:()->Unit) {
    var directory by remember {mutableStateOf(initial.takeIf(Files::isDirectory) ?: initial.parent ?: Path.of(System.getProperty("user.home")))}
    var path by remember(directory) {mutableStateOf(directory.toString())}
    var hidden by remember {mutableStateOf(true)}
    var entries by remember {mutableStateOf(emptyList<BrowserEntry>())}
    var error by remember {mutableStateOf("")}
    LaunchedEffect(directory,hidden,extensions) {
        val result=withContext(Dispatchers.IO){runCatching {browserEntries(directory,hidden,extensions)}}
        entries=result.getOrDefault(emptyList());error=if(result.isFailure) "Cannot read this folder. Check its location and permissions." else ""
    }
    Surface(elevation=2.dp) {Column(Modifier.fillMaxWidth().padding(10.dp)) {
        HelpField("Folder or file path. Hidden folders are available.",path,{path=it},label={HelpText("Folder or file")},modifier=Modifier.fillMaxWidth(),singleLine=true,fill=true)
        Row {
            HelpTextButton("Open the entered folder or select its file",onClick={runCatching {
                val p=Path.of(path).toAbsolutePath().normalize()
                if(Files.isDirectory(p)) directory=p else {
                    require(Files.isRegularFile(p) && (extensions.isEmpty() || p.fileName.toString().substringAfterLast('.',"").lowercase() in extensions))
                    selected(p)
                }
            }.onFailure {error="Choose a folder or a supported file."}}) {HelpText("Open")}
            HelpTextButton("Go to the parent folder",onClick={directory.parent?.let {directory=it}},enabled=directory.parent!=null) {HelpText("Up")}
            HelpCheckbox("Include hidden files and folders, including .wine",hidden,{hidden=it});HelpText("Hidden files")
            HelpTextButton("Close file selection",onClick=dismiss) {HelpText("Cancel")}
        }
        if(error.isNotBlank()) HelpText(error,color=MaterialTheme.colors.error)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=240.dp)) {items(entries,key={it.path.toString()}) {entry->
            HelpTextButton(if(entry.directory) "Open folder" else "Choose file",onClick={if(entry.directory) directory=entry.path else selected(entry.path)},modifier=Modifier.fillMaxWidth(),fill=true) {
                HelpText((if(entry.directory) "[Folder] " else "")+entry.path.fileName.toString())
            }
        }}
    }}
}
