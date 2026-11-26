package pet.platform.macos

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pet.domain.ActionExecutor
import pet.domain.ActionOutcome
import pet.domain.AssistantAction
import pet.domain.FileOpKind
import pet.domain.Notifier
import pet.domain.ProcessRequest
import pet.domain.ProcessRunner
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.nio.file.Files
import kotlin.time.Duration.Companion.seconds

/** File operations are limited to the home folder and never destroy data: replaced files go to the Trash. */
class MacActionExecutor(
    private val processes: ProcessRunner,
    private val home: File,
    private val moveToTrash: (File) -> Boolean = { Desktop.getDesktop().moveToTrash(it) },
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ActionExecutor {
    override suspend fun execute(action: AssistantAction): ActionOutcome = when (action) {
        is AssistantAction.OpenApp -> open(action.name)
        is AssistantAction.OpenUrl -> browse(action.url)
        is AssistantAction.FileOperation -> withContext(dispatcher) {
            runCatching { perform(action) }.getOrElse { failure("Não consegui: ${it.message}") }
        }
    }

    private suspend fun open(name: String): ActionOutcome {
        if (name.isBlank() || name.startsWith("-") || '/' in name) return failure("Nome de app inválido.")
        val output = processes.run(ProcessRequest(listOf("/usr/bin/open", "-a", name), timeout = 15.seconds))
        return if (output.exitCode == 0) success("Abrindo $name!") else failure("Não encontrei o app \"$name\".")
    }

    /** Web addresses only: other schemes could open files or drive other apps. */
    private suspend fun browse(url: String): ActionOutcome {
        val address = runCatching { URI(url) }.getOrNull()
        val web = address?.scheme?.lowercase() in WEB_SCHEMES && !address?.rawAuthority.isNullOrBlank()
        if (!web) return failure("Só abro endereços http ou https (recusei $url).")
        val output = processes.run(ProcessRequest(listOf("/usr/bin/open", url), timeout = 15.seconds))
        return if (output.exitCode == 0) success("Abrindo ${address?.rawAuthority}!") else failure("Não consegui abrir $url.")
    }

    private fun perform(action: AssistantAction.FileOperation): ActionOutcome {
        val source = resolve(action.path) ?: return outsideHome(action.path)
        return when (action.kind) {
            FileOpKind.DELETE -> when {
                !source.exists() -> missing(source)
                moveToTrash(source) -> success("${source.name} foi para o Lixo.")
                else -> failure("Não consegui mover ${source.name} para o Lixo.")
            }
            FileOpKind.MOVE -> {
                val target = action.destination ?: return failure("Faltou o destino.")
                var destination = resolve(target) ?: return outsideHome(target)
                if (destination.isDirectory) destination = File(destination, source.name)
                when {
                    !source.exists() -> missing(source)
                    destination.exists() -> failure("Já existe um arquivo em ${destination.path}; não sobrescrevi.")
                    else -> {
                        destination.parentFile.mkdirs()
                        Files.move(source.toPath(), destination.toPath())
                        success("Movido para ${destination.path}.")
                    }
                }
            }
            FileOpKind.WRITE -> {
                val content = action.content ?: return failure("Faltou o conteúdo.")
                if (source.isDirectory) return failure("${source.path} é uma pasta.")
                if (source.exists() && !moveToTrash(source)) return failure("Não consegui guardar a versão antiga.")
                source.parentFile.mkdirs()
                source.writeText(content)
                success("Arquivo ${source.name} gravado.")
            }
        }
    }

    private fun resolve(path: String): File? {
        val expanded = if (path == "~" || path.startsWith("~/")) home.path + path.drop(1) else path
        val file = File(expanded).takeIf { it.isAbsolute }?.canonicalFile ?: return null
        val root = home.canonicalFile.path + File.separator
        val protected = File(home, "Library").canonicalFile.path
        val inside = file.path.startsWith(root) && file.path != protected && !file.path.startsWith("$protected/")
        return file.takeIf { inside }
    }

    private fun success(message: String) = ActionOutcome(true, message)
    private fun failure(message: String) = ActionOutcome(false, message)
    private fun missing(file: File) = failure("Não encontrei ${file.path}.")
    private fun outsideHome(path: String) = failure("Só mexo em arquivos da sua pasta pessoal (recusei $path).")

    private companion object {
        val WEB_SCHEMES = setOf("http", "https")
    }
}

/** The text is passed as script arguments, never interpolated into AppleScript. */
class MacNotifier(private val processes: ProcessRunner) : Notifier {
    override suspend fun notify(title: String, body: String) {
        processes.run(
            ProcessRequest(
                listOf(
                    "/usr/bin/osascript",
                    "-e", "on run argv",
                    "-e", "display notification (item 2 of argv) with title (item 1 of argv)",
                    "-e", "end run",
                    "--", title, body,
                ),
                timeout = 10.seconds,
            ),
        )
    }
}
