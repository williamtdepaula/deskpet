package pet.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pet.data.db.PetDatabase
import pet.domain.AiProvider
import pet.domain.BehaviorId
import pet.domain.ChatMessage
import pet.domain.ChatRepository
import pet.domain.ChatSession
import pet.domain.Clock
import pet.domain.Corner
import pet.domain.Hotkey
import pet.domain.Memory
import pet.domain.MemoryRepository
import pet.domain.Mood
import pet.domain.MoodState
import pet.domain.Needs
import pet.domain.PetState
import pet.domain.PetStateRepository
import pet.domain.RequestLogEntry
import pet.domain.RequestLogRepository
import pet.domain.SIZE_LEVELS
import pet.domain.Settings
import pet.domain.SettingsRepository
import pet.domain.SpeciesId
import pet.domain.Timestamp

class SqlMemoryRepository(
    private val database: PetDatabase,
    private val clock: Clock,
    private val dispatcher: CoroutineDispatcher,
) : MemoryRepository {
    override suspend fun save(content: String, tags: Set<String>) = withContext(dispatcher) {
        database.petQueries.insertMemory(content, tags.joinToString(","), clock.now().epochMillis)
        Unit
    }

    override suspend fun search(query: String, limit: Int): List<Memory> = withContext(dispatcher) {
        val all = database.petQueries.allMemories().executeAsList().map { row ->
            Memory(row.id, row.content, row.tags.split(",").filter(String::isNotBlank).toSet(), Timestamp(row.created_at))
        }
        rankMemories(all, query, limit)
    }
}

class SqlRequestLogRepository(
    private val database: PetDatabase,
    private val dispatcher: CoroutineDispatcher,
) : RequestLogRepository {
    override suspend fun append(entry: RequestLogEntry) = withContext(dispatcher) {
        database.petQueries.insertRequest(
            entry.text, entry.brainId, entry.action, if (entry.success) 1L else 0L, entry.at.epochMillis,
        )
        Unit
    }
}

class SqlChatRepository(
    private val database: PetDatabase,
    private val clock: Clock,
    private val dispatcher: CoroutineDispatcher,
) : ChatRepository {
    override suspend fun sessions(): List<ChatSession> = withContext(dispatcher) {
        database.petQueries.allSessions().executeAsList().map { ChatSession(it.id, it.title, Timestamp(it.updated_at)) }
    }

    override suspend fun create(title: String): Long = withContext(dispatcher) {
        database.transactionWithResult {
            database.petQueries.insertSession(title, clock.now().epochMillis)
            database.petQueries.lastInsertedId().executeAsOne()
        }
    }

    override suspend fun messages(sessionId: Long): List<ChatMessage> = withContext(dispatcher) {
        database.petQueries.sessionMessages(sessionId).executeAsList().map { ChatMessage(it.from_user == 1L, it.content) }
    }

    override suspend fun append(sessionId: Long, message: ChatMessage) = withContext(dispatcher) {
        database.transaction {
            database.petQueries.insertMessage(sessionId, if (message.fromUser) 1L else 0L, message.text)
            database.petQueries.touchSession(clock.now().epochMillis, sessionId)
        }
    }

    override suspend fun delete(sessionId: Long) = withContext(dispatcher) {
        database.transaction {
            database.petQueries.deleteSessionMessages(sessionId)
            database.petQueries.deleteSession(sessionId)
        }
    }
}

class SqlPetStateRepository(
    private val database: PetDatabase,
    private val dispatcher: CoroutineDispatcher,
) : PetStateRepository {
    override suspend fun load(): PetState? = withContext(dispatcher) {
        database.petQueries.petState().executeAsOneOrNull()?.let { row ->
            PetState(
                needs = Needs(row.hunger, row.energy, row.affection, row.amusement),
                mood = MoodState(
                    Mood.entries.find { it.name == row.mood } ?: Mood.NEUTRAL,
                    Timestamp(row.mood_since),
                    decode(row.mood_pressure) { key, value -> Mood.entries.find { it.name == key }?.to(value.toDouble()) },
                ),
                lastInteractionAt = Timestamp(row.last_interaction_at),
                lastSimulatedAt = Timestamp(row.last_simulated_at),
                cooldowns = decode(row.cooldowns) { key, value ->
                    BehaviorId.entries.find { it.name == key }?.to(Timestamp(value.toLong()))
                },
            )
        }
    }

    override suspend fun save(state: PetState) = withContext(dispatcher) {
        database.petQueries.savePetState(
            state.needs.hunger,
            state.needs.energy,
            state.needs.affection,
            state.needs.amusement,
            state.mood.current.name,
            state.mood.since.epochMillis,
            state.mood.pressure.entries.joinToString(";") { "${it.key.name}=${it.value}" },
            state.lastInteractionAt.epochMillis,
            state.lastSimulatedAt.epochMillis,
            state.cooldowns.entries.joinToString(";") { "${it.key.name}=${it.value.epochMillis}" },
        )
        Unit
    }

    private fun <K, V> decode(text: String, entry: (String, String) -> Pair<K, V>?): Map<K, V> = text
        .split(";")
        .mapNotNull { part -> part.split("=").takeIf { it.size == 2 }?.let { entry(it[0], it[1]) } }
        .toMap()
}

