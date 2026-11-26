package pet.platform.macos

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import javax.sound.sampled.AudioSystem

fun interface SpeechPlayer {
    /** Returns when [file] has been heard to its end, holding still while [paused]. Cancelling cuts it off. */
    suspend fun play(file: File, paused: StateFlow<Boolean>)
}

/**
 * Plays from inside the app because `afplay` can't be paused: a suspended player skips, on resuming, whatever
 * should have been heard meanwhile.
 */
class LineSpeechPlayer : SpeechPlayer {
    override suspend fun play(file: File, paused: StateFlow<Boolean>) = withContext(Dispatchers.IO) {
        AudioSystem.getAudioInputStream(file).use { audio ->
            val format = audio.format
            // A short buffer, so that pausing and cutting off take effect at once.
            val buffer = (format.frameRate / BUFFERS_PER_SECOND).toInt() * format.frameSize
            val line = AudioSystem.getSourceDataLine(format)
            line.open(format, buffer)
            try {
                val chunk = ByteArray(buffer / 2 / format.frameSize * format.frameSize)
                line.start()
                while (true) {
                    if (paused.value) {
                        // Stopping keeps what is buffered, to be heard on resuming.
                        line.stop()
                        paused.first { !it }
                        line.start()
                    }
                    ensureActive()
                    val read = audio.read(chunk)
                    if (read < 0) break
                    line.write(chunk, 0, read)
                }
                line.drain()
            } finally {
                line.flush()
                line.close()
            }
        }
    }

    private companion object {
        const val BUFFERS_PER_SECOND = 10
    }
}
