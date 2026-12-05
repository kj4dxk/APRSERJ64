// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable internal fun UpdateRibbon(status:String,busy:Boolean,available:String?=null,ready:Boolean=false,
 onInstall:()->Unit={},onRestart:()->Unit={},onCancel:(()->Unit)?=null,onDismiss:()->Unit) {
 if(status.isBlank() && available==null && !ready)return
 Column(Modifier.fillMaxWidth().background(MaterialTheme.colors.primary.copy(alpha=.10f)).padding(10.dp)) {
  HelpText(if(available!=null) "Version $available is available. Install it and restart?" else status)
  Row(verticalAlignment=Alignment.CenterVertically) {
   if(available!=null) {
    HelpButton("Download, verify and install this release, then restart with your saved settings",onClick=onInstall){HelpText("Install and restart")}
    HelpTextButton("Keep the current version",onClick={onCancel?.invoke()}){HelpText("Cancel")}
   } else if(ready) {
    HelpButton("Restart with the downloaded update and retain saved settings",onClick=onRestart){HelpText("Restart now")}
    HelpTextButton("Use the downloaded update next time the app starts",onClick=onDismiss){HelpText("Later")}
   } else if(busy && onCancel!=null) {
    HelpTextButton("Cancel this update",onClick=onCancel){HelpText("Cancel update")}
   } else if(!busy) HelpTextButton("Dismiss update information",onClick=onDismiss){HelpText("Dismiss")}
  }
 }
}
