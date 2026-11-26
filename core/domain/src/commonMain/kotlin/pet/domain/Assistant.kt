package pet.domain

enum class InputSource { TEXT, VOICE }

data class Persona(val name: String, val species: SpeciesId, val mood: Mood)

data class BrainRequest(
    val text: String,
    val source: InputSource,
    val persona: Persona,
    val memories: List<Memory> = emptyList(),
    /** Earlier messages of the same conversation, oldest first. */
    val history: List<ChatMessage> = emptyList(),
)

enum class FileOpKind { DELETE, MOVE, WRITE }

sealed interface AssistantAction {
    val destructive: Boolean

    data class OpenApp(val name: String) : AssistantAction {
        override val destructive = false
    }

    /** A web page for the default browser. Executors only accept http and https. */
    data class OpenUrl(val url: String) : AssistantAction {
        override val destructive = false
    }

    data class FileOperation(
        val kind: FileOpKind,
        val path: String,
        val destination: String? = null,
        val content: String? = null,
    ) : AssistantAction {
        override val destructive = true
    }
}

sealed interface BrainResult {
    data class Reply(
        val text: String,
        val moodHint: Mood? = null,
        val speak: Boolean = true,
        val action: AssistantAction? = null,
        val event: PetEvent? = null,
    ) : BrainResult

    data class NeedsConfirmation(val action: AssistantAction, val summary: String) : BrainResult

    data class Failed(val reason: String) : BrainResult
}

/** Returning null means "I don't know", passing the request to the next brain. */
interface Brain {
    val id: String
    suspend fun handle(request: BrainRequest): BrainResult?
}

data class ChainOutcome(val result: BrainResult, val brainId: String?)

interface BrainRouter {
    suspend fun route(request: BrainRequest): ChainOutcome
}

data class ActionOutcome(val success: Boolean, val message: String)

interface ActionExecutor {
    suspend fun execute(action: AssistantAction): ActionOutcome
}

interface ConversationUseCase {
    suspend fun send(text: String, source: InputSource, history: List<ChatMessage> = emptyList()): BrainResult
    suspend fun confirm(action: AssistantAction): BrainResult
    suspend fun reject(action: AssistantAction): BrainResult
}
