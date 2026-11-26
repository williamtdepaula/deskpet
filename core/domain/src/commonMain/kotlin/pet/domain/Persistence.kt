package pet.domain

import kotlinx.coroutines.flow.StateFlow

data class Memory(val id: Long, val content: String, val tags: Set<String>, val createdAt: Timestamp)

data class RequestLogEntry(
    val text: String,
    val brainId: String?,
    val action: String?,
    val success: Boolean,
    val at: Timestamp,
)

enum class Corner { LEFT, RIGHT }

/** The AI behind the assistant. [NONE] leaves only the pet: no chat, no voice, no commands. */
enum class AiProvider { NONE, CLAUDE_CODE }

data class Settings(
    val species: SpeciesId = SpeciesId.DUCK,
    val petName: String = "Bolota",
    /** Size level, within [SIZE_LEVELS]. */
    val scale: Int = 2,
    val homeCorner: Corner = Corner.RIGHT,
    /** Held to talk, tapped to close the chat. */
    val hotkey: Hotkey = Hotkey.TALK,
    /** Pauses and resumes the speech; only taken over while the pet is speaking. */
    val pauseHotkey: Hotkey = Hotkey.PAUSE_SPEECH,
    val voiceEnabled: Boolean = true,
    /** Blank picks the best installed voice. */
    val voiceName: String = "",
    /** Quacks, barks and meows out of the blue, apart from spoken answers. */
    val animalSounds: Boolean = true,
    val specialEventsFrequency: Double = 0.5,
    val autoQuiet: Boolean = true,
    /** Starts on when its command is found on the computer, unless the user has already picked. */
    val aiProvider: AiProvider = AiProvider.NONE,
    val claudeModel: String = "haiku",
    /** Each message goes to the brain on its own, without the earlier ones, which saves tokens. */
    val forgetHistory: Boolean = false,
    /** Where to check the weather, as "City" or "City, State". Blank turns the weather off. */
    val city: String = "",
    /** Opening at login is switched on once; after that only the user changes it. */
    val openAtLoginApplied: Boolean = false,
    /** Set once [aiProvider] was picked, by the user or by finding the AI installed; it is not changed by itself again. */
    val aiProviderDecided: Boolean = false,
) {
    val assistantEnabled: Boolean get() = aiProvider != AiProvider.NONE
}

val SIZE_LEVELS = 1..3

/** Every model is drawn 30% smaller than its nominal size level. */
const val MODEL_SHRINK = 0.7

/** Screen pixels per sprite pixel at the chosen size level. */
val Settings.pixelScale: Double get() = scale * MODEL_SHRINK

data class ChatMessage(val fromUser: Boolean, val text: String)

data class ChatSession(val id: Long, val title: String, val updatedAt: Timestamp)

interface ChatRepository {
    /** Most recently used first. */
    suspend fun sessions(): List<ChatSession>
    suspend fun create(title: String): Long
    suspend fun messages(sessionId: Long): List<ChatMessage>
    suspend fun append(sessionId: Long, message: ChatMessage)
    suspend fun delete(sessionId: Long)
}

interface PetStateRepository {
    suspend fun load(): PetState?
    suspend fun save(state: PetState)
}

interface MemoryRepository {
    suspend fun save(content: String, tags: Set<String> = emptySet())
    suspend fun search(query: String, limit: Int): List<Memory>
}

interface RequestLogRepository {
    suspend fun append(entry: RequestLogEntry)
}

interface SettingsRepository {
    val settings: StateFlow<Settings>
    suspend fun update(transform: (Settings) -> Settings)
}

/** Reserved for vector search over memories. */
interface Embedder {
    suspend fun embed(text: String): FloatArray
}
