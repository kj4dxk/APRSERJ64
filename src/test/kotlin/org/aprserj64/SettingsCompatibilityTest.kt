// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64
import java.nio.file.Files
import kotlin.test.*

class SettingsCompatibilityTest {
 @Test fun windowManagerBordersNeverAccumulateAcrossRestartOrMaximize() {
  val first=NormalWindowSize(1000,700)
  assertEquals(java.awt.Dimension(1000,700),first.observe(990,698))
  assertEquals(java.awt.Dimension(1200,800),first.observe(1190,798))
  first.maximized()
  assertEquals(java.awt.Dimension(1200,800),first.observe(1180,796))
  val restarted=NormalWindowSize(1200,800)
  assertEquals(java.awt.Dimension(1200,800),restarted.observe(1190,798))
 }
 private fun fixture()=checkNotNull(javaClass.getResourceAsStream("/settings/2026.12.05.0742.toml")).use {it.readBytes()}
 @Test fun actualDecemberFifthReleaseFileUpgradesAndPreservesAllOriginalValues() {
  val home=Files.createTempDirectory("old0742-settings");val file=home.resolve("settings.toml");val original=fixture();Files.write(file,original)
  val old=org.tomlj.Toml.parse(file)
  val store=SettingsStore(home);assertEquals("N0CALL-13",store.values.getProperty("callsign"));assertEquals("false",store.values.getProperty("autoConnect"))
  val modern=org.tomlj.Toml.parse(file)
  // Every old value survives; defaults and the explicit portable GPS representation may be added.
  fun preserved(a:Any,b:Any,path:String) {
   when(a) {
    is Map<*,*>->a.forEach {(key,value)->preserved(checkNotNull(value),checkNotNull((b as Map<*,*>)[key]),"$path.$key")}
    is List<*>->{assertEquals(a.size,(b as List<*>).size,path);a.indices.forEach {preserved(checkNotNull(a[it]),checkNotNull(b[it]),"$path[$it]")}}
    else->if(path in listOf("settings.services.release_api_url","settings.services.source_url","settings.services.manual_url","settings.services.credits_url"))
        assertEquals(ServicePreferences.defaultText(path.removePrefix("settings.")),b,path)
    else assertEquals(a,b,path)
   }
  }
  preserved(SettingsInterchange.tree(old),SettingsInterchange.tree(modern),"settings")
  assertEquals(1L,modern.getLong("desktop.schema_version"))
  val backup=Files.list(home).use {s->s.filter {it.fileName.toString().startsWith("settings-before-conversion-")}.toList().single()}
  assertContentEquals(original,Files.readAllBytes(backup))
  val converted=Files.readAllBytes(file);SettingsStore(home);assertContentEquals(converted,Files.readAllBytes(file))
 }
 @Test fun legacyTypesConvertAtomicallyAndUnknownExtensionsSurvive() {
  val home=Files.createTempDirectory("legacy-types");val file=home.resolve("settings.toml")
  val text="""[aprs]
callsign="N0CALL-13"
connect_on_startup="false"
port="14580"
[map]
latitude="49.2"
longitude="-122.9"
[display]
symbol_pixels="24"
custom_map_sources="[]"
[weatherstation]
object="TEST-WX"
[other_desktop]
custom="retained"
"""
  Files.writeString(file,text)
  val store=SettingsStore(home);assertEquals("49.2",store.values.getProperty("latitude"));assertEquals("false",store.values.getProperty("autoConnect"));assertEquals("object",store.values.getProperty("weatherstation.report_type"))
  assertEquals("retained",org.tomlj.Toml.parse(file).getString("other_desktop.custom"))
 }
 @Test fun ambiguousOrBrokenValuesNeverOverwriteTheOriginal() {
  for(text in listOf("[aprs\n", "[aprs]\nport=\"not-a-port\"\n")) {
   val home=Files.createTempDirectory("invalid-legacy");val file=home.resolve("settings.toml");Files.writeString(file,text)
   assertFails {SettingsStore(home)};assertEquals(text,Files.readString(file))
   assertEquals(1L,Files.list(home).use {it.count()})
  }
 }
 @Test fun bomMarkedLegacyUnicodeConvertsWithoutGuessingAnEncoding() {
  for(charset in listOf(Charsets.UTF_16,Charsets.UTF_8)) {
   val home=Files.createTempDirectory("legacy-bom");val file=home.resolve("settings.toml")
   val text="\uFEFF[aprs]\ncallsign=\"N0CALL-13\"\nconnect_on_startup=false\n[extension]\nnote=\"Ελλάδα\"\n"
   Files.write(file,text.toByteArray(charset));SettingsStore(home)
   assertEquals("Ελλάδα",org.tomlj.Toml.parse(file).getString("extension.note"))
  }
 }
 @Test fun savedWindowLayoutSurvivesModelRestartWithoutChangingStation() {
  val home=Files.createTempDirectory("saved-window")
  AppModel(home,true).use {it.recordWindowLayout(980,640,false);it.recordWindowLayout(1400,900,true)}
  val settings=SettingsStore(home).values
  assertEquals("980",settings.getProperty("display.window_width"));assertEquals("640",settings.getProperty("display.window_height"));assertEquals("true",settings.getProperty("display.window_maximized"))
 }
}
