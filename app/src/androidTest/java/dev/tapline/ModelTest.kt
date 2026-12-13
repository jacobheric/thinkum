package dev.tapline

import android.content.ContextWrapper
import android.os.Bundle
import java.util.UUID
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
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
            repeat(2) { memory.learn("seven green ", "birds by the window") }
            val fresh = Memory(test)
            fresh.start(true)
            assertEquals(listOf("zorbit"), fresh.habits.favorites("see"))
            assertEquals("by the window", fresh.habits.completion("seven green birds "))
            fresh.start(false)
            assertTrue(fresh.habits.counts.isEmpty())
            assertNull(fresh.habits.completion("seven green birds "))
            fresh.learn("see", "hidden")
            fresh.learn("seven green ", "hidden birds")
            assertFalse(test.vocabulary.contains("hidden"))
            assertFalse(test.vocabulary.contains("green hidden"))
            test.settings.edit().putBoolean(LEARN, false).commit()
            fresh.start(true)
            assertTrue(fresh.habits.counts.isEmpty())
            assertNull(fresh.habits.completion("seven green birds "))
            test.vocabulary.edit().clear().commit()
            test.settings.edit().putBoolean(LEARN, true).commit()
            fresh.start(true)
            assertTrue(fresh.habits.counts.isEmpty())
            assertNull(fresh.habits.completion("seven green birds "))
        } finally {
            test.deleteSharedPreferences(prefix + "settings")
            test.deleteSharedPreferences(prefix + "vocabulary")
        }
    }

    @Test fun spacebarLayout() = inst.runOnMainSync {
        val pressed = mutableListOf<String>()
        val keyboard = Keyboard(inst.targetContext, { pressed.add(it) }, {}, {}, {})
        val width = keyboard.resources.displayMetrics.widthPixels
        fun key(name: String): View {
            val views = arrayListOf<View>()
            keyboard.findViewsWithText(views, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            return views.first { it.contentDescription == name }
        }
        keyboard.reset(Mode(true, false, false))
        for (page in listOf("?123", "=\\<", "ABC", "Emoji", "ABC")) {
            keyboard.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            keyboard.layout(0, 0, width, keyboard.measuredHeight)
            val space = key("Space")
            val board = space.parent as View
            val unit = board.width / 10f
            val row = listOf(key("Emoji"), key(","), key("."), space, key("Enter"))
            assertTrue(row.zipWithNext().all { (left, right) -> left.right < right.left })
            assertTrue(space.left / unit in 4.25f..4.35f)
            assertTrue(space.right / unit in 8.4f..8.5f)
            assertTrue(key("Enter").left / unit in 8.5f..8.6f)
            val oldCenters = listOf(4.5f, 7f, 8f)
            for (x in oldCenters) {
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val touch = MotionEvent.obtain(now, now, action, unit * x, space.y + space.height / 2, 0)
                    assertTrue(board.dispatchTouchEvent(touch))
                    touch.recycle()
                }
            }
            assertTrue(space.performLongClick())
            assertTrue(key(".").performLongClick())
            assertEquals(listOf(SPACE, SPACE, SPACE, DICTATE, "..."), pressed)
            pressed.clear()
            key(page).performClick()
        }
    }

    @Test fun fullPhrasePreview() = inst.runOnMainSync {
        val context = inst.targetContext
        val keyboard = Keyboard(context, {}, {}, {}, {})
        val width = context.resources.displayMetrics.widthPixels
        fun layout() {
            keyboard.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            keyboard.layout(0, 0, width, keyboard.measuredHeight)
        }
        fun label(text: String): TextView {
            val views = arrayListOf<View>()
            keyboard.findViewsWithText(views, text, View.FIND_VIEWS_WITH_TEXT)
            return views.single { (it as? TextView)?.text == text } as TextView
        }
        keyboard.reset(Mode(true, false, false))
        layout()
        val height = keyboard.height
        keyboard.show(listOf("test", "text", "treat"))
        layout()
        for (word in listOf("test", "text", "treat")) {
            assertTrue(label(word).width > width * 0.31)
        }
        val edit = "meat → meet"
        var changes = 0
        keyboard.offer(0, "✦ tomorrow") {}
        keyboard.offer(2, edit) { changes++ }
        layout()
        assertEquals(height, keyboard.height)
        assertEquals(0, changes)
        label("✦ tomorrow")
        label("text")
        label(edit).performClick()
        assertEquals(1, changes)
        keyboard.show(listOf("test", "text", "treat"))
        label("text").isPressed = true
        keyboard.offer(1, edit) { changes++ }
        label("text").isPressed = false
        label("text").performClick()
        assertEquals(1, changes)
        val habits = Habits()
        repeat(2) { habits.learn("purple moon ", "rises over the bay") }
        for (prefix in listOf("a penny", "take me", "this is a test", "purple moon")) {
            val text = habits.completion(prefix)!!
            var accepted = false
            keyboard.show(listOf("test", "text", "treat"))
            keyboard.offer(0, "✦ $text") { accepted = true }
            layout()
            assertEquals(height, keyboard.height)
            val first = label("✦ $text")
            val clipped = (0 until first.lineCount).any { first.layout.getEllipsisCount(it) > 0 }
            first.performClick()
            assertEquals(!clipped, accepted)
            if (clipped) {
                layout()
                assertEquals(height, keyboard.height)
                val preview = label("✦ $text")
                assertTrue((0 until preview.lineCount).all { preview.layout.getEllipsisCount(it) == 0 })
                preview.performClick()
            }
            assertTrue(accepted)
            report("$prefix at ${width}px, expanded preview = $clipped")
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
            assertTrue(results[2].hits * 100 >= results[2].total * 84)

            val path = "seeing".map { centers.getValue(it) }
            val choices = swipe.rank(path, "are", Habits(), ai.forecast("we are ").likelihood)
            assertEquals("seeing", choices.first().word)
            assertEquals("setting", ai.reviewSwipe("we are ", choices, "up"))
            assertNull(ai.reviewSwipe("we are ", choices, "things"))
            assertNull(ai.reviewSwipe("we are ", choices.take(1), "up"))
            assertNull(ai.reviewSwipe("we are ", choices.filter { it.word != "setting" }.take(2), "up"))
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
                "see you in the morning" to null,
                "this is a test" to null,
                "i'll be there in a few minutes" to null,
                "take me out to the ballgame" to null,
                "a penny saved is a penny earned" to null,
                "do you want to grab coffee" to null,
                "we can eat meat at the park" to null
            )
            var passed = 0
            for ((text, expected) in cases) {
                val before = SystemClock.elapsedRealtime()
                val result = ai.proofread(text, habits)?.applyTo(text)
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
