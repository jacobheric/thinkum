package dev.tapline

import android.app.Activity
import android.app.AlertDialog
import android.os.Build
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.window.OnBackInvokedDispatcher
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.*
import org.json.JSONObject

class CalibrationActivity : Activity() {
    private val demo get() = intent.getBooleanExtra("demo", false)
    private val scope = MainScope()
    private val colors by lazy { Palette(this) }
    private val exercise by lazy { prompts() }
    private val total by lazy { exercise.sumOf { it.size } }
    private val strokes = mutableListOf<Stroke>()
    private lateinit var body: LinearLayout
    private lateinit var keyboard: Keyboard
    private lateinit var position: TextView
    private lateinit var prompt: TextView
    private lateinit var progress: ProgressBar

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colors.surface)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, if (keyboard.visibility == View.VISIBLE) 0 else bars.bottom)
                insets
            }
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(8), dp(10), dp(4))
            addView(label("Swipe test", 23, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(action("Close") { leave() }, dp(90), dp(46))
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(15), dp(22), dp(18))
        }
        keyboard = Keyboard(this, ::press, { record(Stroke(it.toList())) }, {}, {}).apply {
            visibility = View.GONE
            reset(Mode(true, true, false))
            protectLetterRows()
        }
        root.addView(header)
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.addView(keyboard, MATCH_PARENT, WRAP_CONTENT)
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::leave)
        }
        intro()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() = leave()

    private fun leave() {
        if (keyboard.visibility != View.VISIBLE) return finish()
        AlertDialog.Builder(this)
            .setTitle("Discard this run?")
            .setNegativeButton("Keep going", null)
            .setPositiveButton("Discard") { _, _ -> finish() }
            .show()
    }

    private fun label(value: String, size: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(colors.text)
        setLineSpacing(dp(3).toFloat(), 1f)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun action(value: String, primary: Boolean = false, click: () -> Unit) = Button(this).apply {
        text = value
        textSize = 16f
        isAllCaps = false
        background = round(if (primary) colors.accent else colors.accentPanel, 24)
        setTextColor(if (primary) colors.onAccent else colors.accent)
        setOnClickListener { click() }
    }

    private fun add(view: View, gap: Int = 14, height: Int = WRAP_CONTENT) {
        body.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, height).apply { topMargin = dp(gap) })
    }

    private fun intro() {
        body.removeAllViews()
        val rows = runCatching {
            val trials = JSONObject(resultFile(demo).readFully().decodeToString()).getJSONArray("sentences")
            exercise.flatMapIndexed { i, words ->
                words.mapIndexed { j, word ->
                    val item = trials.getJSONArray(i).getJSONObject(j)
                    val choices = item.getJSONArray("choices")
                    val guesses = List(choices.length()) { choices.getJSONArray(it).getString(0) }
                    word to guesses
                }
            }
        }.getOrNull()
        if (rows != null) {
            val misses = rows.filter { (word, guesses) -> guesses.firstOrNull() != word }
            add(label("${total - misses.size} of $total right on the first try", 24, true), 0)
            add(label("${rows.count { (word, choices) -> word in choices }} of $total were in the top 12. You can compare this run over USB.", 16))
            if (misses.isNotEmpty()) add(label(misses.joinToString("\n") { (word, choices) ->
                "$word   →   ${choices.firstOrNull() ?: "no match"}"
            }, 17).apply {
                background = round(colors.panel, 18)
                setPadding(dp(16), dp(12), dp(16), dp(12))
            })
        } else {
            add(label("$total words in ${exercise.size} sentences", 24, true), 0)
        }
        add(label("Swipe each highlighted word once at your usual pace. Keep going even if you miss. You’ll see the guesses at the end.", 17))
        add(label("Only this test saves swipe paths and guesses. The latest completed run stays on this phone until you replace or delete it. Your learned words are left alone.", 15).apply {
            setTextColor(colors.secondary)
        })
        add(action(if (rows == null) "Start" else "Run again", true) { start() }, 22, dp(50))
        if (rows != null) add(action("Delete results") {
            resultFile(demo).delete()
            intro()
        }, 12, dp(48))
    }

    private fun start() {
        strokes.clear()
        body.removeAllViews()
        position = label("", 16, true).apply { setTextColor(colors.accent) }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = total }
        prompt = label("", 24).apply {
            background = round(colors.panel, 18)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        add(position, 0)
        add(progress, 6)
        add(prompt)
        keyboard.visibility = View.VISIBLE
        keyboard.requestApplyInsets()
        advance()
    }

    private fun press(key: String) {
        when {
            key == BACK && strokes.isNotEmpty() -> {
                strokes.removeAt(strokes.lastIndex)
                advance()
            }
            key.length == 1 && key.first().lowercaseChar() in centers -> record(Stroke(emptyList(), key.lowercase()))
        }
    }

    private fun record(stroke: Stroke) {
        if (strokes.size >= total) return
        strokes.add(stroke)
        if (strokes.size == total) score() else advance()
    }

    private fun advance() {
        val index = strokes.size
        val sentence = exercise[index / exercise.first().size]
        val current = index % sentence.size
        val offset = sentence.take(current).sumOf { it.length + 1 }
        val word = sentence[current]
        position.text = "Word ${index + 1} of $total"
        progress.progress = index
        prompt.text = SpannableString(sentence.joinToString(" ")).apply {
            setSpan(ForegroundColorSpan(colors.secondary), 0, length, 0)
            setSpan(ForegroundColorSpan(colors.accent), offset, offset + word.length, 0)
            setSpan(StyleSpan(Typeface.BOLD), offset, offset + word.length, 0)
        }
        keyboard.prompt(word)
    }

    private fun score() {
        keyboard.visibility = View.GONE
        keyboard.requestApplyInsets()
        position.text = "Checking your swipes…"
        prompt.visibility = View.GONE
        progress.progress = 0
        val sentences = strokes.chunked(exercise.first().size)
        scope.launch {
            try {
                withContext(Dispatchers.Default) {
                    val results = replay(this@CalibrationActivity, sentences) { count ->
                        withContext(Dispatchers.Main) { progress.progress = count }
                    }
                    ensureActive()
                    saveRun(resultFile(demo), results, demo)
                }
                strokes.clear()
                intro()
            } catch (e: Exception) {
                ensureActive()
                position.text = "Couldn’t score or save this run."
                add(action("Retry", true) {
                    body.removeViewAt(body.childCount - 1)
                    score()
                }, 14, dp(48))
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
