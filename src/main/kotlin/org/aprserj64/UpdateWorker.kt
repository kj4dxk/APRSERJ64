package org.aprserj64

import java.nio.file.Files
import java.nio.file.Path

internal class UpdateWorker(val process:Process,val restart:Path) {
    private val stage get()=restart.parent
    fun confirmation():String?=if(Files.exists(stage.resolve("decision"))) null else read("confirm")?.takeIf {it.matches(Regex("\\d{4}\\.\\d{2}\\.\\d{2}\\.\\d{4}"))}
    fun requestRestart() {
        check(process.isAlive && Files.exists(restart) && !Files.exists(stage.resolve("cancel")))
        Files.writeString(stage.resolve("activate"),"yes")
    }
    fun approve() {Files.writeString(stage.resolve("decision"),"yes")}
    fun cancel() {Files.writeString(stage.resolve("cancel"),"cancel");Files.writeString(stage.resolve("decision"),"no")}
    fun read(name:String):String?=runCatching {Files.readString(stage.resolve(name)).trim().take(4000)}.getOrNull()
    fun clean() {
        if(process.isAlive || Files.exists(stage.resolve("previous.exe")))return
        for(name in listOf("confirm","decision","cancel","notice","status","restart","ready","install.ps1","install-verified-update.ps1"))
            runCatching {Files.deleteIfExists(stage.resolve(name))}
        runCatching {Files.deleteIfExists(stage)}
    }
    companion object {
        fun start(home:Path,releaseApi:String):UpdateWorker {
            val launcher=Path.of(requireNotNull(System.getenv("APRSERJ64_LAUNCHER")){"Open the portable executable to install updates."}).toAbsolutePath().normalize()
            require(Files.isRegularFile(launcher)) { "The portable launcher was moved or renamed. Close APRSERJ64 and reopen its EXE before updating." }
            require(validUpdateTarget(launcher,home)) { "Use the portable launcher in this APRSERJ64 folder to install updates." }
            val ancestors=generateSequence(ProcessHandle.current()) { it.parent().orElse(null) }.drop(1).toList()
            val supplied=System.getenv("APRSERJ64_LAUNCHER_PID")?.toLongOrNull()
            val parent=ancestors.firstOrNull { it.pid()==supplied && it.isAlive }
                ?: ancestors.firstOrNull { candidate ->
                    candidate.isAlive && sameUpdateLauncher(candidate.info().command().orElse(null),launcher)
                } ?: error("The portable APRSERJ64 launcher is no longer running. Reopen the EXE before updating.")
            val stage=Files.createTempDirectory(home.resolve("cache"),"update-")
            val script=stage.resolve("install.ps1")
            checkNotNull(UpdateWorker::class.java.getResourceAsStream("/update-portable.ps1")).use {Files.copy(it,script)}
            checkNotNull(UpdateWorker::class.java.getResourceAsStream("/install-verified-update.ps1")).use {Files.copy(it,stage.resolve("install-verified-update.ps1"))}
            val process=ProcessBuilder("powershell.exe","-NoProfile","-ExecutionPolicy","Bypass","-File",script.toString(),
                launcher.toString(),parent.pid().toString(),AppVersion.value,releaseApi)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(home.resolve("logs/update-worker.log").toFile())).start()
            return UpdateWorker(process,stage.resolve("restart"))
        }
    }
}

/** Process command paths may be inaccessible or disappear while walking ancestors. */
internal fun sameUpdateLauncher(command:String?,launcher:Path):Boolean {
    if(command.isNullOrBlank()) return false
    return try { Files.isSameFile(launcher,Path.of(command)) }
    catch(_:java.io.IOException){false}
    catch(_:java.nio.file.InvalidPathException){false}
    catch(_:SecurityException){false}
}

internal fun validUpdateTarget(launcher:Path,home:Path):Boolean =
    launcher.fileName.toString().endsWith(".exe",ignoreCase=true) &&
        sameUpdateLauncher(launcher.parent?.toString(),home)
