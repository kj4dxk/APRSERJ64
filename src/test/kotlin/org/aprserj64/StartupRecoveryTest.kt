// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.nio.file.Files
import kotlin.test.*

class StartupRecoveryTest {
    @Test fun invalidSetupIsPreservedBeforeOpeningDatabaseAndCanBeRetried() {
        val home=Files.createTempDirectory("startup recovery ")
        PortableHome.prepare(home)
        val file=home.resolve("settings.toml")
        val invalid="[aprs\ncallsign = \"N1ABC-13\"\n".toByteArray()
        Files.write(file,invalid)
        val failure=assertFailsWith<IllegalArgumentException>{AppModel(home,true)}
        assertContains(startupFailureMessage(failure),"Retry")
        assertContentEquals(invalid,Files.readAllBytes(file))
        assertFalse(Files.exists(home.resolve("data/chats.sqlite")))
        Files.writeString(file,"[aprs]\nconnect_on_startup = false\n")
        AppModel(home,true).use {assertFalse(it.settings.getProperty("autoConnect").toBoolean())}
    }
    @Test fun encodingFailureIsActionableWithoutExposingExceptionText() {
        val home=Files.createTempDirectory("startup encoding ")
        PortableHome.prepare(home)
        val file=home.resolve("settings.toml");val invalid=byteArrayOf(0xc3.toByte(),0x28)
        Files.write(file,invalid)
        val failure=assertFailsWith<java.nio.charset.MalformedInputException>{AppModel(home,true)}
        assertContains(startupFailureMessage(failure),"UTF-8")
        assertContentEquals(invalid,Files.readAllBytes(file))
        assertEquals(startupFailureMessage(Exception("PRIVATE SETTING CONTENT")),startupFailureMessage(Exception("OTHER CONTENT")))
    }
}
