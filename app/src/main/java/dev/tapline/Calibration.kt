package dev.tapline

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

internal fun Context.prompts() = assets.open("calibration.txt").bufferedReader().useLines { lines ->
    lines.filter { it.isNotBlank() }.map { it.split(' ') }.toList()
}

internal fun Context.resultFile(demo: Boolean = false): AtomicFile {
    val name = if (demo) "calibration-demo.json" else "calibration.json"
    return AtomicFile(File(checkNotNull(getExternalFilesDir(null)), name))
}

internal data class Stroke(val points: List<Pt>, val tap: String? = null)

internal data class Attempt(val stroke: Stroke, val matches: List<SwipeMatch>) {
    val guess get() = matches.firstOrNull()?.word ?: stroke.tap.orEmpty()

    fun json() = JSONObject().apply {
        put("tap", stroke.tap)
        put("path", JSONArray().apply {
            for (point in stroke.points) {
                put((point.x * 1000).roundToInt())
                put((point.y * 1000).roundToInt())
            }
        })
        put("choices", JSONArray().apply {
            for (match in matches) put(JSONArray(listOf(match.word, match.cost, match.gesture)))
        })
    }
}

internal suspend fun replay(
    context: Context,
    sentences: List<List<Stroke>>,
    progress: suspend (Int) -> Unit = {}
): List<List<Attempt>> {
    val swipe = Words(context.assets.open("small_en.msgpack")).swipe
    val habits = Habits()
    var done = 0
    return loadModel(context.assets).use { model ->
        sentences.map { sentence ->
            val previous = mutableListOf<String>()
            sentence.map { stroke ->
                currentCoroutineContext().ensureActive()
                val matches = if (stroke.tap != null) emptyList() else {
                    val likelihood = if (previous.isEmpty()) null else model.forecast(previous.joinToString(" ")).likelihood
                    swipe.rank(stroke.points, previous.lastOrNull().orEmpty(), habits, likelihood)
                }
                val attempt = Attempt(stroke, matches)
                if (attempt.guess.isNotEmpty()) previous.add(attempt.guess)
                progress(++done)
                attempt
            }
        }
    }
}

internal fun saveRun(file: AtomicFile, results: List<List<Attempt>>, demo: Boolean = false) {
    val json = JSONObject().apply {
        put("schema", 1)
        put("source", if (demo) "simulation" else "exercise")
        put("version", BuildConfig.VERSION_NAME)
        put("sentences", JSONArray().apply {
            for (sentence in results) put(JSONArray(sentence.map { it.json() }))
        })
    }
    val output = file.startWrite()
    try {
        output.write(json.toString().toByteArray())
        file.finishWrite(output)
    } catch (e: Exception) {
        file.failWrite(output)
        throw e
    }
}
