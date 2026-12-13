package org.aprserj64

import androidx.compose.ui.input.key.*

/** Window-level shortcuts also work when a canvas or mouse-only control has focus. */
internal class EscapeAction {
    var action:()->Boolean={false}
    fun handle(event:KeyEvent)=event.type==KeyEventType.KeyDown && event.key==Key.Escape && action()
}
