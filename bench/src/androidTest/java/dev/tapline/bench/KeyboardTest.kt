package dev.tapline.bench

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Point
import android.graphics.Rect
import android.os.Bundle
import android.os.ParcelFileDescriptor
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

    private fun trace(points: List<Point>) {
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
        tap("Switch keyboard")
        Thread.sleep(550)
        val window = automation.executeShellCommand("dumpsys window")
        val picker = ParcelFileDescriptor.AutoCloseInputStream(window).bufferedReader().use {
            it.lineSequence().any { line -> "mCurrentFocus=" in line && "IME Switcher Menu" in line }
        }
        if (picker) {
            report("The globe opens the system keyboard picker")
            automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        } else error("Missing system keyboard picker")
    }

    private fun typing() {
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
        draft("tomorr")
        tap("tomorrow")
        assertEquals("tomorrow ", value())
        report("Swipe, punctuation and completion passed")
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
    }

    private fun password() {
        bench.onActivity {
            it.field.setText("")
            it.field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        Thread.sleep(350)
        tap("t")
        assertFalse(layout().any { it.text?.contains("Fix") == true })
        assertEquals("t", value())
        report("Password input passed")
    }

    private fun inlineSuggestions() {
        draft("this is a ")
        val height = imeHeight()
        val key = position("t")
        val fix = position("✦ Fix")
        trace("test".map { position(it.toString()) })
        assertEquals("this is a test ", value())
        val alternative = position("text")
        val next = position("✦ of the emergency broadcast system")
        assertTrue(kotlin.math.abs(fix.y - next.y) <= 1)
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

        draft("can we meat at the park")
        tap("✦ Fix")
        find("Use fix  ·  meat → meet")
        assertEquals(height, imeHeight())
        tap("Cancel")
        assertEquals("can we meat at the park", value())
        assertEquals(fix, position("✦ Fix"))
        assertEquals(height, imeHeight())
        report("Fix preview and cancel kept the keyboard at ${height}px")
    }

    private fun context() {
        fun waitForOutput(): String? {
            val start = SystemClock.uptimeMillis()
            do {
                val result = layout().mapNotNull { it.text?.toString() }.firstOrNull {
                    it.startsWith("Use fix") || it.startsWith("No edit") || it.startsWith("Model unavailable")
                }
                if (result != null) {
                    report("$result after " + (SystemClock.uptimeMillis() - start) + " ms")
                    return result
                }
                Thread.sleep(110)
            } while (SystemClock.uptimeMillis() - start < 13500)
            return null
        }
        var fixes = 0
        for (line in listOf("i'd same we should leave around noon", "it would be really cool it the weather cleared up tonight")) {
            draft(line)
            tap("✦ Fix")
            val result = waitForOutput()
            assertEquals(line, value())
            if (result?.startsWith("Use fix") == true) {
                tap(result)
                assertNotEquals(line, value())
                tap("Backspace")
                assertEquals(line, value())
                fixes++
            }
        }
        draft("do you want to grab")
        tap("Space")
        tap("✦ coffee")
        assertEquals("do you want to grab coffee ", value())
        assertEquals("Expected both fixes", 2, fixes)
        draft("i'd same we should leave around noon ")
        tap("✦ Fix")
        val fixed = waitForOutput() ?: error("Expected a fix")
        tap(fixed)
        assertEquals("i'd say we should leave around noon ", value())
        draft("can we meat at the park")
        tap("✦ Fix")
        draft("new draft")
        Thread.sleep(750)
        assertEquals("new draft", value())
        assertFalse(layout().any { it.text?.startsWith("Use fix") == true })
        report("Trailing space and stale result checks passed")
    }
}
