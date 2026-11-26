package pet.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration

sealed interface SpeechEvent {
    data class Partial(val text: String) : SpeechEvent
    data class Final(val text: String) : SpeechEvent
    data class Error(val reason: String) : SpeechEvent
}

interface SpeechToText {
    /** Cancelling the collection aborts recognition. */
    fun listen(locale: String): Flow<SpeechEvent>
    /** Stops capturing audio so that the running [listen] emits its final result. */
    fun finish()
}

/** A stretch of something read aloud: either words for the voice or an animal's own sound. */
sealed interface SpokenPart {
    data class Words(val text: String) : SpokenPart
    data class Call(val species: SpeciesId) : SpokenPart
}

interface TextToSpeech {
    /** Brazilian Portuguese voices installed on this machine, best quality first. */
    suspend fun voices(): List<String>
    /**
     * Says [parts] in order, with no pause between the words and the calls among them. A blank or missing
     * [voice] picks the best one installed.
     */
    suspend fun speak(parts: List<SpokenPart>, voice: String = "")
    /** Holds the current [speak] where it is, until [resume]. Each new [speak] starts unpaused. */
    fun pause()
    fun resume()
    fun stop()
}

interface PetSounds {
    /**
     * Plays the animal's own call and returns when it ends. Cancelling stops it. [volume] goes from 0 to 1,
     * the recording's own loudness.
     */
    suspend fun play(species: SpeciesId, volume: Double = 1.0)
}

interface WakeWordDetector {
    fun detections(): Flow<Unit>
}

enum class QuietReason { FULLSCREEN_APP, DO_NOT_DISTURB, SCREEN_SHARING }

interface ScreenSensor {
    /** Visible area of the main screen, excluding menu bar and Dock. */
    fun visibleArea(): Rect
    /** Where the pet lives: like [visibleArea], but reaching the bottom edge of the screen, over the Dock. */
    fun walkArea(): Rect
    /** The Dock when it is showing along the bottom edge, so the pet can climb it. */
    fun dockArea(): Rect?
    fun quietReasons(): Set<QuietReason>
}

enum class PermissionStatus { GRANTED, DENIED, UNKNOWN }

interface InputSensor {
    val typingPermission: StateFlow<PermissionStatus>
    fun cursorPosition(): Point?
    /** Cold: the cursor is only sampled while someone is collecting. */
    fun cursor(hz: Int = 20): Flow<Point>
    /** Running count of key presses. Never exposes which keys. */
    fun keystrokeCount(): Long?
    fun idleTime(): Duration
}

interface WindowSensor {
    fun focusedWindow(): Rect?
}

interface CaretSensor {
    fun caretBounds(): Rect?
}

enum class HotkeyEvent { PRESSED, RELEASED }

interface GlobalHotkeys {
    /** The combination is only taken over while collected. */
    fun events(hotkey: Hotkey): Flow<HotkeyEvent>
    /** Presses of the combination that pauses the speech, taken over only while collected. */
    fun pauseSpeech(hotkey: Hotkey): Flow<Unit>
}

interface Notifier {
    suspend fun notify(title: String, body: String)
}

/** Native window tweaks, addressed by the window title. */
interface OverlayWindowStyler {
    fun makeOverlay(windowTitle: String, level: Int)
}

/** Whether the system opens the app by itself when the user logs in. */
interface LoginItem {
    /** False when there is no installed app to open, as when running from Gradle. */
    val available: Boolean
    fun isEnabled(): Boolean
    /** False when the system refused the change. */
    fun setEnabled(enabled: Boolean): Boolean
}

interface AppActivator {
    fun activate()
    fun deactivate()
}

data class ProcessRequest(
    val command: List<String>,
    val stdin: String? = null,
    val timeout: Duration,
    val workingDirectory: String? = null,
    val unsetEnvironment: Set<String> = emptySet(),
)

data class ProcessOutput(val exitCode: Int, val stdout: String, val stderr: String, val timedOut: Boolean = false)

interface ProcessRunner {
    suspend fun run(request: ProcessRequest): ProcessOutput
}

interface ExecutableLocator {
    /** Absolute path of a command line tool, or null when it isn't installed. */
    suspend fun find(name: String): String?
}
