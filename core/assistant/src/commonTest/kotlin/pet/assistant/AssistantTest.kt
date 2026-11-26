package pet.assistant

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import pet.domain.ActionExecutor
import pet.domain.ActionOutcome
import pet.domain.Animation
import pet.domain.AssistantAction
import pet.domain.BehaviorId
import pet.domain.Body
import pet.domain.Brain
import pet.domain.BrainRequest
import pet.domain.BrainResult
import pet.domain.ChatMessage
import pet.domain.Clock
import pet.domain.FileOpKind
import pet.domain.InputSource
import pet.domain.Memory
import pet.domain.MemoryRepository
import pet.domain.Mood
import pet.domain.Needs
import pet.domain.Persona
import pet.domain.PetEvent
import pet.domain.PetInput
import pet.domain.PetRuntime
import pet.domain.PetSnapshot
import pet.domain.Point
import pet.domain.RequestLogEntry
import pet.domain.RequestLogRepository
import pet.domain.Settings
import pet.domain.SettingsRepository
import pet.domain.SpeciesId
import pet.domain.Timestamp
import pet.domain.WeatherReport
import pet.domain.WeatherService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

private class FakeExecutor(var success: Boolean = true) : ActionExecutor {
    val executed = mutableListOf<AssistantAction>()
    override suspend fun execute(action: AssistantAction): ActionOutcome {
        executed += action
        return ActionOutcome(success, "ok")
    }
}

private class FakeMemories : MemoryRepository {
    val saved = mutableListOf<String>()
    override suspend fun save(content: String, tags: Set<String>) {
        saved += content
    }
    override suspend fun search(query: String, limit: Int) =
        saved.mapIndexed { index, text -> Memory(index.toLong(), text, emptySet(), Timestamp(0)) }
}

private class FakeBrain(override val id: String, private val answer: BrainResult?) : Brain {
    var calls = 0
    override suspend fun handle(request: BrainRequest): BrainResult? {
        calls++
        return answer
    }
}

private class FakeLog : RequestLogRepository {
    val entries = mutableListOf<RequestLogEntry>()
    override suspend fun append(entry: RequestLogEntry) {
        entries += entry
    }
}

private class FakePet : PetRuntime {
    val inputs = mutableListOf<PetInput>()
    override val snapshot: StateFlow<PetSnapshot> = MutableStateFlow(
        PetSnapshot(
            Body(Point(0.0, 0.0)), Animation.IDLE, null, BehaviorId.IDLE, Mood.HAPPY, Needs.INITIAL,
            SpeciesId.CAT, 3.0, 0.0, 0.0,
        ),
    )
    override fun send(input: PetInput) {
        inputs += input
    }
    override fun advance(dt: Duration) = Unit
    override fun start() = Unit
    override suspend fun stop() = Unit
}

private val settings = object : SettingsRepository {
    override val settings = MutableStateFlow(Settings())
    override suspend fun update(transform: (Settings) -> Settings) {
        settings.value = transform(settings.value)
    }
}

private val clock = object : Clock {
    override fun now() = Timestamp(42)
    override fun hourOfDay() = 12
}

private val noCity = object : WeatherService {
    override suspend fun report() = WeatherReport.NoCity
}

private fun request(text: String) = BrainRequest(text, InputSource.TEXT, Persona("Bolota", SpeciesId.DUCK, Mood.HAPPY))

class BrainChainTest {
    @Test
    fun firstBrainThatKnowsWins() = runTest {
        val unknown = FakeBrain("a", null)
        val known = FakeBrain("b", BrainResult.Reply("oi"))
        val never = FakeBrain("c", BrainResult.Reply("não"))
        val outcome = BrainChain(listOf(unknown, known, never)).route(request("oi"))
        assertEquals("b", outcome.brainId)
        assertEquals(0, never.calls)
    }

    @Test
    fun failsWhenNobodyKnows() = runTest {
        val outcome = BrainChain(listOf(FakeBrain("a", null))).route(request("?"))
        assertIs<BrainResult.Failed>(outcome.result)
        assertNull(outcome.brainId)
    }

    @Test
    fun exceptionsBecomeFailures() = runTest {
        val broken = object : Brain {
            override val id = "x"
            override suspend fun handle(request: BrainRequest): BrainResult = error("boom")
        }
        assertEquals(BrainResult.Failed("boom"), BrainChain(listOf(broken)).route(request("a")).result)
    }
}

class QuickCommandBrainTest {
    private val executor = FakeExecutor()
    private val memories = FakeMemories()
    private val brain = QuickCommandBrain(executor, memories, noCity, clock)

    @Test
    fun opensApps() = runTest {
        assertIs<BrainResult.Reply>(brain.handle(request("Abra o Safari.")))
        assertEquals(listOf<AssistantAction>(AssistantAction.OpenApp("Safari")), executor.executed)
    }

