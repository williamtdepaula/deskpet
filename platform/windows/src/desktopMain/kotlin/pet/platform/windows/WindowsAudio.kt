package pet.platform.windows

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pet.domain.PetSounds
import pet.domain.SpeciesId
import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

/** Returns when [file] has been heard to its end, holding still while [paused]. Cancelling cuts it off. */
internal suspend fun playAudio(file: File, paused: StateFlow<Boolean>, volume: Double = 1.0) =
    withContext(Dispatchers.IO) {
        AudioSystem.getAudioInputStream(file).use { audio ->
            val format = audio.format
            // A short buffer, so that pausing and cutting off take effect at once.
            val buffer = (format.frameRate / 10).toInt() * format.frameSize
            val line = AudioSystem.getSourceDataLine(format)
            line.open(format, buffer)
            try {
                val chunk = ByteArray(buffer / 2 / format.frameSize * format.frameSize)
                line.start()
                while (true) {
                    if (paused.value) {
                        line.stop()
                        paused.first { !it }
                        line.start()
                    }
                    ensureActive()
                    val read = audio.read(chunk)
                    if (read < 0) break
                    if (volume < 1.0) scale(chunk, read, format, volume)
                    line.write(chunk, 0, read)
                }
                line.drain()
            } finally {
                line.flush()
                line.close()
            }
        }
    }

/** Lowers 16-bit little-endian samples in place; other formats play as recorded. */
internal fun scale(pcm: ByteArray, length: Int, format: AudioFormat, volume: Double) {
    if (format.sampleSizeInBits != 16 || format.isBigEndian) return
    for (at in 0 until length - 1 step 2) {
        val sample = (pcm[at + 1].toInt() shl 8) or (pcm[at].toInt() and 0xff)
        val lowered = (sample * volume.coerceIn(0.0, 1.0)).toInt()
        pcm[at] = lowered.toByte()
        pcm[at + 1] = (lowered shr 8).toByte()
    }
}

/** Plays the recording of each animal, staying silent when there is none. Only WAV and AIFF can be read. */
class WindowsSounds(private val recording: (SpeciesId) -> File?) : PetSounds {
    override suspend fun play(species: SpeciesId, volume: Double) {
        val file = recording(species) ?: return
        runCatching { playAudio(file, MutableStateFlow(false), volume) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else it.printStackTrace() }
    }
}
