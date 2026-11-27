package pet.app

import androidx.compose.ui.input.key.Key
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import pet.domain.AiProvider
import pet.domain.ExecutableLocator
import pet.domain.TextToSpeech
import pet.domain.WeatherReport
import pet.domain.WeatherService
import pet.domain.Animation
import pet.domain.BehaviorId
import pet.domain.Body
import pet.domain.Effect
import pet.domain.Hotkey
import pet.domain.HotkeyKey
import pet.domain.InputSensor
import pet.domain.LoginItem
import pet.domain.Mood
import pet.domain.Needs
import pet.domain.PermissionStatus
import pet.domain.PetInput
import pet.domain.PetRuntime
import pet.domain.PetSnapshot
import pet.domain.Point
import pet.domain.Rect
import pet.domain.Settings
import pet.domain.SettingsRepository
import pet.domain.SpeciesId
import pet.domain.SpokenPart
import pet.feature.pet.ClasspathSpriteAssets
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration

private val snapshot = PetSnapshot(
    Body(Point(500.0, 900.0)), Animation.IDLE, null, BehaviorId.IDLE, Mood.HAPPY, Needs.INITIAL,
    SpeciesId.DUCK, 3.0, 900.0, 900.0,
)

private class FakePet : PetRuntime {
    val inputs = mutableListOf<PetInput>()
    var running = true
    override val snapshot = MutableStateFlow(pet.app.snapshot)
    override fun send(input: PetInput) {
        inputs += input
    }
    override fun advance(dt: Duration) = Unit
    override fun start() {
        running = true
    }
    override suspend fun stop() {
        running = false
    }
}

class AppViewModelTest {
    private val pet = FakePet()
    private val viewModel = AppViewModel(pet, CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun pausingStopsThePetAndActingResumesIt() {
        viewModel.setPaused(true)
        assertFalse(pet.running)
        viewModel.feed()
        assertTrue(pet.running)
        assertEquals<List<PetInput>>(listOf(PetInput.Feed), pet.inputs)
    }

    @Test
    fun pausingClosesEveryWindowAndOpensNone() {
        viewModel.showSettings(true)
        viewModel.setPaused(true)
        viewModel.showDebug(true)
        viewModel.openMenu(Point(0.0, 0.0))
        assertEquals(AppUiState(paused = true), viewModel.state.value)
    }

    @Test
    fun quietModeLeavesWindowsAlone() {
        pet.snapshot.value = pet.snapshot.value.copy(quiet = true)
        viewModel.showSettings(true)
        assertEquals(AppUiState(settingsOpen = true), viewModel.state.value)
    }

    @Test
    fun leavingTheHouseKeepsTheMoodOfThePetNowUnderThePointer() {
        viewModel.hover(HoverTarget.HOUSE)
        viewModel.hover(HoverTarget.PET)
        viewModel.unhover(HoverTarget.HOUSE)
        assertEquals(HoverTarget.PET, viewModel.state.value.hovered)
        viewModel.unhover(HoverTarget.PET)
        assertEquals(null, viewModel.state.value.hovered)
    }

    @Test
    fun quittingSavesBeforeExiting() {
        var exited = false
        viewModel.quit { exited = !pet.running }
        assertTrue(exited)
    }
}

class SettingsViewModelTest {
    private val repository = object : SettingsRepository {
        override val settings = MutableStateFlow(Settings())
        override suspend fun update(transform: (Settings) -> Settings) {
            settings.value = transform(settings.value)
        }
    }
    private val input = object : InputSensor {
        override val typingPermission = MutableStateFlow(PermissionStatus.GRANTED)
        override fun cursorPosition(): Point? = null
        override fun cursor(hz: Int) = MutableStateFlow(Point(0.0, 0.0))
        override fun keystrokeCount(): Long? = null
        override fun idleTime() = Duration.ZERO
    }

    private val noWeather = object : WeatherService {
        override suspend fun report() = WeatherReport.NoCity
    }

    private val silence = object : TextToSpeech {
        override suspend fun voices() = listOf("Luciana")
        override suspend fun speak(parts: List<SpokenPart>, voice: String) = Unit
        override fun pause() = Unit
        override fun resume() = Unit
        override fun stop() = Unit
    }

