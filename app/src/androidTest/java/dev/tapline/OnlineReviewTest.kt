package dev.tapline

import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class OnlineReviewTest {
    @Test fun replayExercise() = runBlocking {
        if (InstrumentationRegistry.getArguments().getString("online") != "exercise") return@runBlocking
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        check(context.settings.getBoolean(REVIEW_ENABLED, false))
        val run = JSONObject(context.resultFile().readFully().decodeToString())
        check(run.getString("source") == "exercise" && run.getInt("schema") == 1)
        val prompts = context.prompts()
        val sentences = run.getJSONArray("sentences")
        val swipe = Words(context.assets.open("small_en.msgpack")).swipe
        loadModel(context.assets).use { model ->
            for (i in prompts.indices) {
                val sentence = sentences.getJSONArray(i)
                val prefix = mutableListOf<String>()
                val rows = prompts[i].indices.map { j ->
                    val record = sentence.getJSONObject(j)
                    val coords = record.getJSONArray("path")
                    val path = List(coords.length() / 2) { k ->
                        Pt(coords.getInt(k * 2) / 1000f, coords.getInt(k * 2 + 1) / 1000f)
                    }
                    val scores = if (prefix.isEmpty()) null else model.forecast(prefix.joinToString(" ")).likelihood
                    val matches = swipe.rank(path, prefix.lastOrNull().orEmpty(), Habits(), scores, REVIEW_CHOICES)
                    if (matches.isNotEmpty()) prefix.add(matches.first().word)
                    matches
                }
                val swipes = rows.filter { it.isNotEmpty() }
                val start = SystemClock.elapsedRealtime()
                val picks = context.reviewOnline(swipes).iterator()
                val ms = SystemClock.elapsedRealtime() - start
                val before = rows.map { it.firstOrNull()?.word }
                val after = rows.map { if (it.isEmpty()) null else it[picks.next()].word }
                val local = prompts[i].indices.count { before[it] == prompts[i][it] }
                val remote = prompts[i].indices.count { after[it] == prompts[i][it] }
                val losses = prompts[i].indices.count { before[it] == prompts[i][it] && after[it] != before[it] }
                inst.sendStatus(2, Bundle().apply {
                    putString("stream", "\nSentence ${i + 1}: $local local, $remote GPT, $losses lost, $ms ms\n")
                })
            }
        }
    }

    @Test fun fieldRestrictionsAndOptIn() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = UUID.randomUUID().toString()
        val prefs = context.getSharedPreferences(name, 0)
        val text = InputType.TYPE_CLASS_TEXT
        val editor = EditorInfo().apply { inputType = text }
        try {
            assertFalse(remoteAllowed(editor, prefs))
            prefs.edit().putBoolean(REVIEW_ENABLED, true).commit()
            assertFalse(remoteAllowed(editor, prefs))
            prefs.edit().putString(REVIEW_SECRET, "encrypted").commit()
            assertTrue(remoteAllowed(editor, prefs))
            editor.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            assertFalse(remoteAllowed(editor, prefs))
            editor.imeOptions = 0
            for (type in listOf(text or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                text or InputType.TYPE_TEXT_VARIATION_PERSON_NAME,
                text or InputType.TYPE_TEXT_VARIATION_URI,
                text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_NUMBER, InputType.TYPE_NULL)) {
                editor.inputType = type
                assertFalse(remoteAllowed(editor, prefs))
            }
            editor.inputType = text or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
            assertTrue(remoteAllowed(editor, prefs))
            prefs.edit().putBoolean(REVIEW_ENABLED, false).commit()
            assertFalse(remoteAllowed(editor, prefs))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test fun candidatesOnly() {
        val rows = List(4) { listOf(SwipeMatch("we", 0f, .04f), SwipeMatch("wet", .2f, 0f)) }
        val request = JSONObject(ReviewRequest.body(rows))
        assertFalse(request.getBoolean("store"))
        val input = JSONObject(request.getString("input"))
        assertEquals(4, input.length())
        assertEquals("[[\"we\",0,4],[\"wet\",20,0]]", input.getJSONArray("w0").toString())
        assertThrows(IllegalArgumentException::class.java) { ReviewRequest.body(rows.take(3)) }
        assertThrows(IllegalArgumentException::class.java) {
            ReviewRequest.body(rows + listOf(listOf(SwipeMatch("unknown", 0f, 0f, true))))
        }
        fun response(last: Any, state: String = "completed"): String {
            val data = JSONObject().put("w0", 1).put("w1", 0).put("w2", 0).put("w3", last)
            val text = JSONObject().put("type", "output_text").put("text", data.toString())
            val message = JSONObject().put("type", "message").put("content", JSONArray().put(text))
            return JSONObject().put("status", state).put("output", JSONArray().put(message)).toString()
        }
        assertEquals(listOf(1, 0, 0, 1), ReviewRequest.read(response(1), rows))
        for (invalid in listOf(response(2), response(-1), response("1"), response(.2), response(0, "incomplete"))) {
            assertThrows(IllegalArgumentException::class.java) { ReviewRequest.read(invalid, rows) }
        }
    }
}
