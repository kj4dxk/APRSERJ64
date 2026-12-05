package org.aprserj64
import java.nio.file.Files
import kotlin.test.*
class UpdateLauncherTest {
 @Test fun spacesAndMissingAncestorPaths() {
  val home=Files.createTempDirectory("update home with spaces ")
  val exe=Files.writeString(home.resolve("APRSERJ64.exe"),"fixture")
  assertTrue(sameUpdateLauncher(exe.toString(),exe))
  val renamed=Files.writeString(home.resolve("APRSERJ.64.exe"),"renamed fixture")
  assertTrue(validUpdateTarget(renamed,home))
  assertFalse(validUpdateTarget(renamed,home.resolve("elsewhere")))
  Files.delete(renamed)
  assertFalse(sameUpdateLauncher(home.resolve("missing ancestor.exe").toString(),exe))
  assertFalse(sameUpdateLauncher(null,exe))
  Files.delete(exe);Files.delete(home)
 }
}
