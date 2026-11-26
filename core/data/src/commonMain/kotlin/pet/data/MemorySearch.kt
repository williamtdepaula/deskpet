package pet.data

import pet.domain.Memory

private val STOPWORDS = setOf(
    "que", "com", "para", "por", "uma", "uns", "umas", "dos", "das", "meu", "minha", "qual", "quais",
    "como", "quando", "onde", "voce", "sobre", "isso", "esse", "essa", "este", "esta", "the",
)
private val ACCENTS = "áàâãäéèêëíìîïóòôõöúùûüç".zip("aaaaaeeeeiiiiooooouuuuc").toMap()

fun keywords(text: String): Set<String> = normalize(text)
    .split(Regex("[^a-z0-9]+"))
    .filter { it.length >= 3 && it !in STOPWORDS }
    .toSet()

/** Memories sharing the most keywords with [query] come first; ties keep the given (newest first) order. */
fun rankMemories(memories: List<Memory>, query: String, limit: Int): List<Memory> {
    val wanted = keywords(query)
    return memories
        .map { memory -> memory to keywords("${memory.content} ${memory.tags.joinToString(" ")}").count { it in wanted } }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .take(limit)
        .map { it.first }
}

private fun normalize(text: String): String =
    text.lowercase().map { ACCENTS[it] ?: it }.joinToString("")
