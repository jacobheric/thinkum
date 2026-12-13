package dev.tapline

import org.junit.Assert.*
import org.junit.Test

class SwipeReviewTest {
    private val choices = listOf(SwipeMatch("seeing", 0f, 0f), SwipeMatch("setting", .1f, 0f))

    @Test fun keepsOffsetsAndLearningAcrossCorrections() {
        val first = Cursor("We are ", "", 0)
        val second = Cursor("We are seeing ", "", 0)
        val last = Cursor("We are seeing UP ", "", 0)
        val passage = SwipeReview().add(first, second, "seeing", choices, first.learning("seeing", true))
            .add(second, last, "UP", listOf(SwipeMatch("up", 0f, 0f), SwipeMatch("off", 1f, .4f)),
                second.learning("UP", true))
        val edits = passage.corrections(listOf(1, 1))
        assertEquals("We are setting UP ", edits.first().applyTo(last.before))
        assertEquals("OFF", edits.last().replacement)
        val pending = passage.applying(edits.first())
        assertEquals(15, pending.words[1].start)
        assertEquals("We are " to "setting", pending.words[0].learned)
        assertEquals("We are setting " to "UP", pending.words[1].learned)
        assertTrue(passage.corrections(listOf(0, 0)).isEmpty())
        for (invalid in listOf(listOf(2, 0), listOf(0), listOf(1, -1))) {
            assertThrows(IllegalArgumentException::class.java) { passage.corrections(invalid) }
        }
    }

    @Test fun includesOnlyCurrentPublicSwipes() {
        val unknown = SwipeMatch("zorbit", -.2f, .02f, true)
        var run = SwipeReview()
        var cursor = Cursor("", "", 0)
        repeat(15) {
            val after = Cursor(cursor.before + "seeing ", "", 0)
            run = run.add(cursor, after, "seeing", choices + unknown, null)
            cursor = after
        }
        assertEquals(12, run.words.size)
        assertTrue(run.words.all { it.choices == choices })
        val newField = run.add(Cursor("new ", "", 0), Cursor("new seeing ", "", 0), "seeing", choices, null)
        assertEquals(1, newField.words.size)
        val after = Cursor(cursor.before + "zorbit ", "", 0)
        assertTrue(run.add(cursor, after, "zorbit", listOf(unknown) + choices, null).words.isEmpty())
        assertTrue(run.add(cursor, after, "seeing", choices, null).words.isEmpty())
    }

    @Test fun visibleRankStaysLocal() {
        val swipe = EngineTest.english.swipe
        val path = "the".map { centers.getValue(it) }
        val original = swipe.rank(path, "", Habits(), null)
        val wider = swipe.rank(path, "", Habits(), null, REVIEW_CHOICES)
        assertEquals(original, wider.take(12))
        assertTrue(wider.size in 13..64)
    }

    @Test fun preservesNumbers() {
        val row = ReviewWord(0, "401k", listOf(SwipeMatch("401k", 0f, 0f), SwipeMatch("work", 1f, .2f)))
        assertTrue(SwipeReview(listOf(row)).corrections(listOf(1)).isEmpty())
    }
}
