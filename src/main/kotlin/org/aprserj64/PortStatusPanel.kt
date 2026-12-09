package org.aprserj64

import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp

internal data class PortStatusPresentation(val toggle: String?, val rows: List<String>)

internal fun portStatusPresentation(ports: List<PortStatus>, expanded: Boolean, selectedGps: String, currentFix: Boolean): PortStatusPresentation {
    val multiple = ports.size > 1
    val toggle = if (!multiple) null else if (expanded) "Hide port details" else
        "Ports: ${ports.count { it.connected }}/${ports.size} connected · Show details"
    val rows = if (multiple && !expanded) emptyList() else ports.map { port ->
        buildString {
            append("${port.name}: ${port.detail}")
            if (port.gpsOnly) {
                if (port.connected && port.name == selectedGps) append(if (currentFix) " · Fix available" else " · Waiting for fix")
            } else {
                append(" · RX ${port.received} / TX ${port.transmitted}")
                if (port.dropped > 0) append(" / Dropped ${port.dropped}")
            }
        }
    }
    return PortStatusPresentation(toggle, rows)
}

@Composable internal fun PortStatusPanel(ports:List<PortStatus>,selectedGps:String,currentFix:Boolean) {
    var expanded by remember(ports.size > 1) { mutableStateOf(false) }
    val view = portStatusPresentation(ports,expanded,selectedGps,currentFix)
    view.toggle?.let { title -> HelpTextButton(UiHelp.action(title),onClick={expanded=!expanded}) { HelpText(title) } }
    view.rows.forEach { HelpText(it,fontSize=11.sp,color=Muted) }
}
