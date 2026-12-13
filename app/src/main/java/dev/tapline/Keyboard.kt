package dev.tapline

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

const val BACK = "⌫"
const val RETURN = "↵"
const val DICTATE = "Dictate"
const val SPACE = " "
const val ELLIPSIS = "..."
private const val SHIFT = "⇧"
private const val FACE = "☺"
private const val DIGITS = "?123"
private const val ABC = "ABC"

class Keyboard(
    context: Context,
    private val press: (String) -> Unit,
    private val glide: (List<Pt>) -> Unit,
    private val pick: (Int) -> Unit,
    private val dismiss: () -> Unit
) : LinearLayout(context) {
    private val palette = Palette(context)
    private val short = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val navSpace = context.dp(if (short) 32 else 48)
    private val barHeight = context.suggestionHeight
    private val status = label(16f).apply {
        setTextColor(palette.accent)
        maxLines = 2
        includeFontPadding = false
        setAutoSizeTextTypeUniformWithConfiguration(12, 16, 1, TypedValue.COMPLEX_UNIT_SP)
        setPadding(context.dp(6), 0, context.dp(6), 0)
        visibility = GONE
    }
    private val choices = List(3) {
        label(17f).apply {
            includeFontPadding = false
            setAutoSizeTextTypeUniformWithConfiguration(12, 17, 1, TypedValue.COMPLEX_UNIT_SP)
            setPadding(context.dp(5), 0, context.dp(5), 0)
        }
    }
    private val candidates = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        choices.forEachIndexed { i, view ->
            if (i > 0) addView(View(context).apply { setBackgroundColor(palette.rule) }, context.dp(1), context.dp(18))
            addView(view, LayoutParams(0, barHeight, 1f))
        }
    }
    private val cancel = label(15f).apply {
        setTextColor(palette.accent)
        background = context.round(palette.accentPanel, 17)
        text = "Cancel"
        visibility = GONE
        setOnClickListener { dismiss() }
    }
    private val strip = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(candidates, LayoutParams(0, barHeight, 1f))
        addView(status, LayoutParams(0, barHeight, 1f))
        addView(cancel, LayoutParams(context.dp(66), context.dp(34)).apply { marginEnd = context.dp(4) })
    }
    private var showWords = false
    val autofill = AutofillRow(context) { visible ->
        strip.visibility = when {
            visible -> GONE
            showWords -> VISIBLE
            else -> INVISIBLE
        }
    }
    private val board = Board(context, press, glide)

    init {
        orientation = VERTICAL
        setBackgroundColor(palette.surface)
        setPadding(context.dp(3), context.dp(3), context.dp(3), context.dp(5) + navSpace)
        addView(strip, LayoutParams.MATCH_PARENT, barHeight)
        addView(autofill, LayoutParams.MATCH_PARENT, barHeight)
        addView(board, LayoutParams.MATCH_PARENT, context.dp(if (short) 160 else 256))
        clipChildren = false
        setOnApplyWindowInsetsListener { v, insets ->
            val nav = insets.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.mandatorySystemGestures())
            v.setPadding(context.dp(3) + nav.left, context.dp(3), context.dp(3) + nav.right,
                context.dp(5) + maxOf(nav.bottom, navSpace))
            insets
        }
    }

    private fun label(size: Float) = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextColor(palette.text)
        textSize = size
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        isClickable = true
        isFocusable = true
    }

    var onTyping: (() -> Unit)? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.y >= board.top) onTyping?.invoke()
        return super.dispatchTouchEvent(event)
    }

    fun reset(mode: Mode) {
        val h = if (short) 160 else if (context.settings.getBoolean(ROOMY, true)) 256 else 228
        if (board.layoutParams.height != context.dp(h)) {
            board.layoutParams = board.layoutParams.apply { height = context.dp(h) }
        }
        board.reset(mode)
        showWords = mode.words
        autofill.clear()
        show(emptyList())
    }

    fun show(words: List<String>, corrected: Boolean = false) {
        status.visibility = GONE
        status.text = ""
        status.setOnClickListener(null)
        candidates.visibility = VISIBLE
        cancel.visibility = GONE
        choices.forEachIndexed { i, view ->
            view.maxLines = 1
            view.text = words.getOrNull(i).orEmpty()
            view.isEnabled = i in words.indices
            view.setTextColor(if (i == 0 && corrected) palette.accent else palette.text)
            view.setOnClickListener { pick(i) }
        }
    }

    fun offer(index: Int, text: String, accept: () -> Unit) {
        val view = choices[index]
        if (candidates.visibility != VISIBLE || view.isPressed) return
        view.maxLines = 2
        view.text = text
        view.isEnabled = true
        view.setTextColor(palette.accent)
        view.setOnClickListener {
            val layout = view.layout
            if (layout != null && (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }) {
                message(text, accept)
            } else accept()
        }
    }

    fun message(text: String, accept: (() -> Unit)? = null) {
        candidates.visibility = GONE
        status.text = text
        status.isEnabled = accept != null
        status.setOnClickListener { accept?.invoke() }
        status.visibility = VISIBLE
        cancel.visibility = VISIBLE
    }

    fun protectLetterRows() {
        // In the exercise the board lives in an activity, outside Android’s IME window.
        board.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            systemGestureExclusionRects = listOf(Rect(0, top, width, top + (bottom - top) * 3 / 4))
        }
    }

    fun prompt(word: String) {
        candidates.visibility = GONE
        status.visibility = VISIBLE
        status.text = word
        status.isEnabled = false
        cancel.visibility = GONE
    }

    fun shift(on: Boolean) = board.autoShift(on)
    fun casing(word: String) = board.casing(word)
}

