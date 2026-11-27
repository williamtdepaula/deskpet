package pet.feature.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import pet.domain.AiProvider
import pet.domain.Animation
import pet.domain.AssistantAction
import pet.domain.BehaviorId
import pet.domain.Body
import pet.domain.BrainResult
import pet.domain.ChatMessage
import pet.domain.ChatRepository
import pet.domain.ChatSession
import pet.domain.ConversationPhase
import pet.domain.ConversationUseCase
import pet.domain.HotkeyEvent
import pet.domain.InputSource
import pet.domain.Mood
import pet.domain.Needs
import pet.domain.PetEvent
import pet.domain.PetInput
import pet.domain.PetRuntime
import pet.domain.PetSounds
import pet.domain.PetSnapshot
import pet.domain.Point
import pet.domain.Settings
import pet.domain.SettingsRepository
import pet.domain.SpeciesId
import pet.domain.SpeechEvent
import pet.domain.SpeechToText
import pet.domain.SpokenPart
import pet.domain.TextToSpeech
import pet.domain.Timestamp
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

private class FakeConversation : ConversationUseCase {
    var result: BrainResult = BrainResult.Reply("Oi!")
    val sent = mutableListOf<Pair<String, InputSource>>()
    val confirmed = mutableListOf<AssistantAction>()
    val histories = mutableListOf<List<ChatMessage>>()
    override suspend fun send(text: String, source: InputSource, history: List<ChatMessage>): BrainResult {
        histories += history
        sent += text to source
        return result
    }
    override suspend fun confirm(action: AssistantAction): BrainResult {
        confirmed += action
        return BrainResult.Reply("Feito")
    }
    override suspend fun reject(action: AssistantAction) = BrainResult.Reply("Ok")
}

private class FakeSpeech : SpeechToText {
    val events = Channel<SpeechEvent>(Channel.UNLIMITED)
    var finished = false
    override fun listen(locale: String): Flow<SpeechEvent> = events.receiveAsFlow()
    override fun finish() {
        finished = true
    }
}

private class FakeVoice : TextToSpeech {
    val said = mutableListOf<List<SpokenPart>>()
    val spoken get() = said.flatten().filterIsInstance<SpokenPart.Words>().map { it.text }
    override suspend fun voices() = emptyList<String>()
    override suspend fun speak(parts: List<SpokenPart>, voice: String) {
        said += parts
        finishing?.await()
    }
    /** Set to keep the voice talking until it is completed. */
    var finishing: CompletableDeferred<Unit>? = null
    var paused = false
    override fun pause() {
        paused = true
    }
    override fun resume() {
        paused = false
    }
    var stops = 0
    override fun stop() {
        stops++
    }
}

private class FakePet : PetRuntime {
    val inputs = mutableListOf<PetInput>()
    override val snapshot = MutableStateFlow(
        PetSnapshot(
            Body(Point(0.0, 0.0)), Animation.IDLE, null, BehaviorId.IDLE, Mood.HAPPY, Needs.INITIAL,
            SpeciesId.DUCK, 3.0, 0.0, 0.0,
        ),
    )
    override fun send(input: PetInput) {
        inputs += input
    }
    override fun advance(dt: Duration) = Unit
    override fun start() = Unit
    override suspend fun stop() = Unit
}

