package dev.tapline

import android.Manifest.permission.RECORD_AUDIO
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputConnection
import kotlinx.coroutines.*

private val fragment = Regex("[a-zA-Z'’]+$")
private val plain = Regex("[a-zA-Z]+(?:['’][a-zA-Z]*)?")
private val sensitive = Regex("""[@:/\\#]|[0-9]{4,}|\S{25}""")

data class Cursor(val before: String, val after: String, val offset: Int) {
    val chunk = before.takeLastWhile { !it.isWhitespace() }.substringAfterLast(ELLIPSIS)
    val word = fragment.find(chunk)?.value.orEmpty()
    val previous = before.dropLast(word.length)
    val clean = (chunk.isEmpty() || plain.matches(chunk)) && after.firstOrNull()?.isLetterOrDigit() != true
    val line = before.substringAfterLast('\n')
    val allowContext = after.isEmpty() && line.length in 1..200 && !sensitive.containsMatchIn(line)
    val allowAI = allowContext && line.length >= 4
    val canComplete get() = before.endsWith(' ') && line.trim().contains(' ')
    val canProofread get() = plain.findAll(line).take(3).count() == 3

    fun canSuggest(mode: Mode) = mode.words && !mode.private && allowAI

    fun insertion(text: String): String {
        val prefix = if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in "([\"" &&
            text.first() !in ".,?!;:") " " else ""
        val suffix = if (after.isEmpty() || after.first().isLetterOrDigit()) " " else ""
        return prefix + text + suffix
    }

    fun learning(text: String, append: Boolean = false): Pair<String, String>? {
        if (after.isNotEmpty() || sensitive.containsMatchIn(line)) return null
        if (append && word.isNotEmpty() && clean) return previous to "$word $text"
        return (if (append) before else previous) to text
    }
}

private data class Undo(
    val cursor: Cursor,
    val changed: String,
    val original: String,
    val learned: Pair<String, String>?,
    val matches: List<SwipeMatch>,
    val restore: List<Pair<String, String>>,
    val added: List<Pair<String, String>>
)

