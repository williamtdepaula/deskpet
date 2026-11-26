package pet.platform.macos

import pet.domain.PetSounds
import pet.domain.ProcessRequest
import pet.domain.ProcessRunner
import pet.domain.SpeciesId
import java.io.File
import kotlin.time.Duration.Companion.seconds

/** Plays the recording of each animal, staying silent when there is none. */
class AfplaySounds(
    private val processes: ProcessRunner,
    private val recording: (SpeciesId) -> File?,
) : PetSounds {
    override suspend fun play(species: SpeciesId, volume: Double) {
        val file = recording(species) ?: return
        val command = listOf("/usr/bin/afplay", "-v", volume.toString(), file.absolutePath)
        processes.run(ProcessRequest(command, timeout = 10.seconds))
    }
}