private class FakeSettings : SettingsRepository {
    override val settings = MutableStateFlow(Settings(aiProvider = AiProvider.CLAUDE_CODE))
    override suspend fun update(transform: (Settings) -> Settings) {
        settings.value = transform(settings.value)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class FakeSounds : PetSounds {
    val played = mutableListOf<SpeciesId>()
    override suspend fun play(species: SpeciesId, volume: Double) {
        played += species
    }
}

private class FakeChats : ChatRepository {
    private val titles = linkedMapOf<Long, String>()
    private val stored = mutableMapOf<Long, List<ChatMessage>>()
    private var lastId = 0L
    override suspend fun sessions() = titles.entries.reversed().map { ChatSession(it.key, it.value, Timestamp(0)) }
    override suspend fun create(title: String) = (++lastId).also { titles[it] = title }
    override suspend fun messages(sessionId: Long) = stored[sessionId].orEmpty()
    override suspend fun append(sessionId: Long, message: ChatMessage) {
        stored[sessionId] = stored[sessionId].orEmpty() + message
        // Using a conversation moves it to the front.
        titles.remove(sessionId)?.let { titles[sessionId] = it }
    }
    override suspend fun delete(sessionId: Long) {
        titles -= sessionId
        stored -= sessionId
    }
}

class ChatViewModelTest {
    private val duck = SpokenPart.Call(SpeciesId.DUCK)
    private val chats = FakeChats()
    private val sounds = FakeSounds()
    private val dispatcher = StandardTestDispatcher()
    private val conversation = FakeConversation()
    private val speech = FakeSpeech()
    private val voice = FakeVoice()
    private val pet = FakePet()
    private val settings = FakeSettings()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = ChatViewModel(conversation, speech, voice, pet, settings, sounds, chats)

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) { block() }

    @Test
    fun withoutAnAiTheChatAndTheMicrophoneStayClosed() = test {
        settings.update { it.copy(aiProvider = AiProvider.NONE) }
        val chat = viewModel()
        chat.togglePanel()
        chat.startListening()
        chat.onInput("oi")
        chat.submit()
        advanceUntilIdle()
        assertEquals(false, chat.state.value.panelOpen)
        assertEquals(false, chat.state.value.listening)
        assertTrue(chat.state.value.messages.isEmpty())
        assertTrue(conversation.sent.isEmpty())
    }

    @Test
    fun turningTheAiOffPutsTheAssistantAway() = test {
        val chat = viewModel()
        chat.openPanel()
        chat.onInput("oi")
        chat.submit()
        runCurrent()
        settings.update { it.copy(aiProvider = AiProvider.NONE) }
        advanceUntilIdle()
        val state = chat.state.value
        assertEquals(false, state.panelOpen)
        assertEquals(false, state.thinking)
        assertEquals(false, state.speaking)
        assertNull(state.bubble)
        assertEquals(PetInput.Conversation(ConversationPhase.IDLE), pet.inputs.last())
    }

    @Test
    fun submittingShowsTheReplyAndSpeaksIt() = test {
        val chat = viewModel()
        chat.openPanel()
        chat.onInput("  oi  ")
        chat.submit()
        assertTrue(chat.state.value.thinking)
        advanceUntilIdle()
        assertEquals(listOf(ChatMessage(true, "oi"), ChatMessage(false, "Quack! Oi!")), chat.state.value.messages)
        assertEquals(listOf("Oi!"), voice.spoken)
        assertEquals(PetInput.Conversation(ConversationPhase.ATTENTIVE), pet.inputs.last())
    }

    @Test
    fun mutedVoiceStaysSilentAndAppliesTheMoodHint() = test {
        settings.update { it.copy(voiceEnabled = false) }
        conversation.result = BrainResult.Reply("Oi!", moodHint = Mood.EXCITED)
        val chat = viewModel()
        chat.onInput("oi")
        chat.submit()
        runCurrent()
        assertNotNull(chat.state.value.bubble)
        advanceUntilIdle()
        assertNull(chat.state.value.bubble)
        assertTrue(voice.spoken.isEmpty())
        assertTrue(PetInput.Event(PetEvent.MoodHint(Mood.EXCITED)) in pet.inputs)
    }

    @Test
    fun theChatToggleSavesTheSettingAndCutsOffTheSpeech() = test {
        val chat = viewModel()
        runCurrent()
        chat.toggleVoice()
        runCurrent()
        assertEquals(false, settings.settings.value.voiceEnabled)
        assertEquals(false, chat.state.value.voiceEnabled)
        assertEquals(1, voice.stops)
        chat.toggleVoice()
        runCurrent()
        assertTrue(chat.state.value.voiceEnabled)
        assertEquals(1, voice.stops)
    }

    @Test
    fun theAnimalSoundReplacesTheSpokenOnomatopoeia() = test {
        conversation.result = BrainResult.Reply("Quack! Oi!")
        val chat = viewModel()
        chat.onInput("oi")
        chat.submit()
        advanceUntilIdle()
        // The speech engine plays the call itself, so that the words follow it without a pause.
        assertEquals(listOf(listOf(duck, SpokenPart.Words("Oi!"))), voice.said)
        assertTrue(sounds.played.isEmpty())
    }

    @Test
    fun callsInTheMiddleOfTheAnswerAreSoundsToo() = test {
        conversation.result = BrainResult.Reply("Quack! Que bom te ver, quack! Vamos?")
        val chat = viewModel()
        chat.onInput("oi")
        chat.submit()
        advanceUntilIdle()
        val expected = listOf(duck, SpokenPart.Words("Que bom te ver,"), duck, SpokenPart.Words("Vamos?"))
        assertEquals(listOf(expected), voice.said)
    }

    @Test
    fun theAnimalSoundPlaysEvenWithNarrationOff() = test {
        settings.update { it.copy(voiceEnabled = false) }
        conversation.result = BrainResult.Reply("Quack! Oi!")
        val chat = viewModel()
        chat.onInput("oi")
        chat.submit()
        advanceUntilIdle()
        assertEquals(listOf(SpeciesId.DUCK), sounds.played)
        assertTrue(voice.spoken.isEmpty())
    }

    @Test
    fun anAnswerThatIsOnlyTheCallJustPlaysIt() = test {
        conversation.result = BrainResult.Reply("Quack!")
        val chat = viewModel()
        chat.onInput("oi")
        chat.submit()
        advanceUntilIdle()
        assertEquals(listOf(SpeciesId.DUCK), sounds.played)
        assertTrue(voice.spoken.isEmpty())
    }

    @Test
    fun onlyTheFirstAnswerOfEachConversationGetsTheCallAdded() = test {
        val chat = viewModel()
        fun ask() {
            chat.onInput("oi")
            chat.submit()
            advanceUntilIdle()
        }
        chat.openPanel()
        ask()
        ask()
        chat.closePanel()
        chat.openPanel()
        ask()
        val answers = chat.state.value.messages.filterNot { it.fromUser }.map { it.text }
        assertEquals(listOf("Quack! Oi!", "Oi!", "Quack! Oi!"), answers)
        assertEquals(listOf(true, false, true), voice.said.map { it.first() == duck })
    }

    @Test
    fun pausingClosesTheChatAndKeepsItClosed() = test {
        val chat = viewModel()
        chat.openPanel()
        runCurrent()
        pet.snapshot.value = pet.snapshot.value.copy(paused = true)
        runCurrent()
        assertEquals(false, chat.state.value.panelOpen)
        chat.togglePanel()
        chat.startListening()
        assertEquals(false, chat.state.value.panelOpen)
        assertEquals(false, chat.state.value.listening)
    }

    @Test
    fun anAnswerArrivingInQuietModeIsShownButNotHeard() = test {
        conversation.result = BrainResult.Reply("Quack! Oi!")
        pet.snapshot.value = pet.snapshot.value.copy(quiet = true)
        val chat = viewModel()
        chat.onInput("oi")
        chat.submit()
        runCurrent()
        assertEquals("Quack! Oi!", chat.state.value.bubble?.preview)
        advanceUntilIdle()
        assertTrue(voice.spoken.isEmpty())
        assertTrue(sounds.played.isEmpty())
    }

    @Test
    fun quietModeCutsOffTheSpeechAndLeavesTheChatOpen() = test {
        conversation.result = BrainResult.Reply("Oi!")
        voice.finishing = CompletableDeferred()
        val chat = viewModel()
        chat.openPanel()
        chat.onInput("oi")
        chat.submit()
        runCurrent()
        assertTrue(chat.state.value.speaking)
        pet.snapshot.value = pet.snapshot.value.copy(quiet = true)
        runCurrent()
        assertEquals(false, chat.state.value.speaking)
        assertTrue(chat.state.value.panelOpen)
    }

    @Test
    fun anAnswerArrivingWhilePausedIsNeitherShownNorHeard() = test {
        conversation.result = BrainResult.Reply("Quack! Oi!")
        val chat = viewModel()
        chat.onInput("oi")
        chat.submit()
        pet.snapshot.value = pet.snapshot.value.copy(paused = true)
        advanceUntilIdle()
        assertEquals("Quack! Oi!", chat.state.value.messages.last().text)
        assertNull(chat.state.value.bubble)
        assertTrue(voice.spoken.isEmpty())
        assertTrue(sounds.played.isEmpty())
    }

    @Test
    fun eachConversationKeepsItsOwnHistory() = test {
        val chat = viewModel()
        fun ask(text: String) {
            chat.onInput(text)
            chat.submit()
            advanceUntilIdle()
        }
        ask("primeira")
        val first = chat.state.value.sessionId!!
        chat.newSession()
        advanceUntilIdle()
        assertTrue(chat.state.value.messages.isEmpty())
        ask("segunda")
        assertEquals(listOf("segunda", "primeira"), chat.state.value.sessions.map { it.title })
        chat.openSession(first)
        advanceUntilIdle()
        ask("de novo")
        assertEquals(listOf("primeira", "Quack! Oi!"), conversation.histories.last().map { it.text })
        assertTrue(conversation.histories[1].isEmpty())

        val restarted = viewModel()
        advanceUntilIdle()
        assertEquals(first, restarted.state.value.sessionId)
        assertEquals(4, restarted.state.value.messages.size)
        restarted.deleteSession(first)
        advanceUntilIdle()
        assertTrue(restarted.state.value.messages.isEmpty())
        assertEquals(listOf("segunda"), restarted.state.value.sessions.map { it.title })
    }

    @Test
    fun spokenWordsAreSentAsVoiceRequests() = test {
        val chat = viewModel()
        chat.startListening()
        speech.events.send(SpeechEvent.Partial("que horas"))
        runCurrent()
        assertEquals("que horas", chat.state.value.input)
        chat.stopListening()
        assertTrue(speech.finished)
        speech.events.send(SpeechEvent.Final("que horas são"))
        advanceUntilIdle()
        assertEquals(listOf("que horas são" to InputSource.VOICE), conversation.sent)
    }

    @Test
    fun theSpeechCanBePausedAndResumed() = test {
        voice.finishing = CompletableDeferred()
        val chat = viewModel()
        chat.onInput("oi")
        chat.submit()
        advanceUntilIdle()
        assertTrue(chat.state.value.speaking)
        chat.togglePause()
        assertTrue(voice.paused && chat.state.value.paused)
        assertEquals(PetInput.Conversation(ConversationPhase.ATTENTIVE), pet.inputs.last())
        // However long the pause lasts, the bubble with the button stays.
        advanceTimeBy(1.hours)
        assertNotNull(chat.state.value.bubble)
        chat.togglePause()
        assertEquals(false, voice.paused)
        assertEquals(PetInput.Conversation(ConversationPhase.TALKING), pet.inputs.last())
        voice.finishing!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(false, chat.state.value.speaking)
        assertNull(chat.state.value.bubble)
        chat.togglePause()
        assertEquals(false, voice.paused)
    }

    @Test
    fun anInterruptedSpeechCanNoLongerBePaused() = test {
        voice.finishing = CompletableDeferred()
        val chat = viewModel()
        chat.onInput("oi")
        chat.submit()
        advanceUntilIdle()
        chat.startListening()
        runCurrent()
        assertEquals(false, chat.state.value.speaking)
    }

    @Test
    fun talkingNeverOpensThePanel() = test {
        val chat = viewModel()
        chat.startListening()
        assertEquals(false, chat.state.value.panelOpen)
        speech.events.send(SpeechEvent.Final("que horas são"))
        runCurrent()
        assertEquals(false, chat.state.value.panelOpen)
        assertNotNull(chat.state.value.bubble)
        chat.dismissPanel()
        assertEquals(false, chat.state.value.panelOpen)
    }

    @Test
    fun destructiveActionRunsOnlyAfterConfirming() = test {
        val action = AssistantAction.OpenApp("X")
        conversation.result = BrainResult.NeedsConfirmation(action, "Apagar")
        val chat = viewModel()
        chat.onInput("apague")
        chat.submit()
        advanceUntilIdle()
        assertEquals(false, chat.state.value.panelOpen)
        assertNotNull(chat.state.value.bubble)
        chat.expand()
        assertTrue(chat.state.value.panelOpen)
        assertTrue(conversation.confirmed.isEmpty())
        chat.confirm()
        advanceUntilIdle()
        assertEquals(listOf<AssistantAction>(action), conversation.confirmed)
        assertNull(chat.state.value.pending)
    }

    @Test
    fun failureConfusesThePet() = test {
        conversation.result = BrainResult.Failed("sem internet")
        val chat = viewModel()
        chat.onInput("oi")
        chat.submit()
        runCurrent()
        assertEquals("sem internet", chat.state.value.bubble?.preview)
        assertTrue(PetInput.Conversation(ConversationPhase.IDLE, confused = true) in pet.inputs)
    }

    @Test
    fun longRepliesAreSummarized() {
        val bubble = bubbleFor("palavra ".repeat(60))
        assertTrue(bubble.truncated && bubble.preview.length <= BUBBLE_LIMIT + 1)
    }

    @Test
    fun tapTogglesAndHoldRecords() = test {
        val calls = mutableListOf<String>()
        val pushToTalk = PushToTalk(this, { calls += "tap" }, { calls += "start" }, { calls += "end" })
        pushToTalk.handle(HotkeyEvent.PRESSED)
        advanceTimeBy(100.milliseconds)
        pushToTalk.handle(HotkeyEvent.RELEASED)
        pushToTalk.handle(HotkeyEvent.PRESSED)
        advanceTimeBy(500.milliseconds)
        pushToTalk.handle(HotkeyEvent.RELEASED)
        assertEquals(listOf("tap", "start", "end"), calls)
    }
}
