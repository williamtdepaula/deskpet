package pet.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pet.domain.AssistantAction
import pet.domain.BrainResult
import pet.domain.ChatMessage
import pet.domain.ChatRepository
import pet.domain.ChatSession
import pet.domain.ConversationPhase
import pet.domain.ConversationUseCase
import pet.domain.Hotkey
import pet.domain.InputSource
import pet.domain.PetEvent
import pet.domain.PetInput
import pet.domain.PetRuntime
import pet.domain.PetSounds
import pet.domain.SettingsRepository
import pet.domain.SpeciesId
import pet.domain.SpeechEvent
import pet.domain.SpeechToText
import pet.domain.SpokenPart
import pet.domain.TextToSpeech
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

data class Bubble(val preview: String, val truncated: Boolean)

data class PendingAction(val action: AssistantAction, val summary: String)

data class ChatUiState(
    val petName: String = "",
    val panelOpen: Boolean = false,
    val voiceEnabled: Boolean = true,
    val input: String = "",
    val listening: Boolean = false,
    val thinking: Boolean = false,
    val messages: List<ChatMessage> = emptyList(),
    val sessions: List<ChatSession> = emptyList(),
    /** Null while the conversation is new and nothing was said in it. */
    val sessionId: Long? = null,
    val showingSessions: Boolean = false,
    val bubble: Bubble? = null,
    /** An answer is being read aloud, so it can be paused. */
    val speaking: Boolean = false,
    val paused: Boolean = false,
    val pauseHotkey: String = Hotkey.PAUSE_SPEECH.label,
    val pending: PendingAction? = null,
)

const val BUBBLE_LIMIT = 160
private const val TITLE_LIMIT = 32

fun bubbleFor(text: String): Bubble {
    if (text.length <= BUBBLE_LIMIT) return Bubble(text, truncated = false)
    val cut = text.take(BUBBLE_LIMIT)
    val atWord = cut.substringBeforeLast(' ', cut).trimEnd(',', '.', ';', ':', ' ', '\n')
    return Bubble("$atWord…", truncated = true)
}

