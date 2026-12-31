package dev.orchard.launcher.data

import android.content.Context
import android.util.Log
import dev.orchard.launcher.model.Place
import dev.orchard.launcher.model.SettingsStore
import dev.orchard.launcher.model.Sky
import dev.orchard.launcher.model.Weather
import dev.orchard.launcher.model.WeatherSource
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * The weather from Open-Meteo.com, which is free and needs no key. Without a city of the user's own it is asked for
 * where the TV's internet connection appears to be, usually the right town or the one next to it.
 */
class OpenMeteo(
    context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val fetch: (String) -> String = ::download,
) : WeatherSource {
    /** [chosen] is the user's city, or null if [at] was found by itself. */
    @Serializable
    private class Report(val weather: Weather, val time: Long, val chosen: Place?, val at: Place, val foundAt: Long)

    private val file = JsonFile(File(context.cacheDir, "weather.json"), Report.serializer(), scope, io)
    private var last: Report? = null
    private var read = false
    private var job: Job? = null
    private var failedAt = Long.MIN_VALUE
    private val now = MutableStateFlow<Weather?>(null)
    override val weather: StateFlow<Weather?> = now.asStateFlow()

    init {
        scope.launch {
            settings.settings.map { it.weatherPlace to it.showWeather }.distinctUntilChanged().drop(1).collect {
                job?.cancel()
                job = null
                failedAt = Long.MIN_VALUE
                if (settings.settings.value.showWeather) refresh()
            }
        }
    }

    override fun refresh() {
        if (job?.isActive == true || !settings.settings.value.showWeather) return
        job = scope.launch {
            if (!read) {
                last = withContext(io) { file.read() }
                read = true
            }
            val place = settings.settings.value.weatherPlace
            val known = last?.takeIf { it.chosen == place }
            val age = clock() - (known?.time ?: Long.MIN_VALUE / 2)
            now.value = known?.weather?.takeIf { age in 0..STALE_MS }
            if (age in 0..FRESH_MS || clock() - failedAt in 0..RETRY_MS) return@launch
            try {
                val report = withContext(io) {
                    val near = known?.takeIf { place == null && clock() - it.foundAt in 0..MOVED_MS }
                    val at = place ?: near?.at ?: locate()
                    Report(forecast(at), clock(), place, at, near?.foundAt ?: clock())
                }
                last = report
                now.value = report.weather
                file.write(report)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedAt = clock()
                Log.i("Orchard", "No weather: $e")
            }
        }
    }

    override suspend fun search(name: String): List<Place>? = withContext(io) {
        try {
            places(fetch("$SEARCH?count=8&language=en&format=json&name=${URLEncoder.encode(name.trim(), "UTF-8")}"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i("Orchard", "No cities: $e")
            null
        }
    }

    private fun forecast(at: Place): Weather = weather(fetch(url(at)), at.name)

    private fun url(at: Place) =
        // Two decimals are a kilometre: all the forecast can tell apart, and all it needs to know.
        String.format(Locale.US, "%s?latitude=%.2f&longitude=%.2f&current=temperature_2m,weather_code,is_day", FORECAST, at.latitude, at.longitude)

    private fun locate(): Place {
        for (service in LOCATE) {
            try {
                return place(fetch(service))
            } catch (e: Exception) {
                Log.i("Orchard", "No location: $e")
            }
        }
        // "Europe/Berlin" is at least the right part of the world.
        val city = TimeZone.getDefault().id.substringAfterLast('/', "").replace('_', ' ')
        if (city.isEmpty() || city.startsWith("GMT")) throw IOException("The TV could be anywhere")
        return places(fetch("$SEARCH?count=1&language=en&format=json&name=${URLEncoder.encode(city, "UTF-8")}")).firstOrNull() ?: throw IOException("Unknown city $city")
    }

    internal companion object {
        const val FORECAST = "https://api.open-meteo.com/v1/forecast"
        const val SEARCH = "https://geocoding-api.open-meteo.com/v1/search"
        val LOCATE = listOf("https://get.geojs.io/v1/ip/geo.json", "https://ipwho.is/")

        const val FRESH_MS = 15 * 60_000L

        /** Older than this it says nothing about the sky outside. */
        const val STALE_MS = 3 * 3_600_000L
        const val RETRY_MS = 60_000L

        /** How long a TV is believed to stay where it was found. */
        private const val MOVED_MS = 24 * 3_600_000L

        private fun JsonObject.text(name: String) = (get(name) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

        /** Some services send numbers as text. */
        private fun JsonObject.number(name: String) = text(name)?.toDoubleOrNull() ?: throw IOException("No $name")

        /** The city search leaves out numbers that are zero. */
        private fun JsonObject.orZero(name: String) = text(name)?.toDoubleOrNull() ?: 0.0
        private fun parse(json: String): JsonElement = Json.parseToJsonElement(json)

        fun weather(json: String, place: String): Weather {
            val current = parse(json).jsonObject["current"]?.jsonObject ?: throw IOException("No current weather")
            return Weather(
                sky = Sky.of(current.number("weather_code").toInt()),
                night = current.text("is_day")?.toDoubleOrNull() == 0.0,
                celsius = current.number("temperature_2m").toFloat(),
                place = place,
            )
        }

        fun places(json: String): List<Place> = parse(json).jsonObject["results"]?.jsonArray.orEmpty().map { it.jsonObject }.mapNotNull { found ->
            val name = found.text("name") ?: return@mapNotNull null
            Place(name, listOfNotNull(found.text("admin1"), found.text("country")).filter { it != name }.distinct().joinToString(", "), found.orZero("latitude"), found.orZero("longitude"))
        }

        fun place(json: String): Place {
            val found = parse(json).jsonObject
            val name = found.text("city") ?: found.text("region") ?: found.text("country") ?: throw IOException("No place")
            return Place(name, found.text("country").orEmpty(), found.number("latitude"), found.number("longitude"))
        }

        private fun download(url: String): String {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                // The default one tells the make and model of the TV.
                connection.setRequestProperty("User-Agent", "Orchard")
                if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
                return connection.inputStream.use { it.readBytes().decodeToString() }
            } finally {
                connection.disconnect()
            }
        }
    }
}
