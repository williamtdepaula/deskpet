package pet.platform.macos

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import pet.domain.ProcessRequest
import pet.domain.ProcessRunner
import pet.domain.SpeciesId
import pet.domain.SpeechEvent
import pet.domain.SpokenPart
import pet.domain.SpeechToText
import pet.domain.TextToSpeech
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.math.abs
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Drives the bundled Swift helper, which prints one JSON event per line. */
class MacSpeechToText(private val helper: () -> File?) : SpeechToText {
    @Volatile private var running: Process? = null

    override fun listen(locale: String): Flow<SpeechEvent> = channelFlow {
        val executable = helper()
        if (executable == null) {
            send(SpeechEvent.Error("O reconhecimento de voz não está disponível nesta instalação."))
            return@channelFlow
        }
        val process = ProcessBuilder(executable.absolutePath, locale)
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start()
        running = process
        launch(Dispatchers.IO) {
            var concluded = false
            process.inputStream.bufferedReader().forEachLine { line ->
                parseSpeechEvent(line)?.let {
                    concluded = concluded || it !is SpeechEvent.Partial
                    trySend(it)
                }
            }
            if (!concluded) trySend(SpeechEvent.Error(PERMISSION_HINT))
            channel.close()
        }
        awaitClose {
            process.destroy()
            if (running === process) running = null
        }
    }

    override fun finish() {
        val process = running ?: return
        runCatching {
            process.outputStream.write("stop\n".toByteArray())
            process.outputStream.flush()
        }
    }

    private companion object {
        const val PERMISSION_HINT =
            "O reconhecimento de voz parou. Confira Microfone e Reconhecimento de Fala em Ajustes › Privacidade."
    }
}

fun parseSpeechEvent(line: String): SpeechEvent? = runCatching {
    val json = Json.parseToJsonElement(line).jsonObject
    val text = json["text"]?.jsonPrimitive?.content.orEmpty()
    when (json["type"]?.jsonPrimitive?.content) {
        "partial" -> SpeechEvent.Partial(text)
        "final" -> SpeechEvent.Final(text)
        "error" -> SpeechEvent.Error(text)
        else -> null
    }
}.getOrNull()

class SayTextToSpeech(
    private val processes: ProcessRunner,
    private val recording: (SpeciesId) -> File? = { null },
    private val player: SpeechPlayer = LineSpeechPlayer(),
) : TextToSpeech {
    private val paused = MutableStateFlow(false)
    @Volatile private var current: Job? = null
    @Volatile private var installed = emptyList<String>()

    override suspend fun voices(): List<String> {
        val listing = processes.run(ProcessRequest(listOf("/usr/bin/say", "-v", "?"), timeout = 10.seconds)).stdout
        return portugueseVoices(listing).also { installed = it }
    }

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
        // Listing takes most of a second, so it is only repeated for a voice not seen yet. The settings screen
        // lists them again every time it opens, which picks up fresh downloads.
        val known = installed.takeIf { it.isNotEmpty() && (voice.isBlank() || voice in it) } ?: voices()
        val chosen = voice.takeIf { it in known } ?: known.firstOrNull()
        val say = listOf("/usr/bin/say") + if (chosen == null) emptyList() else listOf("-v", chosen)
        // A call with no recording is simply left out.
        val heard = parts.filter { it !is SpokenPart.Call || recording(it.species) != null }
        val wordsOnly = heard.all { it is SpokenPart.Words }
        // Words alone need no joining: they are rendered as a single piece, which sounds more natural.
        val pieces = if (wordsOnly) {
            val text = heard.filterIsInstance<SpokenPart.Words>().joinToString(" ") { it.text }
            if (text.isBlank()) return
            listOf(SpokenPart.Words(text))
        } else {
            heard
        }
        val folder = withContext(Dispatchers.IO) { Files.createTempDirectory("pet-speech").toFile() }
        try {
            val joined = join(pieces, say, folder)
            if (joined != null) {
                player.play(joined, paused)
            } else {
                // A recording that can't be converted must not silence the answer.
                pieces.forEach {
                    when (it) {
                        is SpokenPart.Words -> read(say, it.text)
                        is SpokenPart.Call -> recording(it.species)?.let { file -> play(file) }
                    }
                }
            }
        } finally {
            folder.deleteRecursively()
        }
    }

    private suspend fun play(file: File) {
        processes.run(ProcessRequest(listOf("/usr/bin/afplay", file.absolutePath), timeout = SPEECH_LIMIT))
    }

    private suspend fun read(say: List<String>, text: String) {
        processes.run(ProcessRequest(say, stdin = text, timeout = SPEECH_LIMIT))
    }

    /**
     * One file with every part right after the other, or null when it can't be made. Playing them one by one
     * would leave about a second of silence while each player starts.
     */
    private suspend fun join(parts: List<SpokenPart>, say: List<String>, folder: File): File? {
        val pieces = parts.mapIndexed { index, part ->
            val piece = File(folder, "part$index.wav")
            val request = when (part) {
                is SpokenPart.Words -> ProcessRequest(
                    say + listOf("--file-format=WAVE", "--data-format=$PCM", "-o", piece.absolutePath),
                    stdin = part.text,
                    timeout = SPEECH_LIMIT,
                )
                is SpokenPart.Call -> ProcessRequest(
                    listOf(
                        "/usr/bin/afconvert", "-f", "WAVE", "-d", PCM, "-c", "1",
                        recording(part.species)?.absolutePath ?: return null, piece.absolutePath,
                    ),
                    timeout = 10.seconds,
                )
            }
            if (processes.run(request).exitCode != 0) return null
            piece
        }
        return withContext(Dispatchers.IO) {
            runCatching { File(folder, "joined.wav").also { concatenateWav(pieces, it) } }.getOrNull()
        }
    }

    private companion object {
        const val PCM = "LEI16@44100"
        val SPEECH_LIMIT = 3.minutes
    }
}

