package pet.platform.windows

import pet.domain.ProcessOutput
import pet.domain.ProcessRequest
import pet.domain.ProcessRunner
import java.util.Base64
import kotlin.time.Duration

/**
 * Runs a fixed [script]. Anything that varies goes through [stdin], never into the script, so no text can be
 * run as a command. Both directions are UTF-8.
 */
internal suspend fun ProcessRunner.powerShell(script: String, stdin: String, timeout: Duration): ProcessOutput {
    val utf8 = "[Console]::InputEncoding = [Console]::OutputEncoding = New-Object Text.UTF8Encoding \$false\n"
    val encoded = Base64.getEncoder().encodeToString((utf8 + script).toByteArray(Charsets.UTF_16LE))
    val command = listOf("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded)
    return run(ProcessRequest(command, stdin = stdin, timeout = timeout))
}
