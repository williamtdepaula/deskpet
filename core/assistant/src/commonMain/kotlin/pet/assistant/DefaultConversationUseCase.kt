package pet.assistant

import pet.domain.ActionExecutor
import pet.domain.AssistantAction
import pet.domain.BrainRequest
import pet.domain.BrainResult
import pet.domain.BrainRouter
import pet.domain.ChatMessage
import pet.domain.Clock
import pet.domain.ConversationUseCase
import pet.domain.FileOpKind
import pet.domain.InputSource
import pet.domain.MemoryRepository
import pet.domain.Persona
import pet.domain.PetEvent
import pet.domain.PetInput
import pet.domain.PetRuntime
import pet.domain.RequestLogEntry
import pet.domain.RequestLogRepository
import pet.domain.SettingsRepository

class DefaultConversationUseCase(
    private val router: BrainRouter,
    private val executor: ActionExecutor,
    private val memories: MemoryRepository,
    private val log: RequestLogRepository,
    private val settings: SettingsRepository,
    private val pet: PetRuntime,
    private val clock: Clock,
) : ConversationUseCase {
    override suspend fun send(text: String, source: InputSource, history: List<ChatMessage>): BrainResult {
        val configured = settings.settings.value
        val persona = Persona(configured.petName, configured.species, pet.snapshot.value.mood)
        val earlier = if (configured.forgetHistory) emptyList() else history
        val request = BrainRequest(text, source, persona, memories.search(text, MEMORY_LIMIT), earlier)
        val outcome = router.route(request)
        val result = guard(outcome.result)
        record(text, outcome.brainId, result.actionName(), result !is BrainResult.Failed)
        return result
    }

    override suspend fun confirm(action: AssistantAction): BrainResult {
        val outcome = executor.execute(action)
        record(describe(action), CONFIRMATION, action.name(), outcome.success)
        return if (outcome.success) BrainResult.Reply(outcome.message) else BrainResult.Failed(outcome.message)
    }

    override suspend fun reject(action: AssistantAction): BrainResult {
        record(describe(action), CONFIRMATION, action.name(), false)
        return BrainResult.Reply("Tudo bem, não mexi em nada.", speak = false)
    }

    /** The single gate for actions: destructive ones never run without confirmation. */
    private suspend fun guard(result: BrainResult): BrainResult {
        if (result is BrainResult.Failed) pet.send(PetInput.Event(PetEvent.TaskFailed))
        if (result !is BrainResult.Reply) return result
        val action = result.action ?: return result
        if (action.destructive) return BrainResult.NeedsConfirmation(action, describe(action))
        val outcome = executor.execute(action)
        return if (outcome.success) result else BrainResult.Failed(outcome.message)
    }

    private fun describe(action: AssistantAction): String = when (action) {
        is AssistantAction.OpenApp -> "Abrir ${action.name}"
        is AssistantAction.OpenUrl -> "Abrir ${action.url}"
        is AssistantAction.FileOperation -> when (action.kind) {
            FileOpKind.DELETE -> "Mover para o Lixo: ${action.path}"
            FileOpKind.MOVE -> "Mover ${action.path}\npara ${action.destination}"
            FileOpKind.WRITE -> "Gravar o arquivo ${action.path}\ncom este conteúdo:\n${action.content.orEmpty().take(PREVIEW)}"
        }
    }

    private fun AssistantAction.name(): String = when (this) {
        is AssistantAction.OpenApp -> "open_app"
        is AssistantAction.OpenUrl -> "open_url"
        is AssistantAction.FileOperation -> "file_${kind.name.lowercase()}"
    }

    private fun BrainResult.actionName(): String? = when (this) {
        is BrainResult.Reply -> action?.name()
        is BrainResult.NeedsConfirmation -> action.name()
        is BrainResult.Failed -> null
    }

    private suspend fun record(text: String, brainId: String?, action: String?, success: Boolean) {
        log.append(RequestLogEntry(text, brainId, action, success, clock.now()))
    }

    private companion object {
        const val MEMORY_LIMIT = 8
        const val PREVIEW = 400
        const val CONFIRMATION = "confirmation"
    }
}
