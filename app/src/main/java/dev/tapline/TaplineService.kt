package dev.tapline

import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import kotlinx.coroutines.*

private val fragment = Regex("[a-zA-Z'’]+$")
private val plain = Regex("[a-zA-Z]+(?:['’][a-zA-Z]*)?")
private val sensitive = Regex("""[@:/\\#]|[0-9]{4,}|\S{25}""")

data class Cursor(val before: String, val after: String, val offset: Int) {
    val chunk = before.takeLastWhile { !it.isWhitespace() }
    val word = fragment.find(chunk)?.value.orEmpty()
    val previous = before.dropLast(word.length)
    val clean = (chunk.isEmpty() || plain.matches(chunk)) && after.firstOrNull()?.isLetterOrDigit() != true
    val line = before.substringAfterLast('\n')
    val allowContext = after.isEmpty() && line.length in 1..200 && !sensitive.containsMatchIn(line)
    val allowAI = allowContext && line.length >= 4

    fun learning(text: String, append: Boolean = false): Pair<String, String>? {
        if (after.isNotEmpty() || sensitive.containsMatchIn(line)) return null
        if (append && word.isNotEmpty() && clean) return previous to "$word $text"
        return (if (append) before else previous) to text
    }
}

private data class Undo(val cursor: Cursor, val changed: String, val original: String, val learned: Pair<String, String>?)

class TaplineService : InputMethodService() {
    private val scope = MainScope()
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private var model: ContextModel? = null
    private fun getModel(): ContextModel {
        model?.let { return it }
        return loadModel(assets).also { model = it }
    }
    private lateinit var keyboard: Keyboard
    private lateinit var memory: Memory
    private var words: Words? = null
    private var mode = Mode(false, true, false)
    private var undo: Undo? = null
    private var literal: Cursor? = null
    private var active: Cursor? = null
    private var prediction = Prediction(emptyList())
    private var alternatives: List<String> = emptyList()
    private var job: Job? = null
    private var contextJob: Job? = null
    private var forecast: ContextModel.Forecast? = null
    private var useContext = true
    private var pendingSpace = false
    private var shown = false
    private var correctionEnabled = true
    private var autoCaps = false

