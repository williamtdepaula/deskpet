package pet.app

import androidx.compose.ui.window.application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.koin.core.context.startKoin
import java.io.File
import java.io.FileOutputStream
import java.io.PrintStream
import java.io.RandomAccessFile
import kotlin.system.exitProcess

fun main(arguments: Array<String>) {
    // Hides the app from the Dock and Cmd+Tab even when started outside the bundle.
    System.setProperty("apple.awt.UIElement", "true")
    System.setProperty("apple.awt.application.name", "DeskPet")

    val directories = AppDirectories(File(System.getProperty("user.home")))
    val lock = RandomAccessFile(directories.lock, "rw").channel.tryLock()
    if (lock == null) {
        System.err.println("O pet já está rodando.")
        exitProcess(0)
    }
    if (System.console() == null) logToFile(directories.log)

    val koin = startKoin { modules(appModules(directories)) }.koin
    // Before the UI, so the settings window already shows the result.
    if (!isWindows) runBlocking { applyOpenAtLoginDefault(koin.get(), koin.get()) }
    // Searching may have to ask the shell, so the pet does not wait for it.
    koin.get<CoroutineScope>().launch { applyAiDefault(koin.get(), koin.get()) }
    if ("--debug" in arguments) koin.get<AppViewModel>().showDebug(true)
    application { PetApp(koin) }
}

private fun logToFile(log: File) {
    if (log.length() > 1_000_000) log.delete()
    val stream = PrintStream(FileOutputStream(log, true), true)
    System.setOut(stream)
    System.setErr(stream)
}