class SqlSettingsRepository(
    private val database: PetDatabase,
    private val dispatcher: CoroutineDispatcher,
) : SettingsRepository {
    private val current = MutableStateFlow(read())
    private val writes = Mutex()
    override val settings: StateFlow<Settings> = current.asStateFlow()

    override suspend fun update(transform: (Settings) -> Settings) = writes.withLock {
        val next = transform(current.value)
        withContext(dispatcher) { write(next) }
        current.value = next
    }

    private fun read(): Settings {
        val stored = database.petQueries.allSettings().executeAsList().associate { it.key to it.value_ }
        val defaults = Settings()
        return Settings(
            species = SpeciesId.entries.find { it.name == stored["species"] } ?: defaults.species,
            petName = stored["petName"] ?: defaults.petName,
            scale = stored["scale"]?.toIntOrNull()?.coerceIn(SIZE_LEVELS) ?: defaults.scale,
            homeCorner = Corner.entries.find { it.name == stored["homeCorner"] } ?: defaults.homeCorner,
            hotkey = stored["hotkey"]?.let(Hotkey::decode) ?: defaults.hotkey,
            pauseHotkey = stored["pauseHotkey"]?.let(Hotkey::decode) ?: defaults.pauseHotkey,
            voiceEnabled = stored["voiceEnabled"]?.toBooleanStrictOrNull() ?: defaults.voiceEnabled,
            animalSounds = stored["animalSounds"]?.toBooleanStrictOrNull() ?: defaults.animalSounds,
            voiceName = stored["voiceName"] ?: defaults.voiceName,
            specialEventsFrequency = stored["specialEvents"]?.toDoubleOrNull() ?: defaults.specialEventsFrequency,
            autoQuiet = stored["autoQuiet"]?.toBooleanStrictOrNull() ?: defaults.autoQuiet,
            aiProvider = AiProvider.entries.find { it.name == stored["aiProvider"] } ?: defaults.aiProvider,
            aiProviderDecided = stored["aiProviderDecided"]?.toBooleanStrictOrNull() ?: defaults.aiProviderDecided,
            claudeModel = stored["claudeModel"] ?: defaults.claudeModel,
            forgetHistory = stored["forgetHistory"]?.toBooleanStrictOrNull() ?: defaults.forgetHistory,
            city = stored["city"] ?: defaults.city,
            openAtLoginApplied = stored["openAtLoginApplied"]?.toBooleanStrictOrNull() ?: defaults.openAtLoginApplied,
        )
    }

    private fun write(settings: Settings) = database.transaction {
        mapOf(
            "species" to settings.species.name,
            "petName" to settings.petName,
            "scale" to settings.scale.toString(),
            "homeCorner" to settings.homeCorner.name,
            "hotkey" to settings.hotkey.encode(),
            "pauseHotkey" to settings.pauseHotkey.encode(),
            "voiceEnabled" to settings.voiceEnabled.toString(),
            "animalSounds" to settings.animalSounds.toString(),
            "voiceName" to settings.voiceName,
            "specialEvents" to settings.specialEventsFrequency.toString(),
            "autoQuiet" to settings.autoQuiet.toString(),
            "aiProvider" to settings.aiProvider.name,
            "aiProviderDecided" to settings.aiProviderDecided.toString(),
            "claudeModel" to settings.claudeModel,
            "forgetHistory" to settings.forgetHistory.toString(),
            "city" to settings.city,
            "openAtLoginApplied" to settings.openAtLoginApplied.toString(),
        ).forEach { (key, value) -> database.petQueries.saveSetting(key, value) }
    }
}
