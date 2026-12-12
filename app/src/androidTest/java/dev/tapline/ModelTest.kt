package dev.tapline

import android.content.ContextWrapper
import android.os.Bundle
import java.util.UUID
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ModelTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun report(text: String) = inst.sendStatus(2, Bundle().apply { putString("stream", "\n$text\n") })

    @Test fun personalDictionary() {
        val prefix = UUID.randomUUID().toString()
        val test = object : ContextWrapper(inst.targetContext) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences(prefix + name, mode)
        }
        try {
            val memory = Memory(test)
            memory.start(true)
            assertTrue(memory.active)
            repeat(3) { memory.learn("see", "zorbit") }
            val fresh = Memory(test)
            fresh.start(true)
            assertEquals(listOf("zorbit"), fresh.habits.favorites("see"))
            fresh.start(false)
            assertTrue(fresh.habits.counts.isEmpty())
            fresh.learn("see", "hidden")
            assertFalse(test.vocabulary.contains("hidden"))
            test.settings.edit().putBoolean(LEARN, false).commit()
            fresh.start(true)
            assertTrue(fresh.habits.counts.isEmpty())
            test.vocabulary.edit().clear().commit()
            test.settings.edit().putBoolean(LEARN, true).commit()
            fresh.start(true)
            assertTrue(fresh.habits.counts.isEmpty())
        } finally {
            test.deleteSharedPreferences(prefix + "settings")
            test.deleteSharedPreferences(prefix + "vocabulary")
        }
    }

    @Test fun contextualSwiping() = runBlocking {
        val assets = inst.targetContext.assets
        val swipe = Words(assets.open("small_en.msgpack")).swipe
        loadModel(assets).use { ai ->
            val results = SwipeTrials.run(swipe, ai)
            results.forEach { report(it.toString()) }
            assertTrue(results[0].hits >= 530)
            assertTrue(results[1].hits >= 805)
        }
    }

    @Test fun packagedEngine() = runBlocking {
        val assets = inst.targetContext.assets
        val words = Words(assets.open("small_en.msgpack"))
        val habits = Habits()
        assertEquals("the", words.predict("", "teh", habits).correction)
        val start = SystemClock.elapsedRealtime()
        loadModel(assets).use { ai ->
            report("Model loaded in " + (SystemClock.elapsedRealtime() - start) + " ms")
            val cases = listOf(
                "i'd same we should leave around noon" to "i'd say we should leave around noon",
                "it would be really cool it the weather cleared up tonight" to "it would be really cool if the weather cleared up tonight",
                "can we meat at the park" to "can we meet at the park",
                "i'll be hone soon" to "i'll be home soon",
                "i'm on my way" to null,
                "have a good night" to null,
                "see you in the morning" to null
            )
            var passed = 0
            for ((text, expected) in cases) {
                val before = SystemClock.elapsedRealtime()
                val result = ai.fix(text, habits)
                report("$text -> $result in " + (SystemClock.elapsedRealtime() - before) + " ms")
                if (result == expected) passed++
            }
            for (text in listOf("do you want to grab", "i'll be there in", "i'm on my", "how are", "see you", "can we")) {
                val before = SystemClock.elapsedRealtime()
                val term = ai.complete(text, habits)
                report("$text -> $term in " + (SystemClock.elapsedRealtime() - before) + " ms")
                assertNotNull(term)
            }
            assertEquals(cases.size, passed)
        }
    }
}
