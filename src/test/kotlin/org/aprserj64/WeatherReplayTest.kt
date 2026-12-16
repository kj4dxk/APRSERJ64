package org.aprserj64

import java.nio.file.Files
import java.util.Properties
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.test.*

class WeatherReplayTest {
    private suspend fun StationArchive.receive(call: String, time: Long, humidity: String) {
        val before = revision.value
        offer("$call>APRS:_12160900c090s010g020t068h$humidity" + "b10132", time)
        withTimeout(5000) { revision.first { it > before } }
    }

    @Test fun changingWeatherSsidSurvivesArchiveReplay() = runBlocking {
        val home = Files.createTempDirectory("wx-replay")
        val now = System.currentTimeMillis()
        AppModel(home).use { model ->
            model.settings.setProperty("callsign", "N0CALL")
            model.archive.receive("N0CALL", now - 5000, "99")
            model.archive.receive("N0CALL-7", now - 4000, "72")
            val edited = Properties().apply {
                putAll(model.settings)
                setProperty("weatherstation.callsign", "N0CALL-15")
            }
            assertTrue(model.savePreferences(edited, model.entities))
            assertNull(model.archive.weather.value["N0CALL"])
            model.archive.receive("N0CALL-15", now - 2000, "00")
        }
        AppModel(home).use { model ->
            val archive = model.archive
            assertNull(archive.weather.value["N0CALL"])
            assertEquals(72.0, archive.weather.value["N0CALL-7"]?.humidity)
            assertEquals(100.0, archive.weather.value["N0CALL-15"]?.humidity)
            archive.receive("N0CALL-15", now - 3000, "99")
            assertEquals(100.0, archive.weather.value["N0CALL-15"]?.humidity)
            archive.receive("N0CALL-15", now - 2000, "98")
            assertEquals(98.0, archive.weather.value["N0CALL-15"]?.humidity)
            archive.receive("N0CALL", System.currentTimeMillis()+1, "75")
            assertEquals(75.0, archive.weather.value["N0CALL"]?.humidity)
        }
    }
}
