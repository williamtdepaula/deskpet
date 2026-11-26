package pet.platform.windows

import kotlinx.coroutines.test.runTest
import pet.domain.AssistantAction
import pet.domain.FileOpKind
import pet.domain.Hotkey
import pet.domain.HotkeyKey
import pet.domain.QuietReason
import java.io.File
import java.net.URI
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsAdaptersTest {
    private val home = Files.createTempDirectory("pet-home").toFile()
    private val trashed = mutableListOf<File>()
    private val opened = mutableListOf<File>()
    private val browsed = mutableListOf<URI>()
    private val menu = File(home, "menu").apply { mkdirs() }
    private val executor = WindowsActionExecutor(
        home,
        moveToTrash = { trashed.add(it); it.delete() },
        shortcutFolders = listOf(menu),
        launch = { opened.add(it) },
        browser = { browsed.add(it) },
    )

    @AfterTest
    fun cleanUp() {
        home.deleteRecursively()
    }

    private fun delete(path: String) = AssistantAction.FileOperation(FileOpKind.DELETE, path, null, null)

    @Test
    fun deletesOnlyInsideTheUserFolderAndOutsideAppData() = runTest {
        val file = File(home, "note.txt").apply { writeText("hi") }
        val secret = File(home, "AppData/secret.txt").apply { parentFile.mkdirs(); writeText("no") }
        assertTrue(executor.execute(delete("~/note.txt")).success)
        assertFalse(executor.execute(delete(secret.absolutePath)).success)
        assertFalse(executor.execute(delete(home.parentFile.absolutePath)).success)
        assertFalse(executor.execute(delete("~")).success)
        assertFalse(executor.execute(delete("~/../outside.txt")).success)
        assertEquals(listOf(file.canonicalFile), trashed)
        assertTrue(secret.exists())
    }

    @Test
    fun opensOnlyStartMenuShortcuts() = runTest {
        File(menu, "Google Chrome.lnk").writeText("")
        File(menu, "Uninstall Chrome.lnk").writeText("")
        assertTrue(executor.execute(AssistantAction.OpenApp("google")).success)
        assertFalse(executor.execute(AssistantAction.OpenApp("uninstall")).success)
        assertFalse(executor.execute(AssistantAction.OpenApp("cmd.exe /c del")).success)
        assertEquals(listOf("Google Chrome.lnk"), opened.map { it.name })
    }

    @Test
    fun browsesOnlyWebAddresses() = runTest {
        assertTrue(executor.execute(AssistantAction.OpenUrl("https://example.com")).success)
        assertFalse(executor.execute(AssistantAction.OpenUrl("file:///C:/Windows")).success)
        assertEquals(1, browsed.size)
    }

    @Test
    fun translatesHotkeys() {
        assertEquals(0x20, virtualKey(Hotkey.TALK.key))
        assertEquals(0x1, modifierMask(Hotkey.TALK))
        assertEquals('P'.code, virtualKey(HotkeyKey.P))
        assertEquals('7'.code, virtualKey(HotkeyKey.DIGIT_7))
        assertEquals(0x70, virtualKey(HotkeyKey.F1))
        assertEquals(0x7B, virtualKey(HotkeyKey.F12))
        HotkeyKey.entries.forEach { virtualKey(it) }
    }

    @Test
    fun readsTheNotificationState() {
        assertEquals(QuietReason.FULLSCREEN_APP, quietReason(3))
        assertNull(quietReason(5))
        assertNull(quietReason(6))
    }

    @Test
    fun writesTheQuotedPathToTheRunKey() {
        val calls = mutableListOf<List<String>>()
        val item = WindowsLoginItem("C:\\Apps\\Desk Pet\\DeskPet.exe") { calls.add(it); true }
        assertTrue(item.setEnabled(true))
        assertTrue("\\\"C:\\Apps\\Desk Pet\\DeskPet.exe\\\"" in calls.single())
    }
}
