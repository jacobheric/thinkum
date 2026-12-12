package dev.tapline

import org.junit.Assert.*
import org.junit.Test

class PhraseTest {
    private fun Habits.type(text: String) {
        var prior = ""
        for (word in text.split(' ')) {
            learn(prior, word)
            prior += "$word "
        }
    }

    @Test fun familiarPhrases() {
        val habits = Habits()
        for ((prompt, ending) in mapOf(
            "a penny " to "saved is a penny earned",
            "A penny saved " to "is a penny earned",
            "remember a penny saved is a " to "penny earned",
            "take me " to "out to the ballgame",
            "Take me out to the " to "ballgame",
            "thanks for the " to "heads up",
            "I’ll be there in " to "a few minutes",
            "long  time " to "no see",
            "see you " to null, "take " to null, "a. penny " to null,
            "a\npenny " to null, "a penny saved is a penny earned " to null
        )) assertEquals(prompt, ending, habits.completion(prompt))
    }

    @Test fun repeatedWordsInOrderBeatTheStockEnding() {
        val habits = Habits()
        val text = "take me down to the little red boathouse"
        habits.type(text)
        assertEquals("out to the ballgame", habits.completion("take me "))
        habits.type(text)
        assertEquals("down to the little red boathouse", habits.completion("Take me "))
        assertEquals("the little red boathouse", habits.completion("please take me down to "))
        assertTrue(habits.counts.keys.all { it.count { c -> c == ' ' } <= 1 })
        assertTrue(habits.sequences.keys.all { it.startsWith('#') && ' ' !in it })
        habits.learn("take me down to the little red", "boathouse", -1)
        assertEquals("down to the little red", habits.completion("take me "))
    }

    @Test fun noJoiningUnrelatedPhrases() {
        val habits = Habits()
        repeat(2) {
            habits.type("purple moon rises")
            habits.type("moon rises over water")
        }
        assertEquals("rises", habits.completion("purple moon "))
        repeat(2) { habits.type("purple moon sets behind clouds") }
        assertNull(habits.completion("purple moon "))
        habits.type("purple moon sets behind clouds")
        assertEquals("sets behind clouds", habits.completion("purple moon "))
    }

    @Test fun multiwordAcceptanceAndUndo() {
        val habits = Habits()
        repeat(2) { habits.learn("seven green ", "birds in a row") }
        assertEquals("in a row", habits.completion("seven green birds "))
        habits.learn("seven green ", "birds in a row", -1)
        assertNull(habits.completion("seven green birds "))
        habits.learn("seven green ", "birds in a row", -1)
        assertTrue(habits.counts.isEmpty() && habits.sequences.isEmpty())
    }

    @Test fun limitedSpaceFavorsFrequentPhrases() {
        val habits = Habits()
        repeat(3) { habits.type("meet under the copper clock") }
        repeat(1200) { i ->
            val id = ('a' + i / 676).toString() + ('a' + i / 26 % 26) + ('a' + i % 26)
            habits.learn("we are waiting on the steps beside the fountain", "guest$id")
        }
        assertTrue(habits.counts.size <= 1500)
        assertTrue(habits.sequences.size <= 6000)
        assertEquals("the copper clock", habits.completion("meet under "))
    }

    @Test fun mixedTypingAndBoundaries() {
        val habits = Habits()
        val (context, words) = Cursor("bring a", "", 0).learning("kite", append = true)!!
        repeat(2) { habits.learn(context, words) }
        assertEquals("kite", habits.completion("bring a "))
        assertNull(habits.completion("bring. a "))
        assertNull(Cursor("order 490832 blue ", "", 0).learning("kite"))
        assertNull(Cursor("a@b.com ", "", 0).learning("kite"))
        assertNull(Cursor("with me ", "x", 0).learning("later"))
    }
}
