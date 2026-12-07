import java.util.zip.ZipFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
plugins {
    kotlin("jvm") version "2.4.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20"
    id("org.jetbrains.compose") version "1.12.1"
}
group = "org.aprsfoundation.community"
val releaseVersion = file("version.txt").readText().trim()
val releaseTime = LocalDateTime.parse(releaseVersion, DateTimeFormatter.ofPattern("uuuu.MM.dd.HHmm"))
version = releaseVersion
repositories { google(); mavenCentral() }
kotlin { jvmToolchain(25) }

tasks.register<JavaExec>("exportWindowsIcon") {
    group = "build"
    description = "Render the Windows ICO from the application's SVG logo"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("org.aprserj64.ExportIconKt")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    args(layout.projectDirectory.file("assets/aprserj64.ico").asFile.absolutePath)
}
dependencies {
    implementation(project(":core"))
    implementation(project(":aprserjui"))
    implementation("com.github.davidmoten:predict4java:1.3.1")
    implementation("com.google.openlocationcode:openlocationcode:1.0.4")
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material:material:1.12.1")
    implementation("org.maplibre.compose:maplibre-compose:0.20.0")
    runtimeOnly("org.maplibre.compose:maplibre-compose-runtime-vulkan-windows-x64:0.20.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.xerial:sqlite-jdbc:3.50.3.0")
    implementation("org.tomlj:tomlj:1.1.1")
    compileOnly("org.checkerframework:checker-qual:3.43.0")
    implementation("com.fazecast:jSerialComm:2.11.0")
    implementation("org.jmdns:jmdns:3.6.2")
    testImplementation(kotlin("test-junit"))
}
val bleOutput = layout.buildDirectory.dir("ble-kiss/publish")
val buildBleBridge = tasks.register<Exec>("buildBleBridge") {
    val source = layout.projectDirectory.dir("native/ble-kiss")
    val intermediates = layout.buildDirectory.dir("ble-kiss/obj")
    inputs.files(source.file("Program.cs"), source.file("BleKiss.csproj"))
    outputs.dir(bleOutput)
    commandLine(providers.environmentVariable("APRSERJ64_DOTNET").getOrElse("dotnet"),
        "publish", source.file("BleKiss.csproj").asFile.absolutePath,
        "--artifacts-path", intermediates.get().asFile.absolutePath,
        "-c", "Release", "-o", bleOutput.get().asFile.absolutePath)
}
tasks.processResources {
    if (System.getProperty("os.name").startsWith("Windows")) {
        dependsOn(buildBleBridge)
        from(bleOutput) { include("APRSERJ64.BleKiss.exe"); into("windows") }
    }
    from("version.txt")
    from("assets/aprs-symbols") {
        include("primary/*.svg", "alternate/*.svg")
        into("aprs-symbols")
    }
}

compose.desktop {
    application {
        mainClass = "org.aprserj64.MainKt"
        // Vulkan shares textures with Compose's Direct3D12 host; Intel WGL import failed in testing.
        jvmArgs += listOf("--enable-native-access=ALL-UNNAMED", "-Xmx768m")
        nativeDistributions {
            windows { iconFile.set(project.file("assets/aprserj64.ico")) }
            packageName = "APRSERJ64"
            // jpackage requires three numeric components, with major/minor <= 255.
            packageVersion = "${releaseTime.year - 2000}.${releaseTime.monthValue}.${releaseTime.dayOfMonth * 1440 + releaseTime.hour * 60 + releaseTime.minute}"
            description = "Portable APRS mapping, messaging and radio gateway"
            vendor = "APRSERJ64 contributors"
            appResourcesRootDir.set(layout.buildDirectory.dir("portableResources"))
            modules("java.sql", "java.net.http", "jdk.unsupported", "jdk.crypto.ec", "jdk.httpserver")
        }
    }
}

val collectNotices = tasks.register("collectNotices") {
    val output = layout.buildDirectory.dir("portableResources/common")
    inputs.files(configurations.runtimeClasspath)
    inputs.files("LICENSE", "THIRD-PARTY.txt")
    outputs.dir(output)
    doLast {
        val target = output.get().asFile.apply { mkdirs() }
        listOf("LICENSE", "THIRD-PARTY.txt").forEach { file(it).copyTo(target.resolve(it), overwrite=true) }
        val noticeIndex = StringBuilder()
        configurations.runtimeClasspath.get().files.filter { it.extension == "jar" }.sortedBy { it.name }.forEachIndexed { jarIndex, jar ->
            ZipFile(jar).use { zip ->
                zip.entries().asSequence().filter { entry ->
                    !entry.isDirectory && entry.size in 1..1_000_000 &&
                        entry.name.substringAfterLast('/').matches(Regex("(?i)(license|notice|copying|copyright)([.\\-_].*)?"))
                }.forEachIndexed { entryIndex, entry ->
                    val relative="notices/$jarIndex/$entryIndex.txt"
                    noticeIndex.append("$relative: ${jar.name} / ${entry.name}\n")
                    val dest=target.resolve(relative)
                    dest.parentFile.mkdirs()
                    zip.getInputStream(entry).use { input -> dest.outputStream().use { input.copyTo(it) } }
                }
            }
        }
        target.resolve("notice-index.txt").writeText(noticeIndex.toString())
    }
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(collectNotices) }
tasks.matching { it.name == "createDistributable" }.configureEach {
    // Compose's app-image up-to-date check otherwise misses notice-only edits.
    inputs.files("LICENSE", "THIRD-PARTY.txt")
    inputs.dir(layout.buildDirectory.dir("portableResources/common"))
    dependsOn(collectNotices)
}
tasks.withType<Test>().configureEach { jvmArgs("--enable-native-access=ALL-UNNAMED") }

tasks.register<Exec>("packagePortable") {
    dependsOn("createDistributable")
    commandLine("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", file("portable/build.ps1").absolutePath)
}