class ChatViewModel(
    private val conversation: ConversationUseCase,
    private val speechToText: SpeechToText,
    private val textToSpeech: TextToSpeech,
    private val pet: PetRuntime,
    private val settings: SettingsRepository,
    private val petSounds: PetSounds,
    private val chats: ChatRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        settings.settings.value.let {
            ChatUiState(petName = it.petName, voiceEnabled = it.voiceEnabled, pauseHotkey = it.pauseHotkey.label)
        },
    )
    val state: StateFlow<ChatUiState> = mutableState.asStateFlow()

    private var listening: Job? = null
    private var thinking: Job? = null
    private var talking: Job? = null
    /** The animal's own sound while an answer plays it, so muting can cut it short. */
    private var calling: Job? = null
    /** The first answer of each conversation always opens with the animal's call. */
    private var greetingDue = true
    private var bubbleTimer: Job? = null

    init {
        viewModelScope.launch {
            pet.snapshot.map { it.paused }.distinctUntilChanged().collect { paused -> if (paused) putAway() }
        }
        viewModelScope.launch {
            pet.snapshot.map { it.quiet }.distinctUntilChanged().collect { quiet -> if (quiet) mute() }
        }
        viewModelScope.launch {
            // Turning the AI off puts away everything the assistant had going on.
            settings.settings.map { it.assistantEnabled }.distinctUntilChanged().drop(1).collect { enabled ->
                if (!enabled) dismissAssistant()
            }
        }
        viewModelScope.launch {
            val sessions = chats.sessions()
            val latest = sessions.firstOrNull()
            val messages = latest?.let { chats.messages(it.id) }.orEmpty()
            mutableState.update {
                // Whoever already started talking keeps the new conversation.
                if (it.messages.isNotEmpty()) it.copy(sessions = sessions)
                else it.copy(sessions = sessions, sessionId = latest?.id, messages = messages)
            }
        }
        viewModelScope.launch {
            settings.settings.collect { configured ->
                // Muting here or in the settings screen also cuts off what is being said.
                if (state.value.voiceEnabled && !configured.voiceEnabled) textToSpeech.stop()
                mutableState.update {
                    it.copy(
                        petName = configured.petName,
                        voiceEnabled = configured.voiceEnabled,
                        pauseHotkey = configured.pauseHotkey.label,
                    )
                }
            }
        }
    }

    fun openPanel() {
        if (isPaused() || !assistantEnabled()) return
        dismissBubble()
        mutableState.update { it.copy(panelOpen = true) }
        if (!isBusy()) rest()
    }

    fun closePanel() {
        cancelListening()
        greetingDue = true
        mutableState.update { it.copy(panelOpen = false) }
        if (!isBusy()) rest()
    }

    fun togglePanel() = if (state.value.panelOpen) closePanel() else openPanel()

    /** A tap on the hotkey only puts the panel away; opening it takes a click. */
    fun dismissPanel() {
        if (state.value.panelOpen) closePanel()
    }

    fun toggleSessions() = mutableState.update { it.copy(showingSessions = !it.showingSessions) }

    fun newSession() = switchTo(null)

    fun openSession(id: Long) = switchTo(id)

    fun deleteSession(id: Long) {
        if (state.value.thinking) return
        viewModelScope.launch {
            chats.delete(id)
            val sessions = chats.sessions()
            mutableState.update { it.copy(sessions = sessions) }
            if (state.value.sessionId == id) {
                switchTo(null)
                mutableState.update { it.copy(showingSessions = true) }
            }
        }
    }

    /** A conversation waiting for an answer stays open until it arrives. */
    private fun switchTo(id: Long?) {
        if (state.value.thinking) return
        cancelListening()
        stopTalking()
        dismissBubble()
        viewModelScope.launch {
            val messages = id?.let { chats.messages(it) }.orEmpty()
            greetingDue = true
            mutableState.update {
                it.copy(sessionId = id, messages = messages, pending = null, input = "", showingSessions = false)
            }
            rest()
        }
    }

    fun toggleVoice() {
        viewModelScope.launch { settings.update { it.copy(voiceEnabled = !it.voiceEnabled) } }
    }

    fun togglePause() {
        if (!state.value.speaking) return
        val pause = !state.value.paused
        if (pause) textToSpeech.pause() else textToSpeech.resume()
        mutableState.update { it.copy(paused = pause) }
        // A paused pet waits where it is instead of moving its beak.
        pet.send(PetInput.Conversation(if (pause) ConversationPhase.ATTENTIVE else ConversationPhase.TALKING))
    }

    fun onInput(text: String) = mutableState.update { it.copy(input = text) }

    fun submit() {
        cancelListening()
        send(state.value.input, InputSource.TEXT)
    }

    fun toggleMicrophone() = if (state.value.listening) stopListening() else startListening()

    fun startListening() {
        if (isPaused() || !assistantEnabled() || state.value.listening || state.value.thinking) return
        stopTalking()
        dismissBubble()
        // Talking never opens the panel: the pet shows it is listening and answers in a bubble.
        mutableState.update { it.copy(listening = true, input = "") }
        pet.send(PetInput.Conversation(ConversationPhase.LISTENING))
        listening = viewModelScope.launch {
            speechToText.listen(LOCALE).collect(::onSpeech)
        }
    }

    /** Ends the capture; what was heard is then sent. */
    fun stopListening() {
        if (state.value.listening) speechToText.finish()
    }

    fun confirm() = resolve { conversation.confirm(it) }

    fun reject() = resolve { conversation.reject(it) }

    fun expand() = openPanel()

    fun dismissBubble() {
        bubbleTimer?.cancel()
        mutableState.update { it.copy(bubble = null) }
    }

    private fun onSpeech(event: SpeechEvent) {
        if (!state.value.listening) return
        when (event) {
            is SpeechEvent.Partial -> onInput(event.text)
            is SpeechEvent.Final -> {
                mutableState.update { it.copy(listening = false, input = "") }
                if (event.text.isBlank()) rest() else send(event.text, InputSource.VOICE)
            }
            is SpeechEvent.Error -> {
                mutableState.update { it.copy(listening = false) }
                show(BrainResult.Failed(event.reason))
            }
        }
    }

    private fun send(text: String, source: InputSource) {
        val request = text.trim()
        if (request.isEmpty() || state.value.thinking || !assistantEnabled()) return
        stopTalking()
        dismissBubble()
        mutableState.update {
            it.copy(
                input = "",
                thinking = true,
                pending = null,
                showingSessions = false,
                messages = it.messages + ChatMessage(fromUser = true, request),
            )
        }
        pet.send(PetInput.Conversation(ConversationPhase.THINKING))
        val history = state.value.messages.dropLast(1)
        thinking = viewModelScope.launch {
            remember(ChatMessage(fromUser = true, request))
            show(attempt { conversation.send(request, source, history) })
        }
    }

    private fun resolve(operation: suspend (AssistantAction) -> BrainResult) {
        val pending = state.value.pending ?: return
        mutableState.update { it.copy(pending = null, thinking = true) }
        thinking = viewModelScope.launch { show(attempt { operation(pending.action) }) }
    }

    private suspend fun attempt(operation: suspend () -> BrainResult): BrainResult = try {
        operation()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        BrainResult.Failed(error.message ?: "Algo deu errado.")
    }

    private fun show(result: BrainResult) {
        mutableState.update { it.copy(thinking = false) }
        when (result) {
            is BrainResult.Reply -> reply(result)
            is BrainResult.NeedsConfirmation -> {
                mutableState.update { it.copy(pending = PendingAction(result.action, result.summary)) }
                askForConfirmation()
                rest()
            }
            is BrainResult.Failed -> {
                say(result.reason)
                pet.send(PetInput.Conversation(resting(), confused = true))
            }
        }
    }

    private fun reply(reply: BrainResult.Reply) {
        reply.moodHint?.let { pet.send(PetInput.Event(PetEvent.MoodHint(it))) }
        reply.event?.let { pet.send(PetInput.Event(it)) }
        val text = if (greetingDue) greeted(reply.text, settings.settings.value.species) else reply.text
        greetingDue = false
        say(text)
        // An answer that arrives while paused is only kept in the conversation.
        if (isPaused()) return rest()
        pet.send(PetInput.Conversation(ConversationPhase.TALKING))
        talking = viewModelScope.launch {
            voice(reply, text)
            rest()
        }
    }

    /**
     * The animal's own sound takes the place of every "quack", "au au" or "miau". Without narration it is still
     * heard, once.
     */
    private suspend fun voice(reply: BrainResult.Reply, text: String) {
        val configured = settings.settings.value
        val parts = spokenParts(text, configured.species)
        val narrated = reply.speak && configured.voiceEnabled && !isQuiet()
        if (narrated && parts.any { it is SpokenPart.Words }) {
            mutableState.update { it.copy(speaking = true, paused = false) }
            attempt { textToSpeech.speak(parts, configured.voiceName); reply }
            mutableState.update { it.copy(speaking = false, paused = false) }
            return
        }
        coroutineScope {
            if (!isQuiet() && parts.any { it is SpokenPart.Call }) {
                calling = launch { play(configured.species) }
            }
            if (!narrated) delay(readingTime(text))
        }
    }

    /** A missing or broken recording must not break the answer. */
    private suspend fun play(species: SpeciesId) {
        runCatching { petSounds.play(species) }.onFailure { if (it is CancellationException) throw it }
    }

    /** Saves [message] in the open conversation, creating it on the first one. */
    private suspend fun remember(message: ChatMessage) {
        // Only the user starts a conversation: a lone microphone error is not worth keeping.
        if (state.value.sessionId == null && !message.fromUser) return
        val id = state.value.sessionId ?: chats.create(titleFor(message.text)).also { created ->
            mutableState.update { it.copy(sessionId = created) }
        }
        chats.append(id, message)
        val sessions = chats.sessions()
        mutableState.update { it.copy(sessions = sessions) }
    }

    private fun titleFor(text: String): String {
        val line = text.lineSequence().first()
        return if (line.length <= TITLE_LIMIT) line else line.take(TITLE_LIMIT).trimEnd() + "…"
    }

    private fun say(text: String) {
        val message = ChatMessage(fromUser = false, text)
        mutableState.update { it.copy(messages = it.messages + message) }
        viewModelScope.launch { remember(message) }
        if (state.value.panelOpen || isPaused()) return
        mutableState.update { it.copy(bubble = bubbleFor(text)) }
        bubbleTimer?.cancel()
        bubbleTimer = viewModelScope.launch {
            delay(readingTime(text) + BUBBLE_EXTRA)
            // The bubble holds the pause button, so it stays as long as there is something to pause.
            if (state.value.speaking) {
                state.first { !it.speaking }
                delay(BUBBLE_EXTRA)
            }
            mutableState.update { it.copy(bubble = null) }
        }
    }

    /** With the panel closed, a bubble that stays until clicked points to the question waiting there. */
    private fun askForConfirmation() {
        if (state.value.panelOpen || isPaused()) return
        bubbleTimer?.cancel()
        mutableState.update { it.copy(bubble = Bubble(CONFIRMATION_HINT, truncated = true)) }
    }

    /** Cuts off whatever can be heard, leaving the answer on screen for as long as it takes to read. */
    private fun mute() {
        calling?.cancel()
        if (!state.value.speaking) return
        stopTalking()
        rest()
    }

    /** Takes the assistant off the screen: nothing is heard, shown or listened to. */
    private fun putAway() {
        stopTalking()
        dismissBubble()
        closePanel()
        mutableState.update { it.copy(showingSessions = false) }
    }

    private fun isQuiet() = pet.snapshot.value.quiet

    private fun isPaused() = pet.snapshot.value.paused

    private fun assistantEnabled() = settings.settings.value.assistantEnabled

    /** An answer still on its way is dropped, which also ends the process asking for it. */
    private fun dismissAssistant() {
        thinking?.cancel()
        mutableState.update { it.copy(thinking = false, pending = null, input = "") }
        putAway()
    }

    private fun cancelListening() {
        if (!state.value.listening) return
        listening?.cancel()
        mutableState.update { it.copy(listening = false) }
    }

    private fun stopTalking() {
        talking?.cancel()
        textToSpeech.stop()
        mutableState.update { it.copy(speaking = false, paused = false) }
    }

    private fun isBusy() = state.value.listening || state.value.thinking || talking?.isActive == true

    private fun resting() = if (state.value.panelOpen) ConversationPhase.ATTENTIVE else ConversationPhase.IDLE

    private fun rest() = pet.send(PetInput.Conversation(resting()))

    private fun readingTime(text: String): Duration = (text.length * 45).milliseconds.coerceIn(2.seconds, 15.seconds)

    private companion object {
        const val LOCALE = "pt-BR"
        const val CONFIRMATION_HINT = "Preciso da sua confirmação. Clique aqui."
        val BUBBLE_EXTRA = 4.seconds
    }
}
