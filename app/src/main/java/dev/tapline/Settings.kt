package dev.tapline

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.inputmethod.EditorInfo

fun Context.dp(size: Int) = (size * resources.displayMetrics.density + .5f).toInt()

fun Context.round(fill: Int, radius: Int) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
}

const val LEARN = "learn"
const val AUTO = "auto"
const val PHRASES = "phrases"
const val HAPTIC = "haptic"
const val ROOMY = "roomy"
const val CONTEXT = "context"
const val CAPS = "caps"

val Context.settings get() = getSharedPreferences("settings", Context.MODE_PRIVATE)
val Context.vocabulary get() = getSharedPreferences("vocabulary", Context.MODE_PRIVATE)

data class Mode(val words: Boolean, val private: Boolean, val numbers: Boolean) {
    companion object {
        fun from(type: Int, options: Int): Mode {
            val kind = type and InputType.TYPE_MASK_CLASS
            val text = kind == InputType.TYPE_CLASS_TEXT
            val variation = type and InputType.TYPE_MASK_VARIATION
            val natural = text && variation in setOf(
                InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
                InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
                InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT, InputType.TYPE_TEXT_VARIATION_PERSON_NAME,
            ) && type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0
            val incognito = options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
            return Mode(natural, !natural || incognito || variation == InputType.TYPE_TEXT_VARIATION_PERSON_NAME,
                kind == InputType.TYPE_CLASS_NUMBER || kind == InputType.TYPE_CLASS_PHONE || kind == InputType.TYPE_CLASS_DATETIME)
        }
    }
}

class Memory(private val context: Context) {
    val habits = Habits()
    private val disk = context.vocabulary
    var active = false
        private set

    fun start(allowed: Boolean) {
        habits.counts.clear()
        active = allowed && context.settings.getBoolean(LEARN, true)
        if (active) disk.all.forEach { (k, v) -> if (v is Int) habits.counts[k] = v }
    }

    fun learn(previous: String, word: String, amount: Int = 1) {
        if (!active || !context.settings.getBoolean(LEARN, true)) return
        val size = habits.counts.size
        habits.learn(previous, word, amount)
        val change = disk.edit()
        if (size - habits.counts.size > 2) {
            change.clear()
            habits.counts.forEach { (key, value) -> change.putInt(key, value) }
        } else {
            for (key in listOf(word, "$previous $word")) {
                val value = habits.counts[key]
                if (value != null) change.putInt(key, value) else change.remove(key)
            }
        }
        change.apply()
    }
}
