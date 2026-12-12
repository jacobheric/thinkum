package dev.tapline

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    companion object {
        val english by lazy { Words(java.util.zip.GZIPInputStream(File("src/main/assets/small_en.msgpack.gz").inputStream())) }
    }

    @Test fun safeCorrections() {
        for ((bad, good) in mapOf("Teh" to "The", "thnaks" to "thanks", "becuase" to "because",
            "tomorow" to "tomorrow", "meetign" to "meeting", "thibk" to "think", "dont" to "don't",
            "yuo" to "you", "mesage" to "message", "fridayy" to "friday")) {
            assertEquals(bad, good, english.predict("", bad, Habits()).correction)
        }
        for (word in listOf("cool", "well", "ill", "its", "lol", "idk", "brb", "TYVM", "WTF", "ReactJS", "same", "us", "yep")) {
            assertNull(word, english.predict("", word, Habits()).correction)
        }
    }

    @Test fun learnsAndForgets() {
        val habits = Habits()
        repeat(3) { habits.learn("meet", "zorbit") }
        assertEquals("zorbit", english.predict("meet ", "", habits).picks.first())
        assertEquals("zorbit", english.predict("meet ", "zo", habits).picks.first())
        assertNull(english.predict("", "zorbit", habits).correction)
        habits.learn("meet", "456")
        assertFalse(habits.counts.containsKey("456"))
        habits.counts.clear()
        assertFalse("zorbit" in english.predict("meet ", "", habits).picks)
    }

    @Test fun prefixAndContext() {
        assertTrue("tomorrow" in english.predict("", "tomorr", Habits()).picks)
        assertEquals("way", english.predict("on my ", "", Habits()).picks.first())
        assertEquals("know", english.predict("let me ", "", Habits()).picks.first())
    }

    @Test fun fieldSafety() {
        val text = android.text.InputType.TYPE_CLASS_TEXT
        val private = Mode.from(text, android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertTrue(private.words && private.private)
        for (variation in listOf(0x10, 0x20, 0x80, 0x90, 0xe0, 0xd0, android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)) {
            assertFalse(Mode.from(text or variation, 0).words)
        }
        assertFalse(Mode.from(android.text.InputType.TYPE_CLASS_NUMBER, 0).words)
        for (draft in listOf("http://a.test", "a@b.net", "code 123456", "a".repeat(220))) {
            assertFalse(Cursor(draft, "", 0).allowAI)
        }
        assertFalse(Cursor("hi there", "x", 0).allowAI)
        assertTrue(Cursor("hi there", "", 0).allowAI)
    }

    @Test fun inlineEdits() {
        val text = Mode(true, false, false)
        val at = Cursor("can we meat at the park", "", 0)
        assertTrue(at.canSuggest(text) && at.canProofread)
        assertFalse(at.canComplete)
        assertTrue(at.copy(before = at.before + " ").canComplete)
        assertFalse(at.copy(before = "can we ").canProofread)
        assertFalse(at.canSuggest(text.copy(private = true)))
        assertFalse(at.canSuggest(text.copy(words = false)))
        assertFalse(at.copy(after = "x").canSuggest(text))
        assertFalse(at.copy(before = "meet at example.com/path").canSuggest(text))
        val edit = Correction(9, "meat", "meet")
        assertEquals("meat → meet", edit.label)
        assertEquals("meat and meet at home!  ", edit.applyTo("meat and meat at home!  "))
    }

    @Test fun dictationSpacing() {
        for ((before, after, expected) in listOf(
            Triple("", "", "see you "),
            Triple("OK", "", " see you "),
            Triple("OK ", "", "see you "),
            Triple("(", ")", "see you"),
            Triple("I'll", " soon", " see you"),
            Triple("I'll ", "there", "see you "),
            Triple("I'll ", "!", "see you")
        )) {
            assertEquals(expected, Cursor(before, after, 0).insertion("see you"))
        }
    }

    @Test fun swipeWithNoise() {
        for (word in listOf("hello", "thanks", "tomorrow", "where", "coffee", "text", "home", "love", "good", "you")) {
            val points = word.mapIndexed { i, c -> centers.getValue(c).let { Pt(it.x + .15f, it.y + if (i % 2 == 0) .1f else -.1f) } }
            val options = english.swipe.decode(points, "", Habits())
            assertTrue("$word -> $options", word in options)
        }
        assertTrue(english.swipe.decode(listOf(Pt(1f, 1f)), "", Habits()).isEmpty())
    }

}
