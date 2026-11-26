package pet.assistant

import pet.domain.ActionExecutor
import pet.domain.AssistantAction
import pet.domain.Brain
import pet.domain.BrainRequest
import pet.domain.BrainResult
import pet.domain.Clock
import pet.domain.MemoryRepository
import pet.domain.Mood
import pet.domain.PetEvent
import pet.domain.WeatherService
import pet.domain.timeLabel

/** Deterministic rules for trivial commands, so they never spend the Claude quota. */
class QuickCommandBrain(
    private val executor: ActionExecutor,
    private val memories: MemoryRepository,
    private val weather: WeatherService,
    private val clock: Clock,
) : Brain {
    override val id = "quick"

    override suspend fun handle(request: BrainRequest): BrainResult? {
        val text = request.text.trim().trimEnd('.', '!', ' ')
        val question = text.trimEnd('?', ' ')
        return time(question) ?: forecast(question) ?: openSite(text) ?: open(text) ?: remember(text) ?: thanks(text)
    }

    private fun time(question: String): BrainResult? =
        if (TIME.matches(question)) BrainResult.Reply("Agora são ${clock.timeLabel()}.") else null

    private suspend fun forecast(question: String): BrainResult? =
        if (WEATHER.matches(question)) BrainResult.Reply(weather.report().message()) else null

    private suspend fun openSite(text: String): BrainResult? {
        val address = SITE.matchEntire(text)?.groupValues?.get(1) ?: return null
        if (address.endsWith(".app", ignoreCase = true)) return null
        val url = if ("://" in address) address else "https://$address"
        val outcome = executor.execute(AssistantAction.OpenUrl(url))
        return if (outcome.success) BrainResult.Reply(outcome.message, speak = true) else null
    }

    private suspend fun open(text: String): BrainResult? {
        val name = OPEN.matchEntire(text)?.groupValues?.get(1)?.trim() ?: return null
        val outcome = executor.execute(AssistantAction.OpenApp(name))
        // An unknown app may be a sentence this rule misread, so let the next brain try.
        return if (outcome.success) BrainResult.Reply(outcome.message, speak = true) else null
    }

    private suspend fun remember(text: String): BrainResult? {
        val content = REMEMBER.matchEntire(text)?.groupValues?.get(1)?.trim() ?: return null
        memories.save(content)
        return BrainResult.Reply("Anotado! Vou lembrar disso.", moodHint = Mood.HAPPY)
    }

    private fun thanks(text: String): BrainResult? {
        if (!THANKS.matches(text)) return null
        return BrainResult.Reply("De nada! Adoro ajudar.", moodHint = Mood.RADIANT, event = PetEvent.Thanked)
    }

    private companion object {
        val OPTIONS = setOf(RegexOption.IGNORE_CASE)

        // Only whole, plain questions about here and now; anything richer ("o clima em Paris") goes to Claude.
        private const val ASK = """(?:(?:me\s+)?(?:diz|diga|fala|fale)\s+|(?:voc[êe]|vc)\s+sabe\s+)?"""
        private const val HERE = """(?:,?\s+(?:agora|hoje|a[íi]|aqui|por\s+aqui|l[áa]\s+fora))*"""
        private const val IS = """(?:\s+(?:[ée]|est[áa]|t[áa]|anda|faz|fazem|s[ãa]o|temos))?"""
        val TIME = Regex(
            ASK + """(?:que\s+horas?(?:\s+(?:s[ãa]o|[ée]|tem))?|qual\s+(?:[ée]\s+)?(?:a\s+hora|o\s+hor[áa]rio)|as\s+horas)""" + HERE,
            OPTIONS,
        )
        val WEATHER = Regex(
            ASK + "(?:" +
                """(?:qual|como)$IS\s+(?:o\s+)?(?:clima|tempo)$IS|""" +
                """(?:qual$IS\s+)?(?:a\s+)?(?:temperatura|previs[ãa]o(?:\s+do\s+tempo)?)$IS|""" +
                """quantos?\s+graus$IS|""" +
                """(?:ser[áa]\s+que\s+)?(?:vai\s+chover|(?:est[áa]|t[áa])\s+chovendo)""" +
                ")" + HERE,
            OPTIONS,
        )
        val OPEN = Regex("""(?:abra|abre|abrir)\s+(?:(?:o|a)\s+)?(?:(?:app|aplicativo)\s+)?([\p{L}\p{N}][\p{L}\p{N} .+\-]{0,39})""", OPTIONS)
        val SITE = Regex(
            """(?:abra|abre|abrir|acesse|acessa|acessar)\s+(?:(?:o|a)\s+)?(?:(?:site|página|pagina)\s+(?:(?:do|da)\s+)?)?""" +
                """((?:https?://)?(?:[\p{L}\p{N}\-]+\.)+\p{L}{2,}(?::\d+)?(?:[/?#]\S*)?)""",
            OPTIONS,
        )
        val REMEMBER = Regex("""(?:lembre|lembra|anote|anota)(?:-se)?(?:\s+(?:de|aí))?\s+que\s+(.+)""", OPTIONS + RegexOption.DOT_MATCHES_ALL)
        val THANKS = Regex("""(?:muito\s+)?(?:obrigad[oa]|valeu|brigad[oa])(?:\s+\p{L}+)?""", OPTIONS)
    }
}
