// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.nio.file.Path

/** Never display exception text or TOML excerpts: those can contain credentials. */
internal fun startupFailureMessage(error:Throwable):String {
    val causes=generateSequence(error) {it.cause}.take(10).toList()
    val fields=BeaconPreferences.fields+ServicePreferences.fields+PortPreferences.global+OperatingPreferences.fields+FeaturePreferences.fields
    val invalidField=fields.firstOrNull {field->causes.any {it.message?.startsWith(field.key+":")==true || it.message?.startsWith(field.key+" must ")==true}}
    return when {
        causes.any {it is java.nio.charset.CharacterCodingException} ->
            "settings.toml is not valid UTF-8. Save the file using UTF-8 encoding, then select Retry."
        causes.any {it is java.nio.file.AccessDeniedException} ->
            "The application cannot access its saved files. Check this folder's permissions, then select Retry."
        invalidField!=null -> "Check settings.toml field ${invalidField.key} (${invalidField.label}). Correct its type or selection, then select Retry."
        else -> "Unable to load the saved setup. Check settings.toml for invalid syntax or values, then select Retry."
    }
}

@Composable internal fun StartupRecovery(home:Path,error:Throwable,onRetry:()->Unit,onClose:()->Unit) {
    var folderError by remember {mutableStateOf(false)}
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colors.primary.copy(alpha=.10f)).padding(16.dp)) {
            HelpText("APRSERJ64",fontSize=22.sp)
            HelpText("Version ${AppVersion.value}")
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                HelpButton("Reload the saved setup in this window",onClick=onRetry){HelpText("Retry")}
                HelpTextButton("Open the folder containing settings.toml",onClick={
                    folderError=runCatching {java.awt.Desktop.getDesktop().open(home.toFile())}.isFailure
                }) {HelpText("Open settings folder")}
                HelpTextButton("Close APRSERJ64",onClick=onClose){HelpText("Close")}
            }
        }
        org.aprserjui.InformationRibbon(startupFailureMessage(error),tone=org.aprserjui.InformationTone.ERROR) {
            if(folderError)HelpText("Unable to open the folder. Its location is shown below.")
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            HelpText("Your settings and saved data have not been reset.",fontSize=20.sp)
            HelpText("Settings file: ${home.resolve("settings.toml")}")
            HelpText("Correct the file and select Retry. The application will continue in this same window when it can load your setup. No connection is started while this recovery view is displayed.")
        }
    }
}
