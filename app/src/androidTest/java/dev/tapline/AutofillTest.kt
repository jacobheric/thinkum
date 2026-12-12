package dev.tapline

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import androidx.autofill.inline.Renderer
import androidx.autofill.inline.v1.InlineSuggestionUi
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.xmlpull.v1.XmlPullParser

class AutofillTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext

    @Test fun supportsInlineAutofill() {
        context.resources.getXml(R.xml.method).use { xml ->
            while (xml.next() != XmlPullParser.START_TAG) Unit
            assertTrue(xml.getAttributeBooleanValue("http://schemas.android.com/apk/res/android", "supportsInlineSuggestions", false))
        }
        assertNull(context.autofillRequest(Bundle()))
        val request = context.autofillRequest(Renderer.getSupportedInlineUiVersionsAsBundle())!!
        val spec = request.inlinePresentationSpecs.single()
        assertTrue(request.maxSuggestionCount > 1)
        assertTrue(spec.minSize.width < spec.maxSize.width)
        assertTrue(spec.maxSize.height <= context.suggestionHeight)
    }

    @Test fun providerViewsReplaceSuggestions() = inst.runOnMainSync {
        val keyboard = Keyboard(context, {}, {}, {}, {})
        val width = context.resources.displayMetrics.widthPixels
        fun height(): Int {
            keyboard.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            keyboard.layout(0, 0, width, keyboard.measuredHeight)
            return keyboard.height
        }
        val request = context.autofillRequest(Renderer.getSupportedInlineUiVersionsAsBundle())!!
        val style = request.inlinePresentationSpecs.single().style
        val action = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun chip(title: String): View {
            val content = InlineSuggestionUi.newContentBuilder(action).setTitle(title).setSubtitle("Example").build()
            return Renderer.render(context, content.slice, style)!!
        }
        fun left(view: View) = Rect().also { keyboard.offsetDescendantRectToMyCoords(view, it) }.left
        fun hasWord(): Boolean {
            val matches = arrayListOf<View>()
            keyboard.findViewsWithText(matches, "tomorrow", View.FIND_VIEWS_WITH_TEXT)
            return matches.isNotEmpty()
        }

        val password = Mode(false, true, false)
        keyboard.reset(password)
        val base = height()
        val first = chip("Personal")
        val second = chip("Other")
        var taps = 0
        first.setOnClickListener { taps++ }
        val pending = mutableListOf<(View?) -> Unit>()
        keyboard.autofill.render(2) { _, ready -> pending.add(ready) }
        pending[1](second)
        pending[0](first)
        assertEquals(View.VISIBLE, keyboard.autofill.visibility)
        assertEquals(base, height())
        assertTrue(first.width > 0 && first.height > 0)
        assertTrue(left(first) < left(second))
        first.performClick()
        assertEquals(1, taps)
        keyboard.autofill.display(emptyList())
        assertEquals(View.GONE, keyboard.autofill.visibility)
        assertEquals(base, height())

        keyboard.reset(Mode(true, false, false))
        keyboard.show(listOf("tomorrow"))
        assertTrue(hasWord())
        keyboard.autofill.render(1) { _, ready -> ready(chip("Account")) }
        keyboard.show(listOf("tomorrow"))
        assertFalse(hasWord())
        assertEquals(base, height())
        keyboard.autofill.clear()
        assertTrue(hasWord())
        keyboard.autofill.render(2) { i, ready ->
            if (i == 0) ready(null) else pending.add(ready)
        }
        keyboard.reset(password)
        val stale = chip("Expired")
        pending.last()(stale)
        assertNull(stale.parent)
        assertEquals(View.GONE, keyboard.autofill.visibility)
        assertEquals(base, height())
    }
}
