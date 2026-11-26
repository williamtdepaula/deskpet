package pet.platform.windows

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pet.domain.ActionExecutor
import pet.domain.ActionOutcome
import pet.domain.AssistantAction
import pet.domain.FileOpKind
import pet.domain.Notifier
import pet.domain.ProcessRunner
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.nio.file.Files
import kotlin.time.Duration.Companion.seconds

/** The folders holding the Start menu shortcuts, which are the apps that can be opened by name. */
fun startMenuFolders(environment: Map<String, String> = System.getenv()): List<File> =
    listOfNotNull(environment["APPDATA"], environment["ProgramData"])
        .map { File(it, "Microsoft/Windows/Start Menu/Programs") }

/** The shortcut called [name], or the only one starting with it. Uninstallers are never offered. */
internal fun findShortcut(name: String, folders: List<File>): File? {
    val shortcuts = folders.flatMap { folder -> folder.walkTopDown().filter { it.extension.equals("lnk", true) } }
        .filterNot { shortcut -> UNINSTALLERS.any { shortcut.name.contains(it, ignoreCase = true) } }
    shortcuts.firstOrNull { it.nameWithoutExtension.equals(name, ignoreCase = true) }?.let { return it }
    return shortcuts.filter { it.nameWithoutExtension.startsWith(name, ignoreCase = true) }.singleOrNull()
}

private val UNINSTALLERS = listOf("uninstall", "desinstalar")

/**
 * File operations are limited to the user's folder, outside AppData, and never destroy data: replaced files go
 * to the Recycle Bin.
 */
class WindowsActionExecutor(
    private val home: File,
    private val moveToTrash: (File) -> Boolean = { Desktop.getDesktop().moveToTrash(it) },
    private val shortcutFolders: List<File> = startMenuFolders(),
    private val launch: (File) -> Unit = { Desktop.getDesktop().open(it) },
    private val browser: (URI) -> Unit = { Desktop.getDesktop().browse(it) },
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ActionExecutor {
    override suspend fun execute(action: AssistantAction): ActionOutcome = withContext(dispatcher) {
        runCatching {
            when (action) {
                is AssistantAction.OpenApp -> open(action.name)
                is AssistantAction.OpenUrl -> browse(action.url)
                is AssistantAction.FileOperation -> perform(action)
            }
        }.getOrElse { failure("Não consegui: ${it.message}") }
    }

    private fun open(name: String): ActionOutcome {
        val shortcut = name.takeIf { it.isNotBlank() }?.let { findShortcut(it.trim(), shortcutFolders) }
            ?: return failure("Não encontrei o app \"$name\".")
        launch(shortcut)
        return success("Abrindo ${shortcut.nameWithoutExtension}!")
    }

    /** Web addresses only: other schemes could open files or drive other apps. */
    private fun browse(url: String): ActionOutcome {
        val address = runCatching { URI(url) }.getOrNull()
        val web = address?.scheme?.lowercase() in WEB_SCHEMES && !address?.rawAuthority.isNullOrBlank()
        if (address == null || !web) return failure("Só abro endereços http ou https (recusei $url).")
        browser(address)
        return success("Abrindo ${address.rawAuthority}!")
    }

    private fun perform(action: AssistantAction.FileOperation): ActionOutcome {
        val source = resolve(action.path) ?: return outsideHome(action.path)
        return when (action.kind) {
            FileOpKind.DELETE -> when {
                !source.exists() -> missing(source)
                moveToTrash(source) -> success("${source.name} foi para a Lixeira.")
                else -> failure("Não consegui mover ${source.name} para a Lixeira.")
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

    /** Paths are compared as paths, which on Windows ignores case. */
    private fun resolve(path: String): File? {
        val expanded = if (path == "~" || path.startsWith("~/") || path.startsWith("~\\")) {
            home.path + path.drop(1)
        } else {
            path
        }
        val file = File(expanded).takeIf { it.isAbsolute }?.canonicalFile ?: return null
        val root = home.canonicalFile.toPath()
        val protected = File(home, "AppData").canonicalFile.toPath()
        val target = file.toPath()
        val inside = target != root && target.startsWith(root) && !target.startsWith(protected)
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

/** Reads the title and then the body from stdin. */
private const val BALLOON = """
Add-Type -AssemblyName System.Windows.Forms
${'$'}title = [Console]::In.ReadLine()
${'$'}body = [Console]::In.ReadToEnd()
${'$'}icon = New-Object System.Windows.Forms.NotifyIcon
${'$'}icon.Icon = [System.Drawing.SystemIcons]::Information
${'$'}icon.Visible = ${'$'}true
${'$'}icon.ShowBalloonTip(5000, ${'$'}title, ${'$'}body, 'None')
Start-Sleep -Seconds 6
${'$'}icon.Dispose()
"""

class WindowsNotifier(private val processes: ProcessRunner) : Notifier {
    override suspend fun notify(title: String, body: String) {
        processes.powerShell(BALLOON, "${title.replace('\n', ' ')}\n$body", 15.seconds)
    }
}
