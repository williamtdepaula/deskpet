package pet.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import pet.domain.AiProvider
import pet.domain.BehaviorId
import pet.domain.ChatMessage
import pet.domain.Clock
import pet.domain.Hotkey
import pet.domain.HotkeyKey
import pet.domain.HotkeyModifier
import pet.domain.Mood
import pet.domain.PetState
import pet.domain.SpeciesId
import pet.domain.Timestamp
import java.io.File
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RepositoriesTest {
    private val database = openDatabase("")
    private val clock = object : Clock {
        override fun now() = Timestamp(5)
        override fun hourOfDay() = 10
    }

    @Test
    fun petStateRoundTrips() = runTest {
        val repository = SqlPetStateRepository(database, Dispatchers.Unconfined)
        assertNull(repository.load())
        val newborn = PetState.newborn(Timestamp(7))
        val state = newborn.copy(
            mood = newborn.mood.copy(pressure = mapOf(Mood.HAPPY to 0.5)),
            cooldowns = mapOf(BehaviorId.TANTRUM to Timestamp(99)),
        )
        repository.save(state)
        assertEquals(state, repository.load())
    }

    @Test
    fun memoriesAreFoundByKeywordIgnoringAccents() = runTest {
        val repository = SqlMemoryRepository(database, clock, Dispatchers.Unconfined)
        repository.save("Meu café é sem açúcar")
        repository.save("A reunião é na sexta")
        assertEquals(listOf("Meu café é sem açúcar"), repository.search("como tomo cafe?", 5).map { it.content })
    }

    @Test
    fun settingsPersist() = runTest {
        val custom = Hotkey(setOf(HotkeyModifier.CONTROL, HotkeyModifier.SHIFT), HotkeyKey.K)
        assertEquals(AiProvider.NONE, SqlSettingsRepository(database, Dispatchers.Unconfined).settings.value.aiProvider)
        SqlSettingsRepository(database, Dispatchers.Unconfined).update {
            it.copy(aiProvider = AiProvider.CLAUDE_CODE)
        }
        SqlSettingsRepository(database, Dispatchers.Unconfined).update {
            it.copy(species = SpeciesId.CAT, scale = 1, hotkey = custom, pauseHotkey = Hotkey(emptySet(), HotkeyKey.F6))
        }
        val reloaded = SqlSettingsRepository(database, Dispatchers.Unconfined).settings.value
        assertEquals(SpeciesId.CAT to 1, reloaded.species to reloaded.scale)
        assertEquals(custom, reloaded.hotkey)
        assertEquals(AiProvider.CLAUDE_CODE, reloaded.aiProvider)
        assertEquals("F6", reloaded.pauseHotkey.label)
    }

    @Test
    fun settingsFromEarlierVersionsAreStillUnderstood() = runTest {
        database.petQueries.saveSetting("scale", "4")
        database.petQueries.saveSetting("hotkey", "CONTROL_OPTION_SPACE")
        val loaded = SqlSettingsRepository(database, Dispatchers.Unconfined).settings.value
        assertEquals(3, loaded.scale)
        assertEquals("⌃⌥ Espaço", loaded.hotkey.label)
        assertEquals(Hotkey.PAUSE_SPEECH, loaded.pauseHotkey)
    }

    @Test
    fun conversationsAreKeptApartAndCanBeDeleted() = runTest {
        var time = 0L
        val ticking = object : Clock {
            override fun now() = Timestamp(++time)
            override fun hourOfDay() = 10
        }
        val repository = SqlChatRepository(database, ticking, Dispatchers.Unconfined)
        val first = repository.create("primeira")
        val second = repository.create("segunda")
        repository.append(first, ChatMessage(true, "oi"))
        repository.append(second, ChatMessage(true, "olá"))
        repository.append(first, ChatMessage(false, "tudo bem?"))
        assertEquals(listOf(first, second), repository.sessions().map { it.id })
        assertEquals(listOf(ChatMessage(true, "oi"), ChatMessage(false, "tudo bem?")), repository.messages(first))
        repository.delete(first)
        assertEquals(listOf(second), repository.sessions().map { it.id })
        assertEquals(emptyList(), repository.messages(first))
    }

    @Test
    fun databasesFromTheFirstVersionGainTheChatTables() = runTest {
        val file = File.createTempFile("pet", ".db").apply { deleteOnExit() }
        DriverManager.getConnection("jdbc:sqlite:${file.path}").use { connection ->
            connection.createStatement().use { it.execute("PRAGMA user_version = 1") }
        }
        val repository = SqlChatRepository(openDatabase(file.path), clock, Dispatchers.Unconfined)
        repository.create("nova")
        assertEquals(listOf("nova"), repository.sessions().map { it.title })
    }
}
