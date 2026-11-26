package pet.platform.windows

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pet.domain.ProcessRunner
import pet.domain.SpeciesId
import pet.domain.SpeechEvent
import pet.domain.SpeechToText
import pet.domain.SpokenPart
import pet.domain.TextToSpeech
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class WindowsSpeechToText : SpeechToText {
    override fun listen(locale: String): Flow<SpeechEvent> =
        flowOf(SpeechEvent.Error("O reconhecimento de voz ainda não está disponível no Windows. Escreva a mensagem."))

    override fun finish() = Unit
}

private const val LIST_VOICES = """
Add-Type -AssemblyName System.Speech
${'$'}synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
${'$'}synth.GetInstalledVoices() | Where-Object { ${'$'}_.Enabled -and ${'$'}_.VoiceInfo.Culture.Name -eq 'pt-BR' } |
    ForEach-Object { ${'$'}_.VoiceInfo.Name }
"""

/** Reads from stdin: the file to write, the voice (may be empty), then the text. */
private const val RENDER = """
${'$'}ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech
${'$'}path = [Console]::In.ReadLine()
${'$'}voice = [Console]::In.ReadLine()
${'$'}text = [Console]::In.ReadToEnd()
${'$'}synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
if (${'$'}voice) { ${'$'}synth.SelectVoice(${'$'}voice) }
${'$'}synth.SetOutputToWaveFile(${'$'}path)
${'$'}synth.Speak(${'$'}text)
${'$'}synth.Dispose()
"""

/** Speaks with the voices installed in Windows, rendering every part before playing so there are no gaps. */
class WindowsTextToSpeech(
    private val processes: ProcessRunner,
    private val recording: (SpeciesId) -> File? = { null },
) : TextToSpeech {
    private val paused = MutableStateFlow(false)
    @Volatile private var current: Job? = null

    override suspend fun voices(): List<String> =
        processes.powerShell(LIST_VOICES, "", 15.seconds).stdout.lines().map { it.trim() }.filter { it.isNotEmpty() }

    override suspend fun speak(parts: List<SpokenPart>, voice: String) {
        stop()
        paused.value = false
        coroutineScope {
            val job = launch(start = CoroutineStart.LAZY) { utter(parts, voice) }
            current = job
            job.start()
        }
    }

    override fun stop() {
        current?.cancel()
    }

    override fun pause() {
        paused.value = true
    }

    override fun resume() {
        paused.value = false
    }

    private suspend fun utter(parts: List<SpokenPart>, voice: String) {
        val installed = voices()
        val chosen = voice.takeIf { it in installed } ?: installed.firstOrNull().orEmpty()
        val folder = withContext(Dispatchers.IO) { Files.createTempDirectory("pet-speech").toFile() }
        try {
            val files = parts.mapIndexedNotNull { index, part ->
                when (part) {
                    is SpokenPart.Call -> recording(part.species)
                    is SpokenPart.Words -> render(part.text, chosen, File(folder, "part$index.wav"))
                }
            }
            files.forEach { playAudio(it, paused) }
        } finally {
            folder.deleteRecursively()
        }
    }

    private suspend fun render(text: String, voice: String, target: File): File? {
        if (text.isBlank()) return null
        val output = processes.powerShell(RENDER, "${target.absolutePath}\n$voice\n$text", 3.minutes)
        if (output.exitCode != 0) System.err.println(output.stderr)
        return target.takeIf { output.exitCode == 0 && it.isFile }
    }
}
