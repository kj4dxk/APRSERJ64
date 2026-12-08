// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import androidx.compose.runtime.Composable
@Composable internal fun UpdateRibbon(status:String,busy:Boolean,available:String?=null,ready:Boolean=false,
 onInstall:()->Unit={},onRestart:()->Unit={},onCancel:(()->Unit)?=null,onDismiss:()->Unit) =
 org.aprserjui.UpdateRibbon(status,busy,available,ready,onInstall,onRestart,onCancel,onDismiss)