private data class Key(val code: String, val row: Int, val start: Float, val size: Float)
private class Touch(val key: Key, val points: MutableList<Pt>) {
    var handled = false
    var swipe = false
    var hold: Runnable? = null
}

private class Board(context: Context, val press: (String) -> Unit, val glide: (List<Pt>) -> Unit) : ViewGroup(context) {
    private val palette = Palette(context)
    private val spaceLabel = context.getString(R.string.app_name).lowercase()
    private var page = ABC
    private var shift = 0
    private var wordsEnabled = false
    private var haptic = true
    private val layout = mutableListOf<Key>()
    private val touches = linkedMapOf<Int, Touch>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.accent
        strokeWidth = context.dp(5).toFloat()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val symbols = listOf(DIGIT_ROW, "@#\$%&-*+()", "!\"':;?/").map { row -> row.map { it.toString() } }
    private val extra = listOf("~\u0060|•√π÷×{}","£€¥^_=<>[]","\\©®™…°§").map { row -> row.map { it.toString() } }
    private val emoji = listOf(
        listOf("😂","❤️","👍","😊","🥰","😭","🙏","🙌","😍","🔥"),
        listOf("😅","🤣","💚","😁","😬","🤔","😘","💀","👀"),
        listOf("🎉","🫶","🤷","😎","✨","😢","🙂")
    )

    fun reset(mode: Mode) {
        cancelTouches()
        shift = 0
        haptic = context.settings.getBoolean(HAPTIC, true)
        wordsEnabled = mode.words
        page = if (mode.numbers) DIGITS else ABC
        rebuild()
    }

    fun autoShift(on: Boolean) {
        if (shift != 2) {
            shift = if (on) 1 else 0
            updateKeys()
        }
    }

    fun casing(word: String) = when (shift) {
        2 -> word.uppercase()
        1 -> word.replaceFirstChar(Char::uppercase)
        else -> word
    }

