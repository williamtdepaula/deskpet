package pet.domain

import kotlin.math.roundToInt

enum class Sky(val label: String) {
    CLEAR("céu limpo"), CLOUDY("nublado"), FOG("neblina"), DRIZZLE("garoa"),
    RAIN("chuva"), SNOW("neve"), STORM("tempestade")
}

/** Temperatures in Celsius; [low], [high] and [rainChance] are about today. */
data class Weather(
    val place: String,
    val temperature: Double,
    val feelsLike: Double,
    val sky: Sky,
    val isDay: Boolean,
    val low: Double,
    val high: Double,
    val rainChance: Int?,
    val observedAt: Timestamp,
) {
    fun describe(): String {
        val now = "Em $place: ${temperature.roundToInt()} °C, sensação de ${feelsLike.roundToInt()} °C, ${sky.label}."
        val rain = rainChance?.let { ", com $it% de chance de chuva" }.orEmpty()
        return "$now Hoje vai de ${low.roundToInt()} a ${high.roundToInt()} °C$rain."
    }
}

sealed interface WeatherReport {
    data class Available(val weather: Weather) : WeatherReport
    data object NoCity : WeatherReport
    data class UnknownCity(val city: String) : WeatherReport
    data object Unavailable : WeatherReport

    fun message(): String = when (this) {
        is Available -> weather.describe()
        NoCity -> "Ainda não sei sua cidade. Escreva o nome dela nas Configurações."
        is UnknownCity -> "Não encontrei a cidade \"$city\". Nas Configurações, tente no formato \"Cidade, Estado\"."
        Unavailable -> "Não consegui ver o tempo agora. Confira a internet."
    }
}

/** The weather in the city chosen in the settings. Answers may be some minutes old. */
interface WeatherService {
    suspend fun report(): WeatherReport
}

/** The local time as 08:05. */
fun Clock.timeLabel(): String =
    "${hourOfDay().toString().padStart(2, '0')}:${minuteOfHour().toString().padStart(2, '0')}"