    @Test
    fun opensSites() = runTest {
        brain.handle(request("Abra o site youtube.com."))
        brain.handle(request("acesse https://exemplo.com.br/pagina?q=1"))
        assertEquals(
            listOf<AssistantAction>(
                AssistantAction.OpenUrl("https://youtube.com"),
                AssistantAction.OpenUrl("https://exemplo.com.br/pagina?q=1"),
            ),
            executor.executed,
        )
    }

    @Test
    fun passesOnWhenTheAppDoesNotOpen() = runTest {
        executor.success = false
        assertNull(brain.handle(request("abre uma exceção pra mim")))
    }

    @Test
    fun remembers() = runTest {
        brain.handle(request("Lembre que meu café é sem açúcar"))
        assertEquals(listOf("meu café é sem açúcar"), memories.saved)
    }

    @Test
    fun answersTimeAndWeatherWithoutClaude() = runTest {
        listOf("que horas são?", "Me diz as horas", "qual o horário agora").forEach {
            assertTrue((brain.handle(request(it)) as BrainResult.Reply).text.startsWith("Agora são 12:"), it)
        }
        listOf(
            "qual o clima agora?", "Qual é o clima hoje", "como está o tempo?", "como tá o tempo lá fora",
            "quantos graus está?", "quantos graus?", "qual a temperatura",
            "vai chover hoje?", "previsão do tempo",
        ).forEach {
            assertEquals(WeatherReport.NoCity.message(), (brain.handle(request(it)) as? BrainResult.Reply)?.text, it)
        }
    }

    @Test
    fun leavesRicherQuestionsToClaude() = runTest {
        listOf("qual o clima em Paris?", "como está o tempo do projeto?", "que horas são em Tóquio?").forEach {
            assertNull(brain.handle(request(it)), it)
        }
    }

    @Test
    fun recognizesThanks() = runTest {
        val reply = brain.handle(request("muito obrigado!")) as BrainResult.Reply
        assertEquals(PetEvent.Thanked, reply.event)
    }

    @Test
    fun ignoresEverythingElse() = runTest {
        assertNull(brain.handle(request("qual a capital da França?")))
        assertNull(brain.handle(request("como abrir uma empresa?")))
    }
}

class ConversationUseCaseTest {
    private val executor = FakeExecutor()
    private val log = FakeLog()
    private val pet = FakePet()

    private fun useCase(result: BrainResult) = DefaultConversationUseCase(
        BrainChain(listOf(FakeBrain("claude", result))), executor, FakeMemories(), log, settings, pet, clock,
    )

    private val delete = AssistantAction.FileOperation(FileOpKind.DELETE, "~/a.txt")

    @Test
    fun destructiveActionsWaitForConfirmation() = runTest {
        val result = useCase(BrainResult.Reply("posso apagar", action = delete)).send("apague", InputSource.TEXT)
        assertIs<BrainResult.NeedsConfirmation>(result)
        assertTrue(executor.executed.isEmpty())
    }

    @Test
    fun confirmationRunsTheAction() = runTest {
        useCase(BrainResult.Reply("")).confirm(delete)
        assertEquals(listOf<AssistantAction>(delete), executor.executed)
    }

    @Test
    fun safeActionsRunRightAway() = runTest {
        val open = AssistantAction.OpenApp("Notas")
        useCase(BrainResult.Reply("abrindo", action = open)).send("notas", InputSource.TEXT)
        assertEquals(listOf<AssistantAction>(open), executor.executed)
    }

    @Test
    fun earlierMessagesAreLeftOutWhenHistoryIsOff() = runTest {
        val histories = mutableListOf<List<ChatMessage>>()
        val brain = object : Brain {
            override val id = "claude"
            override suspend fun handle(request: BrainRequest): BrainResult {
                histories += request.history
                return BrainResult.Reply("oi")
            }
        }
        val useCase = DefaultConversationUseCase(
            BrainChain(listOf(brain)), executor, FakeMemories(), log, settings, pet, clock,
        )
        val earlier = listOf(ChatMessage(fromUser = true, "antes"))
        useCase.send("com", InputSource.TEXT, earlier)
        settings.update { it.copy(forgetHistory = true) }
        useCase.send("sem", InputSource.TEXT, earlier)
        settings.update { it.copy(forgetHistory = false) }
        assertEquals(listOf(earlier, emptyList()), histories)
    }

    @Test
    fun everyRequestIsLogged() = runTest {
        useCase(BrainResult.Failed("x")).send("oi", InputSource.VOICE)
        assertEquals(listOf(RequestLogEntry("oi", "claude", null, false, Timestamp(42))), log.entries)
        assertEquals<List<PetInput>>(listOf(PetInput.Event(PetEvent.TaskFailed)), pet.inputs)
    }
}
