// SPDX-License-Identifier: AGPL-3.0-only
package org.aprserj64

import java.nio.file.Files
import kotlin.test.*
import org.tomlj.Toml

class SettingsInterchangeTest {
    private fun contents(value: Any): Any = when(value) {
        is org.tomlj.TomlTable -> value.keySet().associateWith { contents(checkNotNull(value.get(listOf(it)))) }
        is org.tomlj.TomlArray -> (0 until value.size()).map {contents(value.get(it))}
        else -> value
    }
    @Test fun siblingFeedAndHelpLinksFollowTheApplication() {
        val own=ServicePreferences.defaultText("services.source_url").substringAfterLast('/')
        val other=if(own=="APRSERJ64") "APRSERJX" else "APRSERJ64"
        val root=Files.createTempDirectory("settings sibling ")
        Files.writeString(root.resolve("settings.toml"),"""
            [services]
            release_api_url = "https://api.github.com/repos/kj4dxk/$other/releases/latest"
            source_url = "https://github.com/kj4dxk/$other"
            manual_url = "https://github.com/kj4dxk/$other/blob/main/docs/index.md"
            credits_url = "https://github.com/kj4dxk/$other/blob/main/docs/reference/credits.md"
        """.trimIndent())
        val store=SettingsStore(root)
        listOf("release_api_url","source_url","manual_url","credits_url").forEach {
            assertEquals(ServicePreferences.defaultText("services.$it"),store.values.getProperty("services.$it"))
        }
        store.save()
        assertEquals(ServicePreferences.defaultText("services.release_api_url"),SettingsStore(root).values.getProperty("services.release_api_url"))
    }
    @Test fun customServicesAndLocalDeviceNamesAreNotRewritten() {
        val root=Files.createTempDirectory("settings custom ")
        val store=SettingsStore(root)
        store.values.setProperty("services.release_api_url","https://updates.example/custom/releases/latest")
        store.values.setProperty("services.manual_url","https://docs.example/manual")
        store.ports=listOf(PortPreferences.defaults("NMEA").apply {setProperty("name","GPS");setProperty("device","/dev/serial/by-id/test-gps");setProperty("enabled","false")})
        store.save()
        val loaded=SettingsStore(root)
        assertEquals("https://updates.example/custom/releases/latest",loaded.values.getProperty("services.release_api_url"))
        assertEquals("https://docs.example/manual",loaded.values.getProperty("services.manual_url"))
        assertEquals("/dev/serial/by-id/test-gps",loaded.ports.single().getProperty("device"))
    }
    @Test fun extensionsKeepTheirTypesIncludingLiteralDottedKeysAndDates() {
        val root=Files.createTempDirectory("settings extensions ")
        Files.writeString(root.resolve("settings.toml"),"""
            [display]
            cleared_before_millis = 1700000000000
            future_flag = true
            [extensions."quoted.key"]
            title = "Δοκιμή"
            day = 2026-12-05
            local = 2026-12-05T10:20:30
            offset = 2026-12-05T10:20:30-05:00
            time = 10:20:30
            zero_seconds = 10:20:00
            local_zero = 2026-12-05T10:20:00
            offset_zero = 2026-12-05T10:20:00Z
            numbers = [1, 2.5, inf, nan]
            empty = []
            [[extensions.items]]
            name = "first"
            [extensions.items.nested]
            value = "retained"
            [[extensions.items]]
            name = "second"
        """.trimIndent())
        val before=Toml.parse(root.resolve("settings.toml"))
        repeat(3) {
            val store=SettingsStore(root);store.values.setProperty("display.theme","dark");store.save()
        }
        val after=Toml.parse(root.resolve("settings.toml"))
        assertFalse(after.hasErrors())
        assertEquals(contents(before.getTable("extensions")!!),contents(after.getTable("extensions")!!))
        assertEquals(true,after.getBoolean("display.future_flag"))
        assertEquals(1700000000000L,after.getLong("display.cleared_before_millis"))
        assertEquals("dark",after.getString("display.theme"))
    }
    @Test fun namedPortExtensionsFollowReorderingAndDeletionsDoNotComeBack() {
        val root=Files.createTempDirectory("settings ports ")
        Files.writeString(root.resolve("settings.toml"),"""
            [[ports]]
            name = "GPS"
            protocol = "NMEA"
            device = "COM88"
            enabled = false
            future_driver = "gps-driver"
            [[ports]]
            name = "Backup"
            protocol = "NMEA"
            device = "COM89"
            enabled = false
            future_driver = "backup-driver"
        """.trimIndent())
        val store=SettingsStore(root)
        store.ports=store.ports.reversed();store.save()
        var ports=Toml.parse(root.resolve("settings.toml")).getArray("ports")!!
        assertEquals("backup-driver",ports.getTable(0).getString("future_driver"))
        assertEquals("gps-driver",ports.getTable(1).getString("future_driver"))
        store.ports=emptyList();store.save()
        assertTrue(SettingsStore(root).ports.isEmpty())
        assertNull(Toml.parse(root.resolve("settings.toml")).get("ports"))
    }
    @Test fun deletedObjectsPresetsAndServersStayDeleted() {
        val root=Files.createTempDirectory("settings deleted ")
        val store=SettingsStore(root)
        store.entities=listOf(java.util.Properties().apply {BeaconPreferences.entityFields.forEach {setProperty(it.key,it.default)};setProperty("name","TESTOBJ")})
        store.save()
        val next=SettingsStore(root)
        next.entities=emptyList();next.portPresets=emptyList();next.servers=emptyList();next.save()
        val restored=SettingsStore(root)
        assertTrue(restored.entities.isEmpty());assertTrue(restored.portPresets.isEmpty());assertTrue(restored.servers.isEmpty())
    }
}