    private fun rebuild() {
        removeAllViews()
        layout.clear()
        val letters = when (page) {
            DIGITS -> symbols
            "=\\<" -> extra
            FACE -> emoji
            else -> rows.map { row -> row.map { it.toString() } }
        }
        letters.forEachIndexed { row, codes ->
            val offset = (10f - codes.size) / 2
            codes.forEachIndexed { i, code -> layout.add(Key(code, row, i + offset, 1f)) }
        }
        val toggle = when (page) {
            ABC -> SHIFT
            DIGITS -> "=\\<"
            FACE -> ABC
            else -> DIGITS
        }
        layout.add(Key(toggle, 2, 0f, 1.5f))
        layout.add(Key(BACK, 2, 8.5f, 1.5f))
        var offset = 0f
        for ((code, size) in listOf((if (page == ABC) DIGITS else ABC) to 1.25f,
            FACE to 1f, "," to 1f, "." to 1f, SPACE to 4.25f, RETURN to 1.5f)) {
            layout.add(Key(code, 3, offset, size))
            offset += size
        }
        for (key in layout) {
            addView(TextView(context).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                setOnClickListener { act(key) }
                val alternate = longPress(key)
                if (alternate != null) setOnLongClickListener {
                    press(alternate)
                    true
                }
            })
        }
        updateKeys()
    }

    private fun updateKeys() {
        layout.forEachIndexed { i, key ->
            val view = getChildAt(i) as TextView
            val c = key.code
            val special = key.size > 1f || c == FACE
            val held = touches.values.any { it.key == key && !it.swipe && !it.handled }
            val fill = when {
                held -> palette.pressed
                c == RETURN || c == SHIFT && shift != 0 -> palette.accent
                c == SPACE -> palette.key
                special -> palette.panel
                else -> palette.key
            }
            if (view.tag != fill) {
                view.tag = fill
                view.background = context.round(fill, if (special) 17 else 10)
                view.setTextColor(if (fill == palette.accent) palette.onAccent else if (c == SPACE) palette.secondary else palette.text)
            }
            view.textSize = when {
                c == SPACE -> 13f
                c == RETURN || c == SHIFT || c == FACE -> 26f
                c.length > 1 && c.first().code < 128 -> 14f
                else -> 23f
            }
            val label = when (c) {
                SPACE -> spaceLabel
                SHIFT -> if (shift == 2) "⇪" else SHIFT
                else -> if (page == ABC && c.length == 1) casing(c) else c
            }
            if (view.text != label) view.text = label
            view.contentDescription = when (c) {
                SPACE -> "Space"
                BACK -> "Backspace"
                RETURN -> "Enter"
                FACE -> "Emoji"
                SHIFT -> "Shift"
                else -> label
            }
        }
    }

    private fun act(key: Key) {
        when (val c = key.code) {
            SHIFT -> {
                shift = (shift + 1) % 3
                updateKeys()
            }
            ABC, DIGITS, "=\\<", FACE -> {
                page = if (page == FACE && c == FACE) ABC else c
                rebuild()
            }
            else -> {
                press(if (page == ABC && c.length == 1) casing(c) else c)
                if (shift == 1 && c.first().isLetter()) autoShift(false)
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        layout.forEachIndexed { i, k ->
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec((k.size * w / 10).roundToInt() - context.dp(3), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h / 4 - context.dp(5), MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        layout.forEachIndexed { i, k ->
            val view = getChildAt(i)
            val left = (k.start * width / 10).roundToInt() + context.dp(2)
            val top = k.row * height / 4 + context.dp(3)
            view.layout(left, top, left + view.measuredWidth, top + view.measuredHeight)
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent) = true

    private fun point(x: Float, y: Float) = Pt(x / width * 10f, y / height * 4f)
    private fun buzz() {
        if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun longPress(key: Key): String? = when {
        key.code == SPACE && wordsEnabled -> DICTATE
        key.code == "." && wordsEnabled -> ELLIPSIS
        page != ABC -> null
        key.code == "," -> "'"
        key.row == 0 -> DIGIT_ROW[key.start.toInt()].toString()
        else -> null
    }

    private fun down(id: Int, pos: Pt) {
        val key = layout.filter { it.row == pos.y.toInt().coerceIn(0, 3) }
            .minByOrNull { abs(pos.x - it.start - it.size / 2) - it.size / 2 } ?: return
        // On a second thumb landing, commit the earlier tap first even if its finger lifts last.
        touches.values.filter { !it.handled && !it.swipe }.forEach {
            it.handled = true
            it.hold?.let(::removeCallbacks)
            act(it.key)
        }
        val touch = Touch(key, mutableListOf(pos))
        touches[id] = touch
        buzz()
        if (key.code == BACK) {
            touch.handled = true
            press(BACK)
            touch.hold = object : Runnable {
                override fun run() {
                    if (touches[id] !== touch) return
                    press(BACK)
                    postDelayed(this, 78)
                }
            }.also { postDelayed(it, 470) }
        } else longPress(key)?.let { alternate ->
            touch.hold = Runnable {
                if (touch.swipe || touch.handled || touches[id] !== touch) return@Runnable
                touch.handled = true
                buzz()
                press(alternate)
                updateKeys()
            }.also { postDelayed(it, 530) }
        }
        updateKeys()
    }

    private fun move(id: Int, pos: Pt) {
        val touch = touches[id] ?: return
        if (touch.handled || !wordsEnabled || page != ABC || touch.key.code.first() !in centers) return
        if (pos.squared(touch.points.last()) < .007f) return
        if (touch.points.size < 600) touch.points.add(pos)
        val from = touch.points.first()
        val distance = pos.squared(from)
        if (distance > .14f) touch.hold?.let(::removeCallbacks)
        if (!touch.swipe && distance > .64f) {
            touch.swipe = true
            updateKeys()
        }
        if (touch.swipe) invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val index = e.actionIndex
        val id = e.getPointerId(index)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> down(id, point(e.getX(index), e.getY(index)))
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                for (j in 0 until e.historySize) {
                    move(e.getPointerId(i), point(e.getHistoricalX(i, j), e.getHistoricalY(i, j)))
                }
                move(e.getPointerId(i), point(e.getX(i), e.getY(i)))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                move(id, point(e.getX(index), e.getY(index)))
                val touch = touches.remove(id) ?: return true
                touch.hold?.let(::removeCallbacks)
                if (!touch.handled) {
                    if (isGlide(touch.key.code.first(), touch.points)) {
                        glide(touch.points)
                        if (shift == 1) autoShift(false)
                    } else act(touch.key)
                }
                updateKeys()
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        return true
    }

    private fun cancelTouches() {
        touches.values.forEach { it.hold?.let(::removeCallbacks) }
        touches.clear()
        updateKeys()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelTouches()
        super.onDetachedFromWindow()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        for (touch in touches.values) {
            if (!touch.swipe) continue
            val path = Path()
            touch.points.takeLast(45).forEachIndexed { i, p ->
                val x = p.x * width / 10
                val y = p.y * height / 4
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, paint)
        }
    }
}
