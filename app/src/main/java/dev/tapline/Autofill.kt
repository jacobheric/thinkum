package dev.tapline

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi

val Context.suggestionHeight get() = dp(if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 38 else 45)

fun Context.autofillRequest(extras: Bundle): InlineSuggestionsRequest? {
    if (UiVersions.INLINE_UI_VERSION_1 !in UiVersions.getVersions(extras)) return null
    val chip = ViewStyle.Builder()
        .setBackground(Icon.createWithResource(this, R.drawable.autofill_chip))
        .setPadding(dp(10), 0, dp(10), 0)
        .build()
    val style = InlineSuggestionUi.newStyleBuilder()
        .setChipStyle(chip)
        .setSingleIconChipStyle(chip)
        .setTitleStyle(TextViewStyle.Builder().setTextColor(getColor(R.color.text)).setTextSize(14f).build())
        .setSubtitleStyle(TextViewStyle.Builder().setTextColor(getColor(R.color.secondary)).setTextSize(12f).build())
        .build()
    val height = suggestionHeight - dp(4)
    val width = (resources.displayMetrics.widthPixels - dp(16)).coerceAtLeast(dp(40))
    val spec = InlinePresentationSpec.Builder(Size(dp(40), height), Size(width, height))
        .setStyle(UiVersions.newStylesBuilder().addStyle(style).build())
        .build()
    return InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(6).build()
}

class AutofillRow(context: Context, private val toggle: (Boolean) -> Unit) : HorizontalScrollView(context) {
    private val chips = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }

    init {
        visibility = GONE
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(chips, LayoutParams(WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    fun clear() {
        chips.removeAllViews()
        scrollTo(0, 0)
        visibility = GONE
        toggle(false)
    }

    fun display(items: List<InlineSuggestion>) {
        val ordered = items.sortedByDescending { it.info.isPinned }
        render(ordered.size) { index, ready ->
            ordered[index].inflate(context, Size(WRAP_CONTENT, WRAP_CONTENT), context.mainExecutor, ready)
        }
    }

    fun render(count: Int, inflate: (Int, (View?) -> Unit) -> Unit) {
        clear()
        repeat(count) { i ->
            val slot = FrameLayout(context)
            chips.addView(slot, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                marginEnd = context.dp(5)
            })
            try {
                inflate(i) { view ->
                    // Android can finish rendering after focus has moved to a different field.
                    if (view != null && slot.parent === chips) {
                        slot.addView(view)
                        visibility = VISIBLE
                        toggle(true)
                    }
                }
            } catch (_: RuntimeException) {
                chips.removeView(slot)
            }
        }
    }
}
