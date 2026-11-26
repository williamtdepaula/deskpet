package pet.platform.windows

import pet.domain.ExecutableLocator
import pet.domain.LoginItem
import pet.domain.ProcessRequest
import pet.domain.ProcessRunner
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

/**
 * Only real `.exe` files are accepted: a `.cmd` wrapper goes through the command prompt, which would mangle
 * (and could execute) the text passed as arguments.
 */
class WindowsExecutableLocator(private val processes: ProcessRunner, private val home: String) : ExecutableLocator {
    override suspend fun find(name: String): String? {
        val installed = File(home, ".local/bin/$name.exe")
        if (installed.isFile) return installed.absolutePath
        val found = processes.run(ProcessRequest(listOf("where.exe", "$name.exe"), timeout = 10.seconds))
        return found.stdout.lines().map { it.trim() }.firstOrNull { it.endsWith(".exe", true) && File(it).isFile }
    }
}

/** The user's `Run` registry key. [executable] is the installed `.exe`, or null outside an installation. */
class WindowsLoginItem(
    private val executable: String?,
    private val registry: (List<String>) -> Boolean = ::reg,
) : LoginItem {
    override val available: Boolean = executable != null

    override fun isEnabled(): Boolean = registry(listOf("query", KEY, "/v", NAME))

    override fun setEnabled(enabled: Boolean): Boolean = when {
        !enabled -> !isEnabled() || registry(listOf("delete", KEY, "/v", NAME, "/f"))
        executable == null -> false
        // The quotes are part of the value, so a path with spaces stays one program.
        else -> registry(listOf("add", KEY, "/v", NAME, "/t", "REG_SZ", "/d", "\\\"$executable\\\"", "/f"))
    }

    private companion object {
        const val KEY = """HKCU\Software\Microsoft\Windows\CurrentVersion\Run"""
        const val NAME = "DeskPet"
    }
}

private fun reg(arguments: List<String>): Boolean = runCatching {
    val process = ProcessBuilder(listOf("reg.exe") + arguments)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0
}.getOrDefault(false)
