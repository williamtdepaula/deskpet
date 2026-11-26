package pet.platform.macos

import kotlin.time.measureTime
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import pet.domain.AssistantAction
import pet.domain.SpeciesId
import pet.domain.FileOpKind
import pet.domain.ProcessOutput
import pet.domain.ProcessRequest
import pet.domain.ProcessRunner
import pet.domain.SpeechEvent
import pet.domain.SpokenPart
import java.io.File
import java.nio.file.Files
import javax.sound.sampled.AudioSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private class FakeRunner : ProcessRunner {
    val requests = mutableListOf<ProcessRequest>()
    override suspend fun run(request: ProcessRequest): ProcessOutput {
        requests += request
        return ProcessOutput(0, "", "")
    }
}

class MacActionExecutorTest {
    private val home: File = Files.createTempDirectory("pet-home").toFile()
    private val trashed = mutableListOf<String>()
    private val runner = FakeRunner()
    private val executor = MacActionExecutor(runner, home, { trashed += it.name; it.delete() })

    private fun run(action: AssistantAction) = runBlocking { executor.execute(action) }
    private fun file(name: String, text: String = name) = File(home, name).apply { writeText(text) }

    @Test
    fun deleteGoesToTheTrash() {
        file("a.txt")
        assertTrue(run(AssistantAction.FileOperation(FileOpKind.DELETE, "~/a.txt")).success)
        assertEquals(listOf("a.txt"), trashed)
    }

    @Test
    fun refusesPathsOutsideHome() {
        listOf("/etc/hosts", "~/../x", "~", "~/Library/Preferences", "relative.txt").forEach {
            assertFalse(run(AssistantAction.FileOperation(FileOpKind.DELETE, it)).success, it)
        }
        assertTrue(trashed.isEmpty())
    }

    @Test
    fun moveNeverOverwrites() {
        file("a.txt")
        val b = file("b.txt")
        assertFalse(run(AssistantAction.FileOperation(FileOpKind.MOVE, "~/a.txt", "~/b.txt")).success)
        assertEquals("b.txt", b.readText())
    }

    @Test
    fun writeKeepsTheOldVersionInTheTrash() {
        val a = file("a.txt")
        run(AssistantAction.FileOperation(FileOpKind.WRITE, "~/a.txt", content = "novo"))
        assertEquals(listOf("a.txt"), trashed)
        assertEquals("novo", a.readText())
    }

    @Test
    fun opensOnlyWebAddresses() {
        listOf("file:///etc/hosts", "-a", "youtube.com", "x-apple.systempreferences:security", "https://").forEach {
            assertFalse(run(AssistantAction.OpenUrl(it)).success, it)
        }
        assertTrue(runner.requests.isEmpty())
        run(AssistantAction.OpenUrl("https://example.com/a"))
        assertEquals(listOf("/usr/bin/open", "https://example.com/a"), runner.requests.single().command)
    }

    @Test
    fun rejectsAppNamesThatLookLikeOptionsOrPaths() {
        listOf("-n", "/Applications/X.app").forEach { assertFalse(run(AssistantAction.OpenApp(it)).success) }
        assertTrue(runner.requests.isEmpty())
    }
}

class JvmProcessRunnerTest {
    private val runner = JvmProcessRunner()

    @Test
    fun pipesStdinToStdout() = runBlocking {
        assertEquals("oi", runner.run(ProcessRequest(listOf("/bin/cat"), stdin = "oi", timeout = 5.seconds)).stdout)
    }

    @Test
    fun killsProcessesThatTakeTooLong() = runBlocking {
        val output = runner.run(ProcessRequest(listOf("/bin/sleep", "30"), timeout = 200.milliseconds))
        assertTrue(output.timedOut)
    }
}

class SpeechParsingTest {
    @Test
    fun readsHelperEvents() {
        assertEquals(SpeechEvent.Final("olá"), parseSpeechEvent("""{"type":"final","text":"olá"}"""))
        assertNull(parseSpeechEvent("lixo"))
    }

    @Test
    fun listsTheBestVoicesFirst() {
        val listing = "Eddy (Portuguese (Brazil)) pt_BR # x\nLuciana             pt_BR    # y\n" +
            "Luciana             pt_BR    # y\nFelipe (Premium)    pt_BR    # z\nJoana               pt_PT    # w"
        assertEquals(listOf("Felipe (Premium)", "Luciana", "Eddy (Portuguese (Brazil))"), portugueseVoices(listing))
        assertEquals(emptyList(), portugueseVoices("Alex en_US # hi"))
    }
}

class SpeechWithCallTest {
    /** Runs the real converters, only recording what would have been played. */
    private class SilentPlayer : SpeechPlayer {
        val played = mutableListOf<File>()
        var seconds = 0.0
        override suspend fun play(file: File, paused: StateFlow<Boolean>) {
            played += file
            AudioSystem.getAudioInputStream(file).use { seconds = it.frameLength / it.format.frameRate.toDouble() }
        }
    }

    @Test
    fun playsTheCallsAndTheWordsAsOneRecording() = runBlocking {
        val call = File(System.getProperty("user.dir"), "../../assets/sounds/duck.wav")
        val player = SilentPlayer()
        val duck = SpokenPart.Call(SpeciesId.DUCK)
        val words = SpokenPart.Words("Tudo bem com você?")
        SayTextToSpeech(JvmProcessRunner(), { call }, player).speak(listOf(duck, words, duck))
        val joined = player.played.single()
        assertEquals("joined.wav", joined.name)
        assertTrue(player.seconds > 0.8, "${player.seconds}")
        assertFalse(joined.exists())
    }
}

class LineSpeechPlayerTest {
    /** Half a second of silence, so the test is not heard. */
    private val silence = File.createTempFile("silence", ".wav").apply {
        deleteOnExit()
        val format = AudioFormat(44100f, 16, 1, true, false)
        val frames = 22050
        AudioInputStream(ByteArray(frames * 2).inputStream(), format, frames.toLong()).use {
            AudioSystem.write(it, AudioFileFormat.Type.WAVE, this)
        }
    }

    @Test
    fun aPauseHoldsTheSpeechWithoutSkippingAnyOfIt() = runBlocking {
        val paused = MutableStateFlow(true)
        val elapsed = measureTime {
            val playing = launch { LineSpeechPlayer().play(silence, paused) }
            delay(700.milliseconds)
            assertTrue(playing.isActive)
            paused.value = false
            playing.join()
        }
        assertTrue(elapsed >= 1100.milliseconds, "$elapsed")
    }
}

class MacLoginItemTest {
    private val home: File = Files.createTempDirectory("pet-home").toFile()
    private val agent = File(home, "Library/LaunchAgents/com.twinaxisdigital.deskPet.login.plist")

    @Test
    fun turningOnWritesAnAgentThatOpensTheApp() {
        val item = MacLoginItem(home, "/Applications/A & B/DeskPet.app/Contents/MacOS/DeskPet")
        assertTrue(item.available)
        assertFalse(item.isEnabled())
        assertTrue(item.setEnabled(true))
        assertTrue(item.isEnabled())
        assertTrue("<string>/Applications/A &amp; B/DeskPet.app</string>" in agent.readText())
        assertTrue(item.setEnabled(false))
        assertFalse(agent.exists())
    }

    @Test
    fun unavailableOutsideAnAppBundle() {
        val item = MacLoginItem(home, null)
        assertFalse(item.available)
        assertFalse(item.setEnabled(true))
        assertFalse(agent.exists())
    }
}
