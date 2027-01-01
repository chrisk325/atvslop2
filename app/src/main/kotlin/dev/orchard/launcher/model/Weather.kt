package dev.orchard.launcher.model

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/** What the sky is doing, in the words used for it on screen. */
enum class Sky(val title: String) {
    Clear("Clear"), PartlyCloudy("Partly Cloudy"), Cloudy("Cloudy"), Fog("Fog"), Drizzle("Drizzle"), Rain("Rain"), HeavyRain("Heavy Rain"),
    Sleet("Sleet"), Snow("Snow"), Thunder("Thunderstorms");

    companion object {
        /** From a WMO weather interpretation code, as Open-Meteo reports it. */
        fun of(code: Int): Sky = when (code) {
            0, 1 -> Clear
            2 -> PartlyCloudy
            3 -> Cloudy
            45, 48 -> Fog
            51, 53, 55 -> Drizzle
            61, 63, 80, 81 -> Rain
            65, 82 -> HeavyRain
            56, 57, 66, 67 -> Sleet
            71, 73, 75, 77, 85, 86 -> Snow
            95, 96, 99 -> Thunder
            else -> Cloudy
        }
    }
}

@Immutable
@Serializable
data class Weather(val sky: Sky, val night: Boolean, val celsius: Float, val place: String) {
    val title: String get() = if (sky == Sky.Clear && !night) "Sunny" else sky.title

    fun degrees(fahrenheit: Boolean): String {
        val value = (if (fahrenheit) celsius * 1.8f + 32 else celsius).roundToInt()
        return "$value°"
    }
}

/** Somewhere the weather can be asked for. */
@Immutable
@Serializable
data class Place(val name: String, val region: String, val latitude: Double, val longitude: Double)

interface WeatherSource {
    /** Null until known, and again once what is known has become too old to be true. */
    val weather: StateFlow<Weather?>

    /** Asks for the weather unless it is recent. Cheap to call often. */
    fun refresh()

    /** Cities whose name begins with [name]; null when there is no answer. */
    suspend fun search(name: String): List<Place>?
}

/** Where people read temperatures in Fahrenheit. */
fun Locale.prefersFahrenheit(): Boolean = country in setOf("US", "BS", "BZ", "KY", "LR", "PW", "FM", "MH")
