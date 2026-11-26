package pet.feature.chat

import pet.domain.SpeciesId
import pet.domain.SpokenPart

/** [text] in the order it is heard, with every "quack", "au au" or "miau" turned into the animal's sound. */
fun spokenParts(text: String, species: SpeciesId): List<SpokenPart> = buildList {
    fun words(stretch: String) {
        // Loose punctuation around a call is nothing to read.
        if (stretch.any(Char::isLetterOrDigit)) add(SpokenPart.Words(stretch.trim()))
    }
    var read = 0
    calls.getValue(species).findAll(text).forEach { call ->
        words(text.substring(read, call.range.first))
        add(SpokenPart.Call(species))
        read = call.range.last + 1
    }
    words(text.substring(read))
}

/** [text] opening with the animal's call, adding it when the answer came without one. */
fun greeted(text: String, species: SpeciesId): String {
    if (spokenParts(text, species).firstOrNull() is SpokenPart.Call) return text
    val call = when (species) {
        SpeciesId.DUCK -> "Quack!"
        SpeciesId.DOG -> "Au au!"
        SpeciesId.CAT -> "Miau!"
    }
    return "$call $text"
}

/** Calls said in a row, such as "au au, au!", count as a single one. */
private val calls: Map<SpeciesId, Regex> = SpeciesId.entries.associateWith { species ->
    val call = when (species) {
        SpeciesId.DUCK -> """qu[aá]+(?:ck|c|k)|quá+"""
        // A lone "au" only counts when punctuated.
        SpeciesId.DOG -> """au+(?:[\s,!\-]*au+)+|au+(?=\s*[!,.…])|wo+f+|a+rf+"""
        SpeciesId.CAT -> """mi+a+u+|meo+w+"""
    }
    Regex("""[*_"“(]*(?:(?<!\p{L})(?:$call)(?!\p{L})[\s*_"”),.!?…~:;\-–—]*)+""", RegexOption.IGNORE_CASE)
}
