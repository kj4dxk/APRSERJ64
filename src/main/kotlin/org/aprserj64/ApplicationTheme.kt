// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.Colors
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

internal fun useLightTheme(preference:String?,systemDark:Boolean)=org.aprserjui.useLightTheme(preference,systemDark)

@Composable
internal fun applicationColors(model: AppModel): Colors {
    val revision by model.settingsRevision.collectAsState()
    val choice = remember(revision) { model.settings.getProperty("display.theme") }
    return applicationColors(choice)
}

/** Also used before a profile can be loaded, so recovery follows the OS. */
@Composable
internal fun applicationColors(preference: String?): Colors {
    return org.aprserjui.desktopColors(preference,isSystemInDarkTheme())
}

@Composable internal fun ApplicationTheme(model:AppModel,content:@Composable ()->Unit) {
 androidx.compose.material.MaterialTheme(colors=applicationColors(model)){DesktopInterface(model){androidx.compose.runtime.CompositionLocalProvider(org.aprserjui.LocalHintDelayMillis provides 5000,content=content)}}
}
