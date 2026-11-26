package pet.weather

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import pet.domain.Clock
import pet.domain.SettingsRepository
import pet.domain.Sky
import pet.domain.Weather
import pet.domain.WeatherReport
import pet.domain.WeatherService
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes

/**
 * Weather from open-meteo.com, free for non-commercial use and without a key. Only the city name and its
 * coordinates are sent. [fetch] returns the body of a successful GET and throws otherwise.
 */
class OpenMeteoWeather(
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val fetch: suspend (String) -> String,
) : WeatherService {
    private class Cached(val city: String, val weather: Weather)

    private val lock = Mutex()
    private var cached: Cached? = null

    override suspend fun report(): WeatherReport {
        val city = settings.settings.value.city.trim()
        if (city.isEmpty()) return WeatherReport.NoCity
        return lock.withLock {
            val fresh = cached?.takeIf { it.city == city && clock.now() - it.weather.observedAt < MAX_AGE }
            if (fresh != null) return@withLock WeatherReport.Available(fresh.weather)
            try {
                look(city)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                WeatherReport.Unavailable
            }
        }
    }

    private suspend fun look(city: String): WeatherReport {
        val search = parse(fetch("$GEOCODING?name=${encode(city)}&count=1&language=pt&format=json"))
        val found = (search["results"] as? JsonArray)?.firstOrNull()?.jsonObject
            ?: return WeatherReport.UnknownCity(city)
        val forecast = parse(
            fetch(
                "$FORECAST?latitude=${found.number("latitude")}&longitude=${found.number("longitude")}" +
                    "&current=temperature_2m,apparent_temperature,is_day,weather_code" +
                    "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                    "&forecast_days=1&timezone=auto",
            ),
        )
        val current = forecast.getValue("current").jsonObject
        val today = forecast.getValue("daily").jsonObject
        val weather = Weather(
            place = found.text("name"),
            temperature = current.number("temperature_2m"),
            feelsLike = current.number("apparent_temperature"),
            sky = skyOf(current.number("weather_code").roundToInt()),
            isDay = current.number("is_day") > 0,
            low = today.first("temperature_2m_min")!!,
            high = today.first("temperature_2m_max")!!,
            rainChance = today.first("precipitation_probability_max")?.roundToInt(),
            observedAt = clock.now(),
        )
        cached = Cached(city, weather)
        return WeatherReport.Available(weather)
    }

    private fun parse(body: String) = Json.parseToJsonElement(body).jsonObject

    private fun JsonObject.number(key: String): Double = (getValue(key) as JsonPrimitive).doubleOrNull!!

    private fun JsonObject.text(key: String): String = (getValue(key) as JsonPrimitive).content

    private fun JsonObject.first(key: String): Double? =
        ((this[key] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.doubleOrNull

    private companion object {
        const val GEOCODING = "https://geocoding-api.open-meteo.com/v1/search"
        const val FORECAST = "https://api.open-meteo.com/v1/forecast"
        val MAX_AGE = 30.minutes
    }
}

/** The WMO weather code reported by the service. */
fun skyOf(code: Int): Sky = when (code) {
    0, 1 -> Sky.CLEAR
    45, 48 -> Sky.FOG
    in 51..57 -> Sky.DRIZZLE
    in 61..67, in 80..82 -> Sky.RAIN
    in 71..77, 85, 86 -> Sky.SNOW
    in 95..99 -> Sky.STORM
    else -> Sky.CLOUDY
}

internal fun encode(value: String): String = value.encodeToByteArray().joinToString("") { byte ->
    val char = byte.toInt().toChar()
    if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-_.~") {
        char.toString()
    } else {
        "%" + (byte.toInt() and 0xff).toString(16).uppercase().padStart(2, '0')
    }
}
