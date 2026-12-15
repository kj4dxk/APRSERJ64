// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI

private val manuals=listOf("APRSERJ64 manual" to "manual_url","APRSIS32 manual" to "legacy_manual_url",
    "Original APRSISCE/32 wiki" to "legacy_wiki_url","Passcode instructions" to "passcode_help_url")
private val projectLinks=listOf("Source & license" to "source_url","Attributions and licenses" to "credits_url",
    "APRS Foundation" to "foundation_url","APRS Foundation GitHub" to "foundation_github_url",
    "Foundation APRSISCE/32 source" to "foundation_legacy_url","APRSIS32 GitHub" to "legacy_source_url")

@Composable internal fun AboutWindow(model:AppModel, checking:Boolean, updateContent:@Composable ()->Unit,
                                    checkUpdates:()->Unit, dismiss:()->Unit) {
    val bounds=remember {windowBounds(720,600)}
    val state=rememberDialogState(position=bounds.composePosition,width=bounds.width.dp,height=bounds.height.dp)
    DialogWindow(onCloseRequest=dismiss,state=state,title="About APRSERJ64 · "+AppVersion.value,icon=AppIcon.window,
        onPreviewKeyEvent={event->
            if(event.key==Key.Escape && event.type==KeyEventType.KeyDown){dismiss();true}else false
        }) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(horizontal=14.dp,vertical=8.dp)) {
                val ink=MaterialTheme.colors.onSurface
                CompositionLocalProvider(LocalScrollbarStyle provides LocalScrollbarStyle.current.copy(
                    thickness=10.dp,unhoverColor=ink.copy(alpha=.48f),hoverColor=ink.copy(alpha=.78f))) {
                    ScrollableForm(Modifier.fillMaxWidth().weight(1f)) {
                        HelpText("APRSERJ64 "+AppVersion.value,style=MaterialTheme.typography.h6)
                        updateContent()
                        HelpButton("Check GitHub for an application update",enabled=!checking,onClick=checkUpdates){HelpText("Check for updates")}
                        HelpText("Portable folder: "+model.directory+"\nSettings: "+model.directory.resolve("settings.toml"))
                        Row {
                            HelpTextButton("Open the folder containing settings.toml",onClick={runCatching {Desktop.getDesktop().open(model.directory.toFile())}.onFailure {model.error.value="Unable to open the settings folder: ${model.directory}"}}){HelpText("Open settings folder")}
                            HelpTextButton("Copy the settings file path",onClick={Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(model.directory.resolve("settings.toml").toString()),null)}){HelpText("Copy settings path")}
                        }
                        AboutLinks("Manuals and help",manuals,model)
                        AboutLinks("Project and license",projectLinks,model)
                        HelpText("Copyright 2026 APRSERJ64 contributors. AGPL-3.0. No warranty.")
                        HelpText("Inspired by Lynn Deffenbaugh KJ4ERJ's APRSISCE/32. APRS by Bob Bruninga WB4APR. Map data © OpenStreetMap contributors.")
                        HelpText("Contains GPLv3 shared components. Third-party license notices are included in the app folder.")
                    }
                }
                Divider()
                HelpTextButton(UiHelp.action("Close"),onClick=dismiss,modifier=Modifier.align(Alignment.End)){HelpText("Close")}
            }
        }
    }
}

@Composable private fun AboutLinks(heading:String, links:List<Pair<String,String>>, model:AppModel) {
    HelpText(heading,style=MaterialTheme.typography.subtitle1)
    links.forEach {(label,key)->
        val address=model.settings.getProperty("services.$key")
        val open={Desktop.getDesktop().browse(URI(address))}
        val copy={Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(address),null)}
        ContextMenuArea(items={listOf(ContextMenuItem("Open link",open),ContextMenuItem("Copy link address",copy))}) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val description:@Composable ()->Unit={
                    HelpText(label,style=MaterialTheme.typography.subtitle2)
                    HelpText(address,style=MaterialTheme.typography.caption)
                }
                val actions:@Composable ()->Unit={
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        HelpOutlinedButton("Visit $label",onClick=open){HelpText("Visit")}
                        HelpArea("Copy link address for $label") {
                            IconButton(onClick=copy){Icon(AppIcons.Copy,"Copy link address for $label",Modifier.size(20.dp))}
                        }
                    }
                }
                if(maxWidth<320.dp) {
                    Column {description();actions()}
                } else {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end=10.dp)){description()}
                        actions()
                    }
                }
            }
        }
    }
}
