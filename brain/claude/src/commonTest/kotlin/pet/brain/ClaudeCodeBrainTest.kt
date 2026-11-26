package pet.brain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import pet.domain.ChatMessage
import pet.domain.AiProvider
import pet.domain.AssistantAction
import pet.domain.BrainRequest
import pet.domain.BrainResult
import pet.domain.ExecutableLocator
import pet.domain.FileOpKind
import pet.domain.InputSource
import pet.domain.Memory
import pet.domain.Mood
import pet.domain.Persona
import pet.domain.ProcessOutput
import pet.domain.ProcessRequest
import pet.domain.ProcessRunner
import pet.domain.Settings
import pet.domain.SettingsRepository
import pet.domain.SpeciesId
import pet.domain.Timestamp
import pet.domain.Clock
import pet.domain.Sky
import pet.domain.Weather
import pet.domain.WeatherReport
import pet.domain.WeatherService
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

private class FakeRunner(var output: ProcessOutput) : ProcessRunner {
    lateinit var request: ProcessRequest
    val called get() = ::request.isInitialized
    override suspend fun run(request: ProcessRequest): ProcessOutput {
        this.request = request
        return output
    }
}

private fun envelope(result: String, isError: Boolean = false): ProcessOutput {
    val escaped = result.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
    return ProcessOutput(0, """{"type":"result","is_error":$isError,"result":"$escaped"}""", "")
}

class ClaudeCodeBrainTest {
    private val runner = FakeRunner(envelope("""{"reply":"Oi!","mood_hint":"excited","speak":false,"action":null}"""))
    private var installed = true
    private val configured = MutableStateFlow(Settings(aiProvider = AiProvider.CLAUDE_CODE, claudeModel = "haiku"))
    private val brain = ClaudeCodeBrain(
        processes = runner,
        locator = object : ExecutableLocator {
            override suspend fun find(name: String) = if (installed) "/bin/$name" else null
        },
        settings = object : SettingsRepository {
            override val settings = configured
            override suspend fun update(transform: (Settings) -> Settings) = Unit
        },
        workingDirectory = "/tmp/pet",
        weather = object : WeatherService {
            override suspend fun report() = WeatherReport.Available(
                Weather("Curitiba", 17.2, 16.4, Sky.RAIN, true, 13.9, 20.6, 100, Timestamp(0)),
            )
        },
        clock = object : Clock {
            override fun now() = Timestamp(0)
            override fun hourOfDay() = 9
        },
    )
    private val request = BrainRequest(
        "--help me",
        InputSource.TEXT,
        Persona("Bolota", SpeciesId.CAT, Mood.GRUMPY),
        listOf(Memory(1, "gosta de café", emptySet(), Timestamp(0))),
    )

    @Test
    fun neverRunsClaudeUnlessItIsTheChosenAi() = runTest {
        configured.value = Settings()
        assertNull(brain.handle(request))
        assertFalse(runner.called)
    }

    @Test
    fun parsesTheStructuredReply() = runTest {
        assertEquals(BrainResult.Reply("Oi!", Mood.EXCITED, speak = false), brain.handle(request))
    }

    @Test
    fun runsWithoutToolsAndSendsTheTextThroughStdin() = runTest {
        brain.handle(request)
        val command = runner.request.command
        assertEquals("", command[command.indexOf("--tools") + 1])
        assertContains(command, "--safe-mode")
        assertEquals("--help me", runner.request.stdin)
        assertContains(runner.request.unsetEnvironment, "ANTHROPIC_API_KEY")
        val prompt = command[command.indexOf("--system-prompt") + 1]
        assertContains(prompt, "Bolota")
        assertContains(prompt, "Hora local: 09:00")
        assertContains(prompt, "Em Curitiba: 17 °C")
        assertContains(prompt, "rabugento")
        assertContains(prompt, "gosta de café")
    }

    @Test
    fun acceptsFencedJsonAndActions() = runTest {
        runner.output = envelope("```json\n{\"reply\":\"Posso apagar?\",\"action\":{\"type\":\"delete\",\"path\":\"~/x\"}}\n```")
        val reply = assertIs<BrainResult.Reply>(brain.handle(request))
        assertEquals(AssistantAction.FileOperation(FileOpKind.DELETE, "~/x"), reply.action)
    }

    @Test
    fun acceptsSiteActions() = runTest {
        runner.output = envelope("{\"reply\":\"Abrindo\",\"action\":{\"type\":\"open_url\",\"url\":\"https://a.com\"}}")
        val reply = assertIs<BrainResult.Reply>(brain.handle(request))
        assertEquals(AssistantAction.OpenUrl("https://a.com"), reply.action)
    }

    @Test
    fun sendsTheEarlierMessagesAlongWithTheNewOne() = runTest {
        brain.handle(request.copy(history = listOf(ChatMessage(true, "meu nome é Ana"), ChatMessage(false, "Oi, Ana"))))
        val stdin = runner.request.stdin!!
        assertContains(stdin, "Usuário: meu nome é Ana")
        assertContains(stdin, "Você: Oi, Ana")
        assertContains(stdin, "--help me")
    }

    @Test
    fun plainTextIsStillAReply() = runTest {
        runner.output = envelope("só texto")
        assertEquals(BrainResult.Reply("só texto"), brain.handle(request))
    }

    @Test
    fun reportsErrorsTimeoutsAndMissingCli() = runTest {
        runner.output = envelope("Not logged in", isError = true)
        assertContains(assertIs<BrainResult.Failed>(brain.handle(request)).reason, "Not logged in")
        runner.output = ProcessOutput(-1, "", "", timedOut = true)
        assertContains(assertIs<BrainResult.Failed>(brain.handle(request)).reason, "demorou")
        installed = false
        assertContains(assertIs<BrainResult.Failed>(brain.handle(request)).reason, "Não encontrei o Claude")
    }
}
