package pet.weather

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import pet.domain.Clock
import pet.domain.Settings
import pet.domain.SettingsRepository
import pet.domain.Sky
import pet.domain.Timestamp
import pet.domain.WeatherReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.minutes

class OpenMeteoWeatherTest {
    private var time = Timestamp(0)
    private val clock = object : Clock {
        override fun now() = time
        override fun hourOfDay() = 12
    }
    private val settings = object : SettingsRepository {
        override val settings = MutableStateFlow(Settings(city = "São Paulo, SP"))
        override suspend fun update(transform: (Settings) -> Settings) {
            settings.value = transform(settings.value)
        }
    }
    private val asked = mutableListOf<String>()
    private var online = true
    private var known = true
    private val service = OpenMeteoWeather(settings, clock) { url ->
        check(online)
        asked += url
        when {
            "geocoding" !in url -> FORECAST
            known -> """{"results":[{"name":"São Paulo","latitude":-23.5,"longitude":-46.6}]}"""
            else -> "{}"
        }
    }

    @Test
    fun readsTheWeatherAndKeepsItForHalfAnHour() = runTest {
        val weather = assertIs<WeatherReport.Available>(service.report()).weather
        assertEquals(Sky.RAIN, weather.sky)
        assertEquals(
            "Em São Paulo: 17 °C, sensação de 16 °C, chuva. Hoje vai de 14 a 21 °C, com 80% de chance de chuva.",
            weather.describe(),
        )
        assertEquals(true, "name=S%C3%A3o%20Paulo%2C%20SP&" in asked.first())
        time += 29.minutes
        service.report()
        assertEquals(2, asked.size)
        time += 2.minutes
        service.report()
        assertEquals(4, asked.size)
    }

    @Test
    fun explainsWhyThereIsNoWeather() = runTest {
        online = false
        assertEquals(WeatherReport.Unavailable, service.report())
        online = true
        known = false
        assertEquals(WeatherReport.UnknownCity("São Paulo, SP"), service.report())
        settings.update { it.copy(city = " ") }
        assertEquals(WeatherReport.NoCity, service.report())
    }

    private companion object {
        const val FORECAST = """{"current":{"temperature_2m":16.8,"apparent_temperature":16.4,"is_day":1,""" +
            """"weather_code":61},"daily":{"temperature_2m_max":[20.6],"temperature_2m_min":[13.9],""" +
            """"precipitation_probability_max":[80]}}"""
    }
}
