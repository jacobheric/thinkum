package dev.tapline

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SwipeTest {
    @Test fun noisyGlides() = runBlocking {
        val results = SwipeTrials.run(EngineTest.english.swipe)
        results.forEach { println(it) }
        assertTrue(results[0].hits >= 490)
        assertTrue(results[1].hits >= 735)
        assertTrue(results[2].hits * 100 >= results[2].total * 73)
    }

    @Test fun toleratesDriftAndRecognizesShortWords() {
        val w = centers.getValue('w')
        assertFalse(isGlide('w', listOf(w, Pt(w.x + .88f, w.y + .1f), Pt(w.x + .2f, w.y))))
        assertTrue(isGlide('w', listOf(w, Pt(w.x + .64f, w.y))))
        assertTrue(isGlide('t', "test".map { centers.getValue(it) }))
        assertFalse(isGlide('a', listOf(centers.getValue('a'))))
    }

    @Test fun digitsShareTheTopRow() {
        for ((keys, expected) in listOf("rpqk" to "401k", "rpeb" to "403b", "work" to "work", "park" to "park")) {
            val path = keys.map { centers.getValue(it) }
            assertEquals(expected, EngineTest.english.swipe.decode(path, "", Habits()).first())
        }
    }

    @Test fun newSpellingWorksAfterOneUse() {
        val word = "zorbit"
        val path = word.map { centers.getValue(it) }
        val habits = Habits()
        val swipe = EngineTest.english.swipe
        assertFalse(word in swipe.decode(path, "", habits))
        habits.learn("", word)
        assertEquals(word, swipe.decode(path, "", habits).first())
        habits.learn("", word, -1)
        assertFalse(word in swipe.decode(path, "", habits))
    }

    @Test fun contextBreaksCloseCalls() {
        val swipe = EngineTest.english.swipe
        val path = "of".map { centers.getValue(it) }
        val ambiguous = listOf(Pt(7.96f, .5f), path.last())
        val preferOf = WordLikelihood { if (it == "of") .42f else 0f }
        val preferIf = WordLikelihood { if (it == "if") .42f else 0f }
        assertEquals("of", swipe.decode(ambiguous, "test", Habits(), preferOf).first())
        assertEquals("if", swipe.decode(ambiguous, "see", Habits(), preferIf).first())
        assertEquals("of", swipe.decode(path, "see", Habits(), preferIf).first())
    }
}
