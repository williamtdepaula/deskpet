package pet.platform.windows

import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What can only be checked on a real Windows; elsewhere these pass without doing anything. */
class WindowsOnlyTest {
    private val windows = System.getProperty("os.name").startsWith("Windows")

    /** `claude --tools ""` depends on the empty argument reaching the program. */
    @Test
    fun emptyArgumentsReachTheProgram() {
        if (!windows) return
        val script = java.io.File.createTempFile("args", ".ps1").apply {
            writeText("Write-Output \$args.Count")
            deleteOnExit()
        }
        val process = ProcessBuilder(
            "powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script.absolutePath,
            "--tools", "", "--next",
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        assertTrue(process.waitFor(30, TimeUnit.SECONDS))
        assertEquals("3", output)
    }

    @Test
    fun nativeCallsLoad() {
        if (!windows) return
        WindowsScreenSensor().quietReasons()
        assertTrue(WindowsInputSensor().idleTime().inWholeMilliseconds >= 0)
        WindowsOverlayWindowStyler().makeOverlay("no such window", 0)
    }
}
