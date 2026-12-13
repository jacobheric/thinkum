package dev.tapline

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class CalibrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun View.tree(): List<View> = listOf(this) + if (this is ViewGroup)
        (0 until childCount).flatMap { getChildAt(it).tree() } else emptyList()

    private fun trace(board: View, path: List<Pt>) {
        val start = SystemClock.uptimeMillis()
        path.forEachIndexed { i, point ->
            val action = when (i) {
                0 -> MotionEvent.ACTION_DOWN
                path.lastIndex -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val event = MotionEvent.obtain(start, start + i, action,
                point.x * board.width / 10, point.y * board.height / 4, 0)
            board.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun checkEdges(scenario: ActivityScenario<CalibrationActivity>) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val pos = IntArray(2)
        var width = 0
        scenario.onActivity { activity ->
            val keyboard = activity.window.decorView.tree().filterIsInstance<Keyboard>().single()
            val board = keyboard.getChildAt(keyboard.childCount - 1)
            val exclusion = keyboard.systemGestureExclusionRects.single()
            assertEquals(0, exclusion.left)
            assertEquals(keyboard.width, exclusion.right)
            assertEquals(board.top, exclusion.top)
            assertEquals(board.height * 3 / 4, exclusion.height())
            board.getLocationOnScreen(pos)
            pos[1] += board.height / 8
            width = board.width
        }
        for (fromRight in listOf(true, false)) {
            scenario.onActivity { assertTrue(it.hasWindowFocus()) }
            val down = SystemClock.uptimeMillis()
            for (i in 0..10) {
                val x = context.dp(7) + i * width / 16
                val action = when (i) {
                    0 -> MotionEvent.ACTION_DOWN
                    10 -> MotionEvent.ACTION_UP
                    else -> MotionEvent.ACTION_MOVE
                }
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    (pos[0] + if (fromRight) width - x else x).toFloat(), pos[1].toFloat(), 0)
                inst.sendPointerSync(event)
                event.recycle()
                Thread.sleep(15)
            }
            inst.waitForIdleSync()
            scenario.onActivity { activity ->
                val views = activity.window.decorView.tree()
                assertTrue(views.filterIsInstance<TextView>().any { it.text == "Word 2 of 32" })
                views.single { it.contentDescription == "Backspace" }.performClick()
                assertTrue(views.filterIsInstance<TextView>().any { it.text == "Word 1 of 32" })
            }
        }
    }

    @Test fun exercise() {
        val file = context.resultFile(demo = true)
        file.delete()
        val intent = Intent(context, CalibrationActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("demo", true)
        val prompts = context.prompts()
        assertTrue(prompts.all { it.size == 8 })
        val random = Random(23409)
        ActivityScenario.launch<CalibrationActivity>(intent).use { scenario ->
            scenario.onActivity {
                val labels = it.window.decorView.tree().filterIsInstance<TextView>()
                labels.single { label -> label.text == "Start" }.performClick()
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            checkEdges(scenario)
            scenario.onActivity { activity ->
                val views = activity.window.decorView.tree()
                val keyboard = views.filterIsInstance<Keyboard>().single()
                val board = keyboard.getChildAt(keyboard.childCount - 1)
                assertTrue(board.width > 0 && board.height > 0)
                for (word in prompts.flatten()) {
                    assertTrue(keyboard.tree().filterIsInstance<TextView>().any { it.text == word })
                    val path = SwipeTrials.trace(word, random).toMutableList()
                    val start = centers.getValue(word.first())
                    path[0] = Pt(path[0].x.coerceIn(start.x - .45f, start.x + .45f),
                        path[0].y.coerceIn(start.y - .45f, start.y + .45f))
                    trace(board, path)
                }
            }
            val end = SystemClock.uptimeMillis() + 30000
            while (!file.baseFile.isFile && SystemClock.uptimeMillis() < end) Thread.sleep(100)
            val run = JSONObject(file.readFully().decodeToString())
            assertEquals("simulation", run.getString("source"))
            val rows = run.getJSONArray("sentences")
            assertEquals(prompts.size, rows.length())
            for (i in prompts.indices) assertEquals(prompts[i].size, rows.getJSONArray(i).length())
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertTrue(activity.window.decorView.tree().filterIsInstance<TextView>().any {
                    it.text.contains("right on the first try")
                })
            }
        }
    }
}
