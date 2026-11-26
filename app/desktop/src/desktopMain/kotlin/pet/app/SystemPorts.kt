package pet.app

import pet.domain.Clock
import pet.domain.RandomSource
import pet.domain.SpeciesId
import pet.domain.Timestamp
import java.io.File
import java.time.LocalTime
import kotlin.random.Random

class SystemClock : Clock {
    override fun now() = Timestamp(System.currentTimeMillis())
    override fun hourOfDay() = LocalTime.now().hour
    override fun minuteOfHour() = LocalTime.now().minute
}

class KotlinRandom(private val random: Random = Random.Default) : RandomSource {
    override fun nextDouble() = random.nextDouble()
}

val isWindows: Boolean = System.getProperty("os.name").startsWith("Windows")

private fun dataFolder(home: File): File = if (isWindows) {
    File(System.getenv("APPDATA") ?: File(home, "AppData/Roaming").path, "PetAssistente")
} else {
    File(home, "Library/Application Support/PetAssistente")
}

class AppDirectories(val home: File) {
    // Keeps the folder of the former app name, where the memories, conversations and settings already are.
    val data = dataFolder(home).apply { mkdirs() }
    val database = File(data, "pet.db")
    val claudeWorkspace = File(data, "claude").apply { mkdirs() }
    val log = File(data, "app.log")
    val lock = File(data, "app.lock")

    /**
     * The sound of [species]: the user's own file in the `sounds` data folder, otherwise the one shipped in
     * `assets/sounds`, copied out of the app so the system player can read it.
     */
    fun recording(species: SpeciesId): File? {
        val names = SOUND_FORMATS.map { "${species.name.lowercase()}.$it" }
        names.map { File(data, "sounds/$it") }.firstOrNull { it.isFile }?.let { return it }
        return names.firstNotNullOfOrNull { name ->
            javaClass.getResourceAsStream("/sounds/$name")?.use { bundled ->
                File(data, "bin/sounds/$name").apply {
                    parentFile.mkdirs()
                    outputStream().use(bundled::copyTo)
                }
            }
        }
    }

    /** The speech helper shipped with the app, made executable if packaging dropped the bit. */
    fun speechHelper(): File? {
        val resources = System.getProperty("compose.application.resources.dir") ?: return null
        val bundled = File(resources, "stt-helper").takeIf { it.isFile } ?: return null
        if (bundled.canExecute()) return bundled
        val copy = File(data, "bin/stt-helper")
        copy.parentFile.mkdirs()
        bundled.copyTo(copy, overwrite = true)
        copy.setExecutable(true)
        return copy
    }

    private companion object {
        val SOUND_FORMATS = listOf("wav", "mp3", "m4a", "aiff")
    }
}
