package dev.orchard.launcher.data

import dev.orchard.launcher.fake.FakeSettings
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.Place
import dev.orchard.launcher.model.Sky
import dev.orchard.launcher.model.Weather
import java.io.IOException
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class OpenMeteoTest {
    private val asked = mutableListOf<String>()
    private var time = 1_800_000_000_000L
    private var online = true
    private var located = true
    private var temperature = 21.4
    private val settings = FakeSettings(LauncherSettings())

    private fun answer(url: String): String {
        asked += url
        if (!online) throw IOException("offline")
        return when {
            url.startsWith(OpenMeteo.FORECAST) -> """{"latitude":52.52,"longitude":13.419998,"utc_offset_seconds":0,"current_units":{"time":"iso8601","interval":"seconds","temperature_2m":"°C","weather_code":"wmo code","is_day":""},"current":{"time":"2027-01-15T12:00","interval":900,"temperature_2m":$temperature,"weather_code":2,"is_day":1}}"""
            // As GeoJS writes it: coordinates are text.
            url == OpenMeteo.LOCATE[0] -> if (located) """{"accuracy":20,"area_code":"0","city":"Berlin","continent_code":"EU","country":"Germany","country_code":"DE","latitude":"52.5196","longitude":"13.4069","timezone":"Europe\/Berlin"}""" else throw IOException("busy")
            url == OpenMeteo.LOCATE[1] -> throw IOException("busy")
            "name=" in url -> """{"results":[{"id":1,"name":"Quito","latitude":-0.22985,"longitude":-78.52495,"country":"Ecuador","admin1":"Pichincha"},{"id":2,"name":"Null","longitude":3.5}],"generationtime_ms":0.5}"""
            else -> error(url)
        }
    }

    private fun TestScope.source() = OpenMeteo(RuntimeEnvironment.getApplication(), backgroundScope, settings, StandardTestDispatcher(testScheduler), { time }, ::answer)

    @Test fun `the weather where the TV is, asked for no more often than needed`() = runTest {
        val source = source()
        source.refresh()
        advanceTimeBy(100)
        assertEquals(Weather(Sky.PartlyCloudy, night = false, celsius = 21.4f, place = "Berlin"), source.weather.value)
        assertEquals(OpenMeteo.FORECAST + "?latitude=52.52&longitude=13.41&current=temperature_2m,weather_code,is_day", asked.last())
        assertEquals(2, asked.size)
        time += 10 * 60_000
        source.refresh()
        advanceTimeBy(100)
        assertEquals("still fresh", 2, asked.size)
        time += 10 * 60_000
        temperature = 23.0
        source.refresh()
        advanceTimeBy(100)
        assertEquals("the TV has not moved", 3, asked.size)
        assertEquals(23f, source.weather.value!!.celsius)
    }

    @Test fun `what was known is there at once after a restart, and gone when it is too old`() = runTest {
        source().refresh()
        advanceTimeBy(1_000)
        online = false
        time += 3_600_000
        val again = source()
        again.refresh()
        advanceTimeBy(100)
        assertEquals("Berlin", again.weather.value?.place)
        time += OpenMeteo.STALE_MS
        again.refresh()
        advanceTimeBy(100)
        assertNull(again.weather.value)
        val before = asked.size
        again.refresh()
        advanceTimeBy(100)
        assertEquals("offline, it does not ask over and over", before, asked.size)
    }

    @Test fun `a city of the user's own is used at once`() = runTest {
        val source = source()
        source.refresh()
        advanceTimeBy(100)
        val quito = source.search("Qui")!!.first()
        assertEquals(Place("Quito", "Pichincha, Ecuador", -0.22985, -78.52495), quito)
        assertTrue("&name=Qui" in asked.last())
        settings.update { it.copy(weatherPlace = quito) }
        advanceTimeBy(100)
        assertEquals("Quito", source.weather.value?.place)
        assertTrue("latitude=-0.23&longitude=-78.52" in asked.last())
        settings.update { it.copy(showWeather = false) }
        val before = asked.size
        advanceTimeBy(100)
        source.refresh()
        assertEquals("switched off, it asks nobody", before, asked.size)
    }

    @Test fun `without a location service the time zone has to do`() = runTest {
        located = false
        val zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        try {
            val source = source()
            source.refresh()
            advanceTimeBy(100)
            assertEquals("Quito", source.weather.value?.place)
            assertTrue(asked.any { "name=New+York" in it })
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    @Test fun `odd answers are no weather, not a crash`() = runTest {
        assertNull(runCatching { OpenMeteo.weather("""{"error":true,"reason":"x"}""", "x") }.getOrNull())
        assertEquals("a coordinate left out is zero", 0.0, OpenMeteo.places(answer("name=")).last().latitude, 0.0)
        assertTrue(OpenMeteo.places("""{"generationtime_ms":0.2}""").isEmpty())
        online = false
        assertNull(source().search("Ber"))
    }

    @Test fun `degrees and skies read as they should`() {
        val weather = Weather(Sky.Clear, night = false, celsius = -0.4f, place = "x")
        assertEquals("0°", weather.degrees(fahrenheit = false))
        assertEquals("31°", weather.degrees(fahrenheit = true))
        assertEquals("Sunny", weather.title)
        assertEquals("Clear", weather.copy(night = true).title)
        val known = listOf(0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 99)
        assertEquals(Sky.entries.toSet(), known.map(Sky::of).toSet())
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertTrue(LauncherSettings().usesFahrenheit)
            Locale.setDefault(Locale.GERMANY)
            assertTrue(!LauncherSettings().usesFahrenheit && LauncherSettings(fahrenheit = true).usesFahrenheit)
        } finally {
            Locale.setDefault(before)
        }
    }
}
