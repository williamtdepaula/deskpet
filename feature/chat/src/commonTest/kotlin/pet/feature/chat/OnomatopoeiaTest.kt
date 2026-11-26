package pet.feature.chat

import pet.domain.SpeciesId
import pet.domain.SpokenPart
import pet.domain.SpokenPart.Words
import kotlin.test.Test
import kotlin.test.assertEquals

class OnomatopoeiaTest {
    private val dog = SpokenPart.Call(SpeciesId.DOG)
    private val duck = SpokenPart.Call(SpeciesId.DUCK)
    private val cat = SpokenPart.Call(SpeciesId.CAT)
    @Test
    fun replacesCallsAnywhereInTheAnswer() = assertEquals(
        listOf(
            dog,
            Words("Oi, oi! Que alegria te ver por aqui,"),
            dog,
            Words("Tô aqui do seu lado. O que vamos fazer hoje?"),
        ),
        spokenParts(
            "Au au! Oi, oi! Que alegria te ver por aqui, au au! Tô aqui do seu lado. O que vamos fazer hoje?",
            SpeciesId.DOG,
        ),
    )

    @Test
    fun understandsEachAnimal() {
        assertEquals(listOf(duck, Words("Vamos lá."), duck), spokenParts("*quá quá* Vamos lá. Quack!", SpeciesId.DUCK))
        assertEquals(listOf(Words("Claro,"), cat), spokenParts("Claro, miau!", SpeciesId.CAT))
        assertEquals(listOf(cat, Words("Abrindo.")), spokenParts("Miaaau~ Abrindo.", SpeciesId.CAT))
        assertEquals(listOf<SpokenPart>(dog), spokenParts("Auau!", SpeciesId.DOG))
    }

    @Test
    fun leavesOrdinaryWordsAlone() {
        listOf(
            "Quando quiser, qualquer coisa!" to SpeciesId.DUCK,
            "Aumentei o volume do Pau." to SpeciesId.DOG,
            "Au revoir" to SpeciesId.DOG,
            "Mia chegou." to SpeciesId.CAT,
        ).forEach { (text, species) -> assertEquals(listOf<SpokenPart>(Words(text)), spokenParts(text, species)) }
    }

    @Test
    fun greetsOnlyWhenTheAnswerDoesNotOpenWithACall() {
        assertEquals("Au au! Oi", greeted("Oi", SpeciesId.DOG))
        assertEquals("Woof! Oi", greeted("Woof! Oi", SpeciesId.DOG))
    }
}