    override fun onCreate() {
        super.onCreate()
        memory = Memory(this)
        scope.launch {
            words = withContext(Dispatchers.Default) { runCatching { Words(assets.open("small_en.msgpack")) }.getOrNull() }
            if (shown) refresh()
        }
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onCreateInputView(): View {
        val light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window?.window?.insetsController?.setSystemBarsAppearance(
            if (resources.configuration.isNightModeActive) 0 else light, light
        )
        keyboard = Keyboard(this, ::press, ::glide, ::pick, ::proofread) { refresh(swipes = alternatives) }
        return keyboard
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        clear()
        mode = Mode.from(attribute.inputType, attribute.imeOptions)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        clear()
        mode = Mode.from(info.inputType, info.imeOptions)
        memory.start(!mode.private && info.packageName != packageName && info.packageName != "$packageName.bench")
        useContext = settings.getBoolean(CONTEXT, true)
        correctionEnabled = settings.getBoolean(AUTO, true)
        autoCaps = settings.getBoolean(CAPS, false)
        keyboard.reset(mode)
        if (mode.words && useContext) scope.launch(worker) {
            try {
                getModel()
            } catch (e: Exception) {
                ensureActive()
            }
        }
        shown = true
        refresh()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        clear()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        clear()
        super.onFinishInput()
    }

    private fun clear() {
        shown = false
        contextJob?.cancel()
        forecast = null
        job?.cancel()
        job = null
        active = null
        undo = null
        literal = null
        pendingSpace = false
        alternatives = emptyList()
        prediction = Prediction(emptyList())
        memory.start(false)
        if (::keyboard.isInitialized) keyboard.show(emptyList())
    }

    override fun onDestroy() {
        scope.cancel()
        CoroutineScope(worker).launch { model?.close() }
        super.onDestroy()
    }

    private fun cursor(): Cursor? {
        if (!shown || !mode.words) return null
        val text = currentInputConnection?.getSurroundingText(240, 1, 0) ?: return null
        if (text.selectionStart != text.selectionEnd || text.selectionStart !in 0..text.text.length) return null
        return Cursor(text.text.substring(0, text.selectionStart), text.text.substring(text.selectionEnd), text.offset)
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                   candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (!shown || !mode.words) return
        val current = cursor()
        if (current != active) {
            undo = null
            pendingSpace = false
            refresh(current)
        }
    }

    private fun refresh(at: Cursor? = cursor(), swipes: List<String> = emptyList()) {
        job?.cancel()
        active = at
        contextJob?.cancel()
        forecast = null
        alternatives = swipes
        prediction = if (at != null && at.clean) words?.predict(at.previous, at.word, memory.habits) ?: Prediction(emptyList())
            else Prediction(emptyList())
        val picks = if (swipes.isEmpty()) prediction.picks else swipes
        keyboard.show(picks, swipes.isNotEmpty() || (prediction.correction != null && correctionEnabled && literal != at))
        if (at == null) return
        if (autoCaps) keyboard.shift(at.before.isEmpty() || at.before.endsWith('\n') ||
            (at.before.endsWith(' ') && at.before.trimEnd().lastOrNull() in listOf('.', '!', '?')))
        if (useContext && at.allowContext && (at.before.endsWith(' ') || at.word.equals("a", true) || at.word.equals("i", true))) {
            contextJob = scope.launch {
                try {
                    if (!at.before.endsWith(' ')) delay(65)
                    val scores = withContext(worker) { getModel().forecast(at.line) }
                    if (active == at) forecast = scores
                } catch (e: Exception) {
                    ensureActive()
                }
            }
        }
        if (!mode.private && at.allowAI && at.before.endsWith(' ') && at.line.trim().contains(' ') &&
            settings.getBoolean(PHRASES, true)) request(at, false)
    }

    private fun replace(ic: InputConnection, old: String, new: String): Boolean {
        ic.beginBatchEdit()
        try {
            if (old.isNotEmpty() && !ic.deleteSurroundingText(old.length, 0)) return false
            if (new.isEmpty() || ic.commitText(new, 1)) return true
            if (old.isNotEmpty()) ic.commitText(old, 1)
            return false
        } finally {
            ic.endBatchEdit()
        }
    }

    private fun edit(at: Cursor, old: String, new: String, learned: Pair<String, String>? = null,
                     canUndo: Boolean = true, options: List<String> = emptyList(), autoSpace: Boolean = false) {
        val ic = currentInputConnection ?: return
        if (!at.before.endsWith(old) || at != cursor() || !replace(ic, old, new)) return
        learned?.let { memory.learn(it.first, it.second) }
        val after = cursor()
        undo = if (canUndo && after != null && after.before.endsWith(new)) Undo(after, new, old, learned) else null
        pendingSpace = autoSpace
        refresh(after, options)
    }

    private fun press(key: String) {
        if (key == GLOBE) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            return
        }
        val ic = currentInputConnection ?: return
        val at = cursor()
        val last = undo?.takeIf { it.cursor == at }
        val strip = pendingSpace && active == at && at?.before?.endsWith(' ') == true
        if (strip && key == SPACE) return
        pendingSpace = false
        undo = null
        if (key == BACK && last != null) {
            if (replace(ic, last.changed, last.original)) {
                last.learned?.let { memory.learn(it.first, it.second, -1) }
                literal = cursor()
            }
            refresh()
            return
        }
        if (at != null && strip && key.length == 1 && key[0] in ".,?!;:") {
            edit(at, " ", key, canUndo = false)
            return
        }
        if (at != null && at.clean && at.word.isNotEmpty() && key.length == 1 && key[0] in " .,?!;:") {
            val result = if (at == active) prediction else words?.predict(at.previous, at.word, memory.habits)
            val fix = result?.correction?.takeIf { at != literal && correctionEnabled }
            val chosen = fix ?: at.word
            val learned = at.learning(chosen)
            if (fix != null) {
                edit(at, at.word, chosen + key, learned)
                return
            }
            if (ic.commitText(key, 1)) learned?.let { memory.learn(it.first, it.second) }
            literal = null
            refresh()
            return
        }
        when (key) {
            BACK -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            RETURN -> if (!sendDefaultEditorAction(true)) sendKeyChar('\n')
            else -> ic.commitText(key, 1)
        }
        literal = null
        refresh()
    }

