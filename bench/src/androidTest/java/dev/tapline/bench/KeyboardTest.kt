package dev.tapline.bench

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Point
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class KeyboardTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val automation = inst.uiAutomation
    private lateinit var bench: ActivityScenario<Bench>

    private fun report(s: String) = inst.sendStatus(2, Bundle().apply { putString("stream", "\n$s\n") })

    private fun layout(): List<AccessibilityNodeInfo> {
        val root = automation.windows.find { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.root ?: return emptyList()
        if (root.packageName != "dev.tapline") return emptyList()
        fun walk(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = listOf(node) +
            (0 until node.childCount).mapNotNull(node::getChild).flatMap(::walk)
        return walk(root).filter { it.isVisibleToUser }
    }

    private fun find(label: String, wait: Int = 2500): AccessibilityNodeInfo {
        val start = SystemClock.uptimeMillis()
        do {
            val nodes = layout()
            nodes.find { it.contentDescription?.toString() == label }?.let { return it }
            if (label.length > 1) nodes.find { it.text?.toString() == label }?.let { return it }
            Thread.sleep(100)
        } while (SystemClock.uptimeMillis() - start < wait)
        error("No key $label in Thinkum")
    }

    private fun position(label: String): Point {
        val box = Rect()
        find(label).getBoundsInScreen(box)
        return Point(box.centerX(), box.centerY())
    }

    private fun imeHeight(): Int {
        var height = 0
        bench.onActivity { height = it.field.rootWindowInsets.getInsets(WindowInsets.Type.ime()).bottom }
        check(height > 0) { "Keyboard is hidden" }
        return height
    }

    private fun focus() {
        bench.onActivity { check(it.hasWindowFocus() && it.field.isFocused) { "Practice window lost focus" } }
    }

    private fun trace(points: List<Point>, holdMillis: Long = 0) {
        focus()
        val start = SystemClock.uptimeMillis()
        fun send(p: Point, action: Int) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, p.x.toFloat(), p.y.toFloat(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            check(automation.injectInputEvent(event, true))
            event.recycle()
        }
        send(points.first(), MotionEvent.ACTION_DOWN)
        points.drop(1).forEach {
            Thread.sleep(42)
            send(it, MotionEvent.ACTION_MOVE)
        }
        if (holdMillis > 0) Thread.sleep(holdMillis)
        send(points.last(), MotionEvent.ACTION_UP)
        Thread.sleep(110)
    }

    private fun tap(label: String) = trace(listOf(position(label)))

    private fun value(): String {
        var value = ""
        bench.onActivity { value = it.field.text.toString() }
        return value
    }

    private fun draft(text: String) {
        bench.onActivity {
            it.field.setText(text)
            it.field.setSelection(text.length)
        }
        Thread.sleep(150)
    }

    private fun runOnKeyboard(block: () -> Unit) {
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        bench = ActivityScenario.launch(Bench::class.java)
        bench.use {
            find("Space", 7000)
            Thread.sleep(450)
            block()
        }
    }

    @Test fun keyboard() = runOnKeyboard {
        typing()
        swipeSentence()
        inlineSuggestions()
        context()
        password()
    }

    @Test fun liveReview() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("online") == "yes")
        runOnKeyboard {
            val height = imeHeight()
            val keys = listOf("we", "are", "seeing", "up", "the", "tent")
            val positions = keys.flatMap { it.toList() }.distinct().associateWith { position(it.toString()) }
            fun sentence() {
                draft("")
                for (word in keys) {
                    trace(word.map { positions.getValue(it) })
                    Thread.sleep(140)
                }
            }
            sentence()
            val original = value()
            assertEquals("we are seeing up the tent ", original)
            val label = "✦ seeing → setting"
            val start = SystemClock.uptimeMillis()
            find(label, 20000)
            report("GPT suggestion after ${SystemClock.uptimeMillis() - start} ms")
            assertEquals(original, value())
            assertEquals(height, imeHeight())
            tap(label)
            if (value() == original) tap(label)
            assertEquals("we are setting up the tent ", value())
            tap("Backspace")
            assertEquals(original, value())
            report("Paid review, explicit accept and undo passed")
            sentence()
            Thread.sleep(1200)
            draft("different text")
            Thread.sleep(4200)
            assertEquals("different text", value())
            assertFalse(layout().any { it.text?.toString() == label })
            report("Stale remote response stayed hidden")
        }
    }

    private fun typing() {
        val space = position("Space")
        val oldSpace = position("t").x
        val oldEmoji = (position("u").x + position("i").x) / 2
        val oldPeriod = (position("i").x + position("o").x) / 2
        for (x in listOf(oldSpace, oldEmoji, oldPeriod)) trace(listOf(Point(x, space.y)))
        assertEquals("   ", value())
        report("Taps at the old space, emoji and period positions all type spaces")
        draft("")
        for (key in listOf("t", "e", "h", "Space")) tap(key)
        assertEquals("the ", value())
        tap("Backspace")
        assertEquals("teh", value())
        tap("Space")
        assertEquals("teh ", value())
        report("Autocorrect, undo and literal retype passed")
        draft("")
        trace("helo".map { position(it.toString()) })
        report("Swipe result " + value())
        assertEquals("hello ", value())
        tap(".")
        assertEquals("hello.", value())
        draft("")
        trace("helo".map { position(it.toString()) })
        trace(listOf(position(".")), holdMillis = 650)
        assertEquals("hello...", value())
        trace("you".map { position(it.toString()) })
        assertEquals("hello...you ", value())
        trace(listOf(position(".")), holdMillis = 650)
        tap("Space")
        assertEquals("hello...you... ", value())
        draft("tomorr")
        tap("tomorrow")
        assertEquals("tomorrow ", value())
        report("Swipe, punctuation and completion passed")
        draft("")
        for (key in listOf("?123", "2", "5", "0", "ABC", "k", "Space")) tap(key)
        assertEquals("250k ", value())
        draft("new ")
        trace("rpqk".map { position(it.toString()) })
        assertEquals("new 401k ", value())
        tap("Backspace")
        assertEquals("new ", value())
        report("Mixed numbers and letters worked by tap and swipe")
    }

    private fun swipeSentence() {
        draft("")
        val target = "this is a test of the emergency"
        val centers = target.filter { it.isLetter() }.toSet().associateWith { position(it.toString()) }
        val width = centers.getValue('t').x - centers.getValue('r').x
        check(centers.getValue('i').y == centers.getValue('t').y)
        for (word in target.split(' ')) {
            trace(word.mapIndexed { i, letter ->
                val key = centers.getValue(letter)
                val offset = if (i % 2 == 0) 1 else -1
                Point(key.x + offset * width / 5, key.y - offset * width / 7)
            })
        }
        assertEquals("$target ", value())
        report("Swipe sequence passed with offset touches")
        tap("Backspace")
        assertEquals("this is a test of the ", value())
        draft("this ")
        Thread.sleep(350)
        val i = centers.getValue('i')
        val s = centers.getValue('s')
        trace(listOf(Point(i.x - width / 2, i.y), s))
        assertEquals("this is ", value())
        report("Ambiguous swipe resolved with context")
        draft("")
        val t = centers.getValue('t')
        trace(listOf(t, Point(t.x + width * 9 / 10, t.y), Point(t.x + width / 5, t.y)))
        assertEquals("t", value())
        report("A drifting tap stayed a single letter")

        draft("we are ")
        Thread.sleep(300)
        trace("seeing".map { position(it.toString()) })
        assertEquals("we are seeing ", value())
        trace("up".map { position(it.toString()) })
        find("seeing → setting")
        assertEquals("we are seeing up ", value())
        tap("seeing → setting")
        assertEquals("we are setting up ", value())
        tap("Backspace")
        assertEquals("we are seeing up ", value())
        report("Reviewed adjacent swipes, accepted and undid the edit")
    }

    private fun password() {
        bench.onActivity {
            it.field.setText("")
            it.field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        Thread.sleep(350)
        tap("t")
        assertFalse(layout().any { it.text?.contains("→") == true || it.text?.startsWith("✦") == true })
        assertEquals("t", value())
        trace(listOf(position("Space")), holdMillis = 650)
        focus()
        assertEquals("t ", value())
        report("Holding space in a password field types a space without dictating")
    }

    private fun inlineSuggestions() {
        draft("this is a ")
        val height = imeHeight()
        val key = position("t")
        assertFalse(layout().any { it.text?.toString() == "✦ Fix" })
        trace("test".map { position(it.toString()) })
        assertEquals("this is a test ", value())
        val alternative = position("text")
        val next = position("✦ of the emergency broadcast system")
        assertTrue(kotlin.math.abs(alternative.y - next.y) <= 1)
        assertEquals(height, imeHeight())
        assertEquals(key, position("t"))
        assertEquals(alternative, position("text"))
        tap("text")
        assertEquals("this is a text ", value())
        assertEquals(height, imeHeight())
        tap("Backspace")
        assertEquals("this is a ", value())

        for ((start, ending) in listOf(
            "a penny" to "saved is a penny earned",
            "take me" to "out to the ballgame",
            "thanks for the" to "heads up"
        )) {
            draft(start)
            tap("Space")
            tap("✦ $ending")
            assertEquals("$start $ending ", value())
            assertEquals(height, imeHeight())
            tap("Backspace")
            assertEquals("$start ", value())
            report("Completed and undid $start $ending")
        }

        draft("i'll be there in ")
        val phrase = "✦ a few minutes"
        find(phrase)
        assertEquals(height, imeHeight())
        tap(phrase)
        assertEquals("i'll be there in a few minutes ", value())
        tap("Backspace")
        assertEquals("i'll be there in ", value())
        find(phrase)
        tap("x")
        assertEquals("i'll be there in x", value())
        assertFalse(layout().any { it.text == phrase })
        assertEquals(height, imeHeight())
        report("Inline completions, swipe alternatives and undo passed at ${height}px")
    }

    private fun context() {
        val height = imeHeight()
        for ((line, change, expected) in listOf(
            Triple("can we meat at the park", "meat → meet", "can we meet at the park"),
            Triple("i'd same we should leave around noon ", "same → say", "i'd say we should leave around noon "),
            Triple("it would be really cool it the weather cleared up tonight", "it → if",
                "it would be really cool if the weather cleared up tonight")
        )) {
            draft(line)
            assertFalse(layout().any { it.text == change })
            find(change, 5000)
            assertEquals(height, imeHeight())
            assertEquals(line, value())
            tap(change)
            assertEquals(expected, value())
            tap("Backspace")
            assertEquals(line, value())
            Thread.sleep(1600)
            assertFalse(layout().any { it.text == change })
        }
        report("Pause, tap to correct, undo and trailing spaces passed")
        draft("do you want to grab")
        tap("Space")
        tap("✦ coffee")
        assertEquals("do you want to grab coffee ", value())

        draft("can we meat at the park")
        Thread.sleep(575)
        draft("new draft")
        Thread.sleep(1250)
        assertEquals("new draft", value())
        assertFalse(layout().any { it.text?.contains("→") == true })
        report("Stale edits stayed hidden")
    }
}
