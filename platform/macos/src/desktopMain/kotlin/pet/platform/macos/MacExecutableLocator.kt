package pet.platform.macos

import pet.domain.ExecutableLocator
import pet.domain.ProcessRequest
import pet.domain.ProcessRunner
import java.io.File
import kotlin.time.Duration.Companion.seconds

/** Apps opened from Finder get a minimal PATH, so common install locations are checked first. */
class MacExecutableLocator(private val processes: ProcessRunner, private val home: String) : ExecutableLocator {
    override suspend fun find(name: String): String? {
        val common = listOf("$home/.local/bin", "$home/.claude/local", "/opt/homebrew/bin", "/usr/local/bin")
            .map { File(it, name) }
            .firstOrNull { it.canExecute() }
        if (common != null) return common.absolutePath
        val shell = processes.run(
            ProcessRequest(listOf("/bin/zsh", "-lic", "command -v -- \"$1\"", "zsh", name), timeout = 10.seconds),
        )
        return shell.stdout.trim().lines().lastOrNull()?.takeIf { it.startsWith("/") && File(it).canExecute() }
    }
}
