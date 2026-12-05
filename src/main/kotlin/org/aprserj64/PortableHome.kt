// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.nio.file.Files
import java.nio.file.Path

/** Everything belongs to the EXE's folder, even when a shortcut has another working directory. */
object PortableHome {
    fun resolve(): Path = Path.of(System.getenv("APRSERJ64_HOME")
        ?: System.getProperty("aprserj64.home") ?: System.getProperty("user.dir")).toAbsolutePath().normalize()
    fun prepare(root: Path) {
        listOf("data", "cache", "cache/tmp", "logs").forEach { Files.createDirectories(root.resolve(it)) }
    }
}