    private val login = object : LoginItem {
        override val available = true
        var enabled = false
        override fun isEnabled() = enabled
        override fun setEnabled(enabled: Boolean): Boolean {
            this.enabled = enabled
            return true
        }
    }

    @Test
    fun openAtLoginIsOnByDefaultAndStaysOffOnceTurnedOff() = runBlocking {
        applyOpenAtLoginDefault(repository, login)
        assertEquals(true, login.enabled)
        login.setEnabled(false)
        applyOpenAtLoginDefault(repository, login)
        assertEquals(false, login.enabled)
    }

    @Test
    fun claudeStartsOnOnlyWhenInstalledAndNothingWasPicked() = runBlocking {
        var path: String? = null
        val locator = object : ExecutableLocator {
            override suspend fun find(name: String) = path
        }
        applyAiDefault(repository, locator)
        assertEquals(AiProvider.NONE, repository.settings.value.aiProvider)
        path = "/bin/claude"
        applyAiDefault(repository, locator)
        assertEquals(AiProvider.CLAUDE_CODE, repository.settings.value.aiProvider)
        repository.update { it.copy(aiProvider = AiProvider.NONE) }
        applyAiDefault(repository, locator)
        assertEquals(AiProvider.NONE, repository.settings.value.aiProvider)
    }

    @Test
    fun openAtLoginFollowsTheSystem() {
        val viewModel = SettingsViewModel(repository, input, silence, noWeather, login, CoroutineScope(Dispatchers.Unconfined))
        assertEquals(false, viewModel.openAtLogin.value)
        viewModel.setOpenAtLogin(true)
        assertEquals(true, viewModel.openAtLogin.value)
    }

    @Test
    fun recordsAShortcutAndRefusesBadOrRepeatedOnes() {
        val viewModel = SettingsViewModel(repository, input, silence, noWeather, login, CoroutineScope(Dispatchers.Unconfined))
        viewModel.record(HotkeySlot.TALK)
        viewModel.capture(Hotkey(emptySet(), HotkeyKey.A))
        viewModel.capture(Hotkey.PAUSE_SPEECH)
        assertEquals(HotkeySlot.TALK, viewModel.recording.value)
        assertEquals(Hotkey.TALK, viewModel.state.value.hotkey)
        val chosen = hotkeyOf(Key.K, control = true, option = true, shift = false, command = false)!!
        viewModel.capture(chosen)
        assertEquals(chosen, viewModel.state.value.hotkey)
        assertEquals(null, viewModel.recording.value)
        assertEquals(null, viewModel.hotkeyProblem.value)
    }

    @Test
    fun everyShortcutKeyCanBePressed() {
        assertEquals("⌥ ↓", hotkeyOf(Key.DirectionDown, false, true, false, false)!!.label)
        assertEquals("⌘ 9", hotkeyOf(Key.Nine, false, false, false, true)!!.label)
        assertEquals(null, hotkeyOf(Key.ShiftLeft, false, false, true, false))
    }

    @Test
    fun changesArePersisted() {
        val viewModel = SettingsViewModel(repository, input, silence, noWeather, login, CoroutineScope(Dispatchers.Unconfined))
        viewModel.change { it.copy(species = SpeciesId.CAT) }
        assertEquals(SpeciesId.CAT, viewModel.state.value.species)
    }
}

class GeometryTest {
    private val meta = ClasspathSpriteAssets().pet(SpeciesId.DUCK).meta
    private val screen = Rect(0.0, 25.0, 1440.0, 875.0)

    @Test
    fun feetTouchTheGroundAndTheWindowOnlyGrowsForEffects() {
        val plain = petBounds(snapshot, meta)
        val raining = petBounds(snapshot.copy(effect = Effect.RAIN), meta)
        assertEquals(Rectangle(452, 810, 96, 96), plain)
        assertEquals(plain.y - 60, raining.y)
        assertEquals(plain.height + 60, raining.height)
    }

    @Test
    fun panelOpensTowardTheMiddleAndStaysOnScreen() {
        val right = panelBounds(Rectangle(1340, 800, 96, 96), 340, 380, screen)
        val left = panelBounds(Rectangle(0, 800, 96, 96), 340, 380, screen)
        assertTrue(right.x + right.width <= 1340)
        assertTrue(left.x >= 96)
        assertTrue(right.y + right.height <= 900)
    }
}