/** Writes the [pieces] one after the other, without the silence between them. All must be 16-bit mono PCM. */
internal fun concatenateWav(pieces: List<File>, target: File) {
    val read = pieces.map { piece -> AudioSystem.getAudioInputStream(piece).use { it.format to it.readBytes() } }
    val format = read.first().first
    require(read.all { it.first.matches(format) }) { "Formatos de áudio diferentes" }
    val joined = ByteArrayOutputStream()
    read.forEachIndexed { index, (_, pcm) ->
        val from = if (index == 0) 0 else leadingSilence(pcm)
        val to = if (index == read.lastIndex) pcm.size else soundEnd(pcm)
        if (to > from) joined.write(pcm, from, to - from)
    }
    val samples = joined.toByteArray()
    val frames = (samples.size / format.frameSize).toLong()
    AudioInputStream(samples.inputStream(), format, frames).use {
        AudioSystem.write(it, AudioFileFormat.Type.WAVE, target)
    }
}

/** Bytes before the first audible little-endian 16-bit sample. */
private fun leadingSilence(pcm: ByteArray): Int =
    (0 until pcm.size - 1 step 2).firstOrNull { audible(pcm, it) } ?: 0

/** Bytes up to the end of the last audible sample. */
private fun soundEnd(pcm: ByteArray): Int =
    (pcm.size - 2 downTo 0 step 2).firstOrNull { audible(pcm, it) }?.plus(2) ?: pcm.size

private fun audible(pcm: ByteArray, at: Int): Boolean =
    abs((pcm[at + 1].toInt() shl 8) or (pcm[at].toInt() and 0xff)) > AUDIBLE

/** About -50 dB. */
private const val AUDIBLE = 100

/** Brazilian voices from `say -v ?`: premium, then enhanced, then Luciana, then the rest. */
fun portugueseVoices(listing: String): List<String> = listing.lines()
    .filter { "pt_BR" in it }
    .map { it.substringBefore("pt_BR").trim() }
    .distinct()
    .sortedBy { name ->
        when {
            name.contains("Premium", ignoreCase = true) -> 0
            name.contains("Enhanced", ignoreCase = true) || name.contains("Aprimorad", ignoreCase = true) -> 1
            name.startsWith("Luciana") -> 2
            else -> 3
        }
    }
