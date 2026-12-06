// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun messageTime(time:Long):String =
    messageTimeFormat.withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(time))

private val messageTimeFormat=DateTimeFormatter.ofPattern("MMM d HH:mm:ss")

@Composable internal fun MessageBubble(outgoing:Boolean,content:@Composable ColumnScope.()->Unit) {
    val color=if(MaterialTheme.colors.isLight) {
        if(outgoing) Color(0xFFD9F0E6) else Color(0xFFDEEAF4)
    } else {
        if(outgoing) Color(0xFF24473F) else Color(0xFF263740)
    }
    BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=if(outgoing) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max=maxWidth*0.92f).background(color,RoundedCornerShape(12.dp)).padding(10.dp),content=content)
    }
}
