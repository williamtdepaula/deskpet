package pet.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import pet.domain.Clock
import pet.domain.InputSensor
import pet.domain.Notifier
import pet.domain.PermissionStatus
import pet.domain.PetSounds
import pet.domain.PetState
import pet.domain.PetStateRepository
import pet.domain.Point
import pet.domain.QuietReason
import pet.domain.RandomSource
import pet.domain.Rect
import pet.domain.ScreenSensor
import pet.domain.Settings
import pet.domain.SettingsRepository
import pet.domain.SpeciesId
import pet.domain.Timestamp
import pet.domain.WeatherReport
import pet.domain.WeatherService
import pet.domain.WindowSensor
import kotlin.time.Duration

class FakeClock(var time: Timestamp = Timestamp(1_000_000_000), var hour: Int = 14) : Clock {
    override fun now() = time
    override fun hourOfDay() = hour
    fun advance(duration: Duration) {
        time += duration
    }
}

class FakeRandom(var value: Double = 0.0) : RandomSource {
    override fun nextDouble() = value
}

class FakeStates(var stored: PetState? = null) : PetStateRepository {
    override suspend fun load() = stored
    override suspend fun save(state: PetState) {
        stored = state
    }
}

class FakeSettings(initial: Settings = Settings()) : SettingsRepository {
    private val current = MutableStateFlow(initial)
    override val settings: StateFlow<Settings> = current
    override suspend fun update(transform: (Settings) -> Settings) {
        current.value = transform(current.value)
    }
}

class FakeScreen(var area: Rect = Rect(0.0, 25.0, 1440.0, 800.0)) : ScreenSensor {
    var reasons = emptySet<QuietReason>()
    override fun visibleArea() = area
    override fun walkArea() = area
    var dock: Rect? = null
    override fun dockArea() = dock
    override fun quietReasons() = reasons
}

class FakeInput : InputSensor {
    override val typingPermission = MutableStateFlow(PermissionStatus.GRANTED)
    var position: Point? = null
    var keys = 0L
    var idle = Duration.ZERO
    val moves = MutableSharedFlow<Point>()
    override fun cursorPosition() = position
    override fun cursor(hz: Int): Flow<Point> = moves
    override fun keystrokeCount() = keys
    override fun idleTime() = idle
}

class FakeWindows(var window: Rect? = null) : WindowSensor {
    override fun focusedWindow() = window
}

class FakeNotifier : Notifier {
    val sent = mutableListOf<String>()
    override suspend fun notify(title: String, body: String) {
        sent += body
    }
}

class FakeSounds : PetSounds {
    val played = mutableListOf<SpeciesId>()
    val volumes = mutableListOf<Double>()
    override suspend fun play(species: SpeciesId, volume: Double) {
        played += species
        volumes += volume
    }
}

class FakeWeather(var report: WeatherReport = WeatherReport.NoCity) : WeatherService {
    override suspend fun report() = report
}
