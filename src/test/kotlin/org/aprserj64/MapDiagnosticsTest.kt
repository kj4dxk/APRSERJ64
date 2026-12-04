package org.aprserj64
import kotlin.test.*
class MapDiagnosticsTest {
    @Test fun repeatedTileErrorsAreBoundedButDifferentFailuresRemainVisible() {
        var time=0L;val gate=RepeatedMapLogs(60000){time}
        assertTrue(gate.accept("Failed to load tile 10/280/378=>10 source_123 HTTP 503"))
        assertFalse(gate.accept("Failed to load tile 10/281/378=>10 source_123 HTTP 503"))
        assertTrue(gate.accept("Failed to load tile 10/281/378=>10 source_123 HTTP 403"))
        time=60000
        assertTrue(gate.accept("Failed to load tile 10/280/378=>10 source_123 HTTP 503"))
    }
}
