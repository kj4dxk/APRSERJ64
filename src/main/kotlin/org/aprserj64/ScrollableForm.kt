// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
@Composable internal fun ScrollableForm(modifier:Modifier,content:@Composable ColumnScope.()->Unit) =
 org.aprserjui.ScrollableForm(modifier,content)