    private fun glide(path: List<Pt>) {
        val at = cursor() ?: return
        val prior = at.before.trimEnd(' ').words().lastOrNull().orEmpty()
        val scores = forecast?.likelihood?.takeIf { at == active }
        val guesses = words?.swipe?.decode(path, prior, memory.habits, scores)?.map(keyboard::casing).orEmpty()
        val best = guesses.firstOrNull()
        if (best == null) {
            job?.cancel()
            keyboard.message("Didn't catch that swipe. Try again.")
            return
        }
        val prefix = if (at.before.isNotEmpty() && !at.before.last().isWhitespace() && at.before.last() !in "([\"") " " else ""
        edit(at, "", prefix + best + " ", at.learning(best, append = true), options = guesses, autoSpace = true)
    }

    private fun pick(index: Int) {
        val at = cursor()?.takeIf { it == active } ?: return
        if (alternatives.isNotEmpty()) {
            val chosen = alternatives.getOrNull(index) ?: return
            val last = undo?.takeIf { it.cursor == at } ?: return
            val updated = last.learned?.let { (prior, words) ->
                prior to words.replaceAfterLast(' ', chosen, chosen)
            }
            val prefix = last.changed.takeWhile { it == ' ' }
            last.learned?.let { memory.learn(it.first, it.second, -1) }
            edit(at, last.changed, prefix + chosen + " ", updated, autoSpace = true)
            undo = undo?.copy(original = last.original)
            return
        }
        val word = prediction.picks.getOrNull(index) ?: return
        val chosen = if (at.word.isEmpty()) keyboard.casing(word) else word
        edit(at, at.word, "$chosen ", at.learning(chosen), autoSpace = true)
    }

    private fun proofread() {
        val at = cursor()
        if (at == null || !at.allowAI) {
            keyboard.message("Put the cursor at the end of a short line without links or long numbers.")
            return
        }
        request(at, true)
    }

    private fun suggest(at: Cursor, suggestion: String) {
        // The first swipe candidate is already in the editor. Keep both alternatives in place.
        val slot = if (alternatives.isNotEmpty()) 0 else prediction.picks.indexOf(suggestion).coerceAtLeast(0)
        keyboard.complete(slot, suggestion) {
            edit(at, "", "$suggestion ", at.learning(suggestion, append = true), autoSpace = true)
        }
    }

    private fun request(at: Cursor, fix: Boolean) {
        job?.cancel()
        if (fix) keyboard.message("✦  Checking this line…")
        job = scope.launch {
            if (!fix) {
                delay(110)
                if (cursor() != at) return@launch
                val ending = memory.habits.completion(at.line)
                if (ending != null) {
                    suggest(at, ending)
                    return@launch
                }
                delay(200)
            }
            if (cursor() != at) return@launch
            try {
                if (!fix) contextJob?.join()
                val scores = forecast
                val habits = Habits(memory.habits.counts.toMutableMap())
                val suggestion = withContext(worker) {
                    val ai = getModel()
                    if (fix) ai.fix(at.line.trimEnd(), habits) else ai.complete(at.line, habits, scores)
                }
                ensureActive()
                if (at != cursor()) return@launch
                if (suggestion == null) {
                    if (fix) keyboard.message("No edit suggested")
                    return@launch
                }
                if (fix) {
                    val change = plain.findAll(at.line).zip(plain.findAll(suggestion)).firstOrNull { (a, b) -> a.value != b.value }
                    val preview = change?.let { (a, b) -> "${a.value} → ${b.value}" } ?: suggestion
                    keyboard.message("Use fix  ·  $preview") {
                        edit(at, at.line, suggestion + at.line.takeLastWhile(Char::isWhitespace))
                    }
                } else {
                    suggest(at, suggestion)
                }
            } catch (e: Exception) {
                ensureActive()
                if (fix && at == cursor()) keyboard.message("Model unavailable (" + e.javaClass.simpleName + ")")
            }
        }
    }
}