class TaplineService : InputMethodService() {
    private val scope = MainScope()
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private var model: ContextModel? = null
    private fun getModel(): ContextModel {
        model?.let { return it }
        return loadModel(assets).also { model = it }
    }
    private lateinit var keyboard: Keyboard
    private var pendingAutofill = emptyList<InlineSuggestion>()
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
    private val reviewWorker = Dispatchers.IO.limitedParallelism(1)
    private var remoteJob: Job? = null
    private var recent = SwipeReview()
    private var lastRequest = 0L
    private var retryAfter = 0L
    private var useContext = true
    private var pendingSpace = false
    private var shown = false
    private var correctionEnabled = true
    private var autoCaps = false
    private var dictation: Dictation? = null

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
        keyboard = Keyboard(this, ::press, ::glide, ::pick) {
            cancelDictation()
            refresh(swipes = alternatives)
        }
        keyboard.onTyping = { remoteJob?.cancel() }
        return keyboard
    }

    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? =
        autofillRequest(uiExtras)

    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        if (dictation != null) return false
        val items = response.inlineSuggestions
        if (shown) keyboard.autofill.display(items) else pendingAutofill = items
        return items.isNotEmpty()
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        clear()
        mode = Mode.from(attribute.inputType, attribute.imeOptions)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val initial = pendingAutofill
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
        if (initial.isNotEmpty()) keyboard.autofill.display(initial)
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

    override fun onWindowHidden() {
        resetReview()
        cancelDictation()
        super.onWindowHidden()
    }

    private fun clear() {
        resetReview()
        cancelDictation()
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
        pendingAutofill = emptyList()
        if (::keyboard.isInitialized) {
            keyboard.autofill.clear()
            keyboard.show(emptyList())
        }
    }

    override fun onDestroy() {
        cancelDictation()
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
            cancelDictation()
            undo = null
            pendingSpace = false
            refresh(current)
        }
    }

    private fun refresh(at: Cursor? = cursor(), swipes: List<String> = emptyList(), previous: Undo? = null,
                        history: SwipeReview = SwipeReview()) {
        resetReview()
        if (dictation != null) return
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
        if (at.canSuggest(mode) && settings.getBoolean(PHRASES, true)) suggest(at, previous)
        if (history.words.isNotEmpty() && canReview(at)) {
            recent = history
            if (history.words.size >= REVIEW_MIN && at.word.isEmpty()) scheduleReview(at, history)
        }
    }

    private fun resetReview() {
        remoteJob?.cancel()
        remoteJob = null
        recent = SwipeReview()
    }

    private fun canReview(at: Cursor): Boolean =
        shown && dictation == null && !mode.private && mode.words && at.after.isEmpty() &&
            (at.line.isEmpty() || at.allowContext) && currentInputEditorInfo?.let { remoteAllowed(it, settings) } == true

    private fun scheduleReview(at: Cursor, history: SwipeReview) {
        remoteJob = scope.launch {
            if (SystemClock.elapsedRealtime() < retryAfter) return@launch
            delay(maxOf(850L, lastRequest + 3000L - SystemClock.elapsedRealtime()))
            if (!canReview(at) || cursor() != at || recent !== history) return@launch
            lastRequest = SystemClock.elapsedRealtime()
            val changes = try {
                val rows = history.words.map { it.choices }
                val selected = withContext(reviewWorker) { reviewOnline(rows) }
                settings.edit().putString(REVIEW_STATUS, "Last review succeeded.").apply()
                history.corrections(selected)
            } catch (e: Exception) {
                ensureActive()
                if (!canReview(at)) return@launch
                val status = (e as? ReviewFailure)?.status
                val message = when (status) {
                    401, 403 -> "Check the API key or model access."
                    429 -> "OpenAI is rate limiting requests or the account needs credit."
                    else -> "The last review couldn’t finish. Local typing still works."
                }
                settings.edit().putString(REVIEW_STATUS, message).apply()
                retryAfter = SystemClock.elapsedRealtime() + if (status in listOf(401, 403, 429)) 60000L else 5000L
                return@launch
            }
            if (changes.isEmpty() || !canReview(at) || recent !== history || cursor() != at) return@launch
            job?.cancel()
            showChange(at, history, changes)
        }
    }

    private fun showChange(at: Cursor, history: SwipeReview, changes: List<Correction>) {
        val change = changes.firstOrNull() ?: return
        keyboard.offer(0, "✦ ${change.label}") {
            if (active != at || !canReview(at) || cursor() != at) return@offer
            val updated = history.applying(change)
            val original = at.before.substring(change.start)
            val text = change.replacement + original.drop(change.original.length)
            val restore = history.words.mapNotNull { it.learned }
            val added = updated.words.mapNotNull { it.learned }
            if (!edit(at, original, text, autoSpace = pendingSpace, restore = restore, added = added)) return@offer
            val next = active ?: return@offer
            if (next.before != change.applyTo(at.before)) return@offer
            val shift = change.replacement.length - change.original.length
            val more = changes.drop(1).map { it.copy(start = it.start + shift) }
            if (more.isNotEmpty()) {
                job?.cancel()
                showChange(next, updated, more)
            }
        }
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
                     canUndo: Boolean = true, matches: List<SwipeMatch> = emptyList(), autoSpace: Boolean = false,
                     restore: List<Pair<String, String>> = emptyList(),
                     added: List<Pair<String, String>> = emptyList(), keepHistory: Boolean = false): Boolean {
        val ic = currentInputConnection ?: return false
        if (!at.before.endsWith(old) || at != cursor() || !replace(ic, old, new)) return false
        restore.forEach { memory.learn(it.first, it.second, -1) }
        learned?.let { memory.learn(it.first, it.second) }
        added.forEach { memory.learn(it.first, it.second) }
        val after = cursor()
        val previous = undo?.takeIf { useContext && matches.isNotEmpty() && it.cursor == at && it.matches.isNotEmpty() }
        undo = if (canUndo && after != null && after.before.endsWith(new))
            Undo(after, new, old, learned, matches, restore, added) else null
        pendingSpace = autoSpace
        val history = when {
            after == null || active != at -> SwipeReview()
            matches.isNotEmpty() && canReview(after) -> recent.add(at, after, new.trim(), matches, learned)
            keepHistory -> recent
            else -> SwipeReview()
        }
        refresh(after, matches.take(3).map { keyboard.casing(it.word) }, previous, history)
        return true
    }

    private fun cancelDictation() {
        dictation?.cancel()
        dictation = null
    }

    private fun dictate() {
        if (!shown || !mode.words) return
        resetReview()
        job?.cancel()
        keyboard.autofill.clear()
        val at = cursor() ?: return keyboard.message("Place the cursor where you want to dictate")
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            keyboard.message("Offline dictation isn’t available on this device")
            return
        }
        if (checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED) {
            startActivity(Intent(this, MicrophoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        active = at
        val session = Dictation(OnDeviceSpeech(this),
            status = { keyboard.message(it) },
            commit = { text ->
                dictation = null
                val insert = at.insertion(text)
                if (shown && !edit(at, "", insert, autoSpace = insert.endsWith(' '))) refresh()
            },
            error = { message ->
                dictation = null
                if (shown) keyboard.message(message)
            }
        )
        dictation = session
        session.start()
    }

    private fun press(key: String) {
        dictation?.let { session ->
            if (key == SPACE || key == DICTATE || key == RETURN) return session.stop()
            cancelDictation()
            if (key == BACK) return refresh(swipes = alternatives)
        }
        if (key == DICTATE) return dictate()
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
                last.added.forEach { memory.learn(it.first, it.second, -1) }
                last.restore.forEach { memory.learn(it.first, it.second) }
                literal = cursor()
            }
            refresh()
            return
        }
        val punctuation = key == ELLIPSIS || (key.length == 1 && key[0] in ".,?!;:")
        if (at != null && strip && punctuation) {
            edit(at, " ", key, canUndo = false, keepHistory = true)
            return
        }
        if (at != null && at.clean && at.word.isNotEmpty() && (key == SPACE || punctuation)) {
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
            refresh(history = if (at == active) recent else SwipeReview())
            return
        }
        when (key) {
            BACK -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            RETURN -> if (!sendDefaultEditorAction(true)) sendKeyChar('\n')
            else -> ic.commitText(key, 1)
        }
        literal = null
        val keep = at != null && active == at && (punctuation || key == SPACE ||
            (at.chunk.isEmpty() && key.lowercase() in listOf("a", "i")))
        refresh(history = if (keep) recent else SwipeReview())
    }

    private fun glide(path: List<Pt>) {
        cancelDictation()
        val at = cursor() ?: return
        val prior = at.before.trimEnd(' ').words().lastOrNull().orEmpty()
        val scores = forecast?.likelihood?.takeIf { at == active }
        val limit = if (canReview(at)) REVIEW_CHOICES else 12
        val matches = words?.swipe?.rank(path, prior, memory.habits, scores, limit).orEmpty()
        val best = matches.firstOrNull()?.word?.let(keyboard::casing)
        if (best == null) {
            resetReview()
            job?.cancel()
            keyboard.message("Didn't catch that swipe. Try again.")
            return
        }
        val prefix = if (at.chunk.isNotEmpty() && at.before.last() !in "([\"") " " else ""
        edit(at, "", prefix + best + " ", at.learning(best, append = true), matches = matches, autoSpace = true)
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

    private suspend fun completion(at: Cursor): String? {
        delay(110)
        if (cursor() != at) return null
        memory.habits.completion(at.line)?.let { return it }
        delay(200)
        contextJob?.join()
        val scores = forecast
        val habits = Habits(memory.habits.counts.toMutableMap())
        return withContext(worker) { getModel().complete(at.line, habits, scores) }
    }

    private suspend fun review(at: Cursor, previous: Undo): Boolean {
        val current = undo?.takeIf { it.cursor == at && it.matches.isNotEmpty() } ?: return false
        val word = previous.changed.trim()
        val next = current.changed.trim()
        val suffix = "$word $next "
        if (!at.line.endsWith(suffix)) return false
        val prefix = at.line.dropLast(suffix.length)
        val replacement = withContext(worker) {
            getModel().reviewSwipe(prefix, previous.matches.take(12), next.lowercase())
        }?.matchCase(word) ?: return false
        if (cursor() != at || undo !== current) return false
        keyboard.offer(0, "$word → $replacement") {
            val learned = previous.learned?.let { (before, words) ->
                before to (words.replaceAfterLast(' ', replacement, replacement) + " $next")
            }
            edit(at, suffix, "$replacement $next ", learned, autoSpace = true,
                restore = listOfNotNull(previous.learned, current.learned))
        }
        return true
    }

    private fun suggest(at: Cursor, previous: Undo?) {
        job = scope.launch {
            try {
                if (previous != null && review(at, previous)) return@launch
                val phrase = if (at.canComplete) completion(at) else null
                val swiped = alternatives.isNotEmpty()
                val slot = if (swiped || phrase == null) 0 else prediction.picks.indexOf(phrase).coerceAtLeast(0)
                if (phrase != null && cursor() == at) {
                    keyboard.offer(slot, "✦ $phrase") {
                        edit(at, "", "$phrase ", at.learning(phrase, append = true), autoSpace = true)
                    }
                }

                if (at == literal || !at.canProofread) return@launch
                delay(650)
                if (cursor() != at) return@launch
                val habits = Habits(memory.habits.counts.toMutableMap())
                val correction = withContext(worker) {
                    getModel().proofread(at.line.trimEnd(), habits)
                } ?: return@launch
                if (cursor() != at) return@launch
                // After a swipe, the first slot echoes the committed word. Leave both alternatives in place.
                val index = if (swiped) 0 else if (slot == 2) 1 else 2
                keyboard.offer(index, correction.label) {
                    val start = correction.start
                    edit(at, at.line.substring(start), correction.applyTo(at.line).substring(start), autoSpace = pendingSpace)
                }
            } catch (e: Exception) {
                ensureActive()
            }
        }
    }
}
