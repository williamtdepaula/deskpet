package pet.platform.macos

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pet.domain.ExecutableLocator
import pet.domain.ProcessOutput
import pet.domain.ProcessRequest
import pet.domain.ProcessRunner
import java.io.File

class JvmProcessRunner(private val dispatcher: CoroutineDispatcher = Dispatchers.IO) : ProcessRunner {
    override suspend fun run(request: ProcessRequest): ProcessOutput = withContext(dispatcher) {
        val builder = ProcessBuilder(request.command)
        request.workingDirectory?.let { builder.directory(File(it).apply { mkdirs() }) }
        builder.environment().keys.removeAll(request.unsetEnvironment)
        val process = builder.start()
        val stdout = async { runInterruptible { process.inputStream.bufferedReader().readText() } }
        val stderr = async { runInterruptible { process.errorStream.bufferedReader().readText() } }
        try {
            val finished = withTimeoutOrNull(request.timeout) {
                runInterruptible {
                    // A process that exits without reading its input is not an error.
                    runCatching { process.outputStream.use { it.write(request.stdin.orEmpty().toByteArray()) } }
                    process.waitFor()
                }
            }
            if (finished == null) kill(process)
            ProcessOutput(finished ?: -1, stdout.await(), stderr.await(), timedOut = finished == null)
        } finally {
            // Covers cancellation: closing the process also unblocks the readers.
            if (process.isAlive) kill(process)
        }
    }

    private fun kill(process: Process) {
        process.descendants().forEach { it.destroyForcibly() }
        process.destroyForcibly()
    }
}
