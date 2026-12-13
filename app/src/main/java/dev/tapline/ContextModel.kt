package dev.tapline

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer
import android.content.res.AssetManager
import java.io.FileInputStream
import java.nio.channels.FileChannel
import kotlin.math.abs

private val terms = Regex("[a-zA-Z]+|[^a-zA-Z\\s]")
private val letters = Regex("[a-z]{2,18}")
private val questions = setOf("who", "when", "where", "why", "what", "how", "can", "will", "do", "did", "could", "are", "should", "would")
private val everyday = """
    a about after afternoon again ago ahead all already alright am an and any anything are around
    as at away awesome back be before better big bring by call can car check coffee come coming
    cool could couple day days dinner do doing done down early eat else evening everyone everything
    few fine for free friday from get getting give go going good got great grab had happy have he
    hear help her here him home hope hour hours i if in into is it just kids know last late later
    leave leaving let like little long look love lunch make me meet message might minute minutes
    moment monday more morning much my need next night no now of off ok okay on one or out over
    park pick place please probably ready really right saturday say see send she should so some
    something soon sorry sounds still store sunday take talk text thank thanks that the them there
    they think this time to today tomorrow tonight too town up us wait want way we week weekend
    well what when where will with work works would yeah yes you your
""".trim().split(Regex("\\s+")).toSet()

fun loadModel(assets: AssetManager): ContextModel {
    val vocab = assets.open("vocab.txt").bufferedReader().use { it.readLines() }
    val bytes = assets.openFd("context.onnx").use { file ->
        FileInputStream(file.fileDescriptor).channel.use {
            it.map(FileChannel.MapMode.READ_ONLY, file.startOffset, file.length)
        }
    }
    return ContextModel(vocab, bytes)
}

data class Correction(val start: Int, val original: String, val replacement: String) {
    val label get() = "$original → $replacement"
    fun applyTo(line: String) = line.replaceRange(start, start + original.length, replacement)
}

class ContextModel(private val vocab: List<String>, model: ByteBuffer) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val ids = vocab.withIndex().associate { it.value to it.index }
    private val session = OrtSession.SessionOptions().use { opts ->
        env.setTelemetry(false)
        opts.setIntraOpNumThreads(3)
        opts.setInterOpNumThreads(1)
        opts.addConfigEntry("session.intra_op.allow_spinning", "0")
        env.createSession(model, opts)
    }
    private val english = vocab.indices.filter { letters.matches(vocab[it]) }

    override fun close() = session.close()

    private suspend fun scores(tokens: List<String>, at: Int): FloatArray {
        currentCoroutineContext().ensureActive()
        val seq = LongArray(tokens.size + 2)
        seq[0] = 101
        seq[seq.lastIndex] = 102
        for (i in tokens.indices) seq[i + 1] = (ids[tokens[i]] ?: 100).toLong()
        seq[at + 1] = 103
        val logits = FloatArray(vocab.size)
        OnnxTensor.createTensor(env, arrayOf(seq)).use { input ->
            OnnxTensor.createTensor(env, arrayOf(LongArray(seq.size) { 1L })).use { mask ->
                session.run(mapOf("input_ids" to input, "attention_mask" to mask)).use { result ->
                    val buffer = (result[0] as OnnxTensor).floatBuffer
                    buffer.position((at + 1) * vocab.size)
                    buffer.get(logits)
                }
            }
        }
        return logits
    }

    suspend fun reviewSwipe(before: String, matches: List<SwipeMatch>, next: String): String? {
        if (matches.size < 2 || matches[1].cost - matches[0].cost >= .6f) return null
        val first = matches.first()
        val current = ids[first.word] ?: return null
        if (first.word in shorthand || next !in ids) return null
        val choices = matches.drop(1).filter {
            it.gesture - first.gesture < .55f && it.word in ids && it.word !in shorthand
        }
        if (choices.isEmpty()) return null
        val prefix = tokens(before)
        val row = scores(prefix + listOf("[MASK]", next), prefix.size)
        // The first pass used left context. Replace that forecast with evidence from both sides.
        fun score(match: SwipeMatch) = row[ids.getValue(match.word)] - 7f * match.gesture
        val best = choices.maxBy(::score)
        return best.word.takeIf { row[ids.getValue(it)] - row[current] > 2f && score(best) - score(first) > 1.6f }
    }

    suspend fun proofread(text: String, habits: Habits): Correction? {
        val spans = terms.findAll(text).toList()
        val tokens = spans.map { it.value.lowercase().replace('’', '\'') }
        if (tokens.size < 3) return null
        var best = 0f
        var suggestion: Correction? = null
        for (i in tokens.indices.reversed().take(12)) {
            val word = tokens[i]
            if (!letters.matches(word) || word in shorthand || (word !in ids && (word.length < 4 || spans[i].value.first().isUpperCase())) ||
                (habits.counts[word] ?: 0) > 1 ||
                tokens.getOrNull(i - 1) == "'" || tokens.getOrNull(i + 1) == "'" ||
                spans[i].value.drop(1).any(Char::isUpperCase)) continue
            val start = (i - 12).coerceAtLeast(0)
            val context = tokens.subList(start, minOf(i + 13, tokens.size))
            val row = scores(if (context.last() in listOf(".", "!", "?")) context else context + ".", i - start)
            val original = row[ids[word] ?: 100]
            val peak = row.max()
            if (peak - original < 7.2f) continue
            for (idx in english) {
                val gain = row[idx] - original
                if (gain < 7.2f || peak - row[idx] > 3.4f) continue
                val candidate = vocab[idx]
                if (candidate == word || candidate in shorthand || abs(candidate.length - word.length) > 2) continue
                val edits = distance(word, candidate)
                if (word !in ids && (edits > 1 || peak - row[idx] > 2.4f)) continue
                if (edits > 2 || (edits == 2 && (word.length < 4 || !word.startsWith(candidate.take(2)) || gain < 10.5f))) continue
                val score = gain - 2f * edits
                if (score > best) {
                    best = score
                    val span = spans[i]
                    suggestion = Correction(span.range.first, span.value, candidate.matchCase(span.value))
                }
            }
        }
        return suggestion
    }

    private fun tokens(text: String) = terms.findAll(text.lowercase().replace('’', '\''))
        .map { it.value }.toList().takeLast(16)

    private suspend fun predict(tokens: List<String>, masks: Int): FloatArray {
        val suffix = if (tokens.firstOrNull() in questions) "?" else "."
        return scores(tokens + List(masks) { "[MASK]" } + suffix, tokens.size)
    }

    class Forecast(val likelihood: WordLikelihood, val endings: FloatArray)

    suspend fun forecast(text: String): Forecast {
        val tokens = tokens(text)
        // A single mask favors sentence endings. More masks let the next word start a longer phrase.
        val middle = predict(tokens, 3)
        val ending = predict(tokens, 1)
        val likelihood = WordLikelihood { word ->
            val idx = ids[word.substringBefore('\'')] ?: return@WordLikelihood 0f
            val score = .52f * middle[idx] + .48f * ending[idx]
            (score * .095f).coerceIn(-.15f, .50f)
        }
        return Forecast(likelihood, ending)
    }

    suspend fun complete(text: String, habits: Habits, forecast: Forecast? = null): String? {
        val tokens = tokens(text)
        val prev = tokens.lastOrNull() ?: return null
        val row = forecast?.endings ?: predict(tokens, 1)
        val words = text.trim().lowercase().replace('’', '\'').split(' ')
        val matching = phrases.map { it.split(' ') }.mapNotNull { parts ->
            val overlap = (minOf(words.size, parts.size - 1) downTo 2).firstOrNull { n ->
                words.takeLast(n) == parts.take(n)
            } ?: return@mapNotNull null
            overlap to parts.drop(overlap)
        }.sortedByDescending { it.first }
        val hints = next[words.takeLast(2).joinToString(" ")].orEmpty() + next[prev].orEmpty()
        val personal = habits.favorites(prev)
        val candidates = (everyday + hints + personal).mapNotNull { candidate ->
            val idx = ids[candidate] ?: return@mapNotNull null
            val overlap = matching.firstOrNull { it.second.first() == candidate }?.first ?: 0
            val bias = habits.bonus(prev, candidate) * 2.3f + overlap * 1.4f + if (candidate in hints) 3.4f else 0f
            candidate to row[idx] + bias
        }
        val (word, weight) = candidates.maxByOrNull { it.second } ?: return null
        if (weight < row.max() - 4f) return null
        return matching.firstOrNull { it.second.first() == word }?.second?.joinToString(" ") ?: word
    }

    private fun distance(a: String, b: String): Int {
        val costs = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            var diagonal = costs[0]
            costs[0] = i + 1
            for (j in b.indices) {
                val above = costs[j + 1]
                costs[j + 1] = minOf(above + 1, costs[j] + 1, diagonal + if (a[i] == b[j]) 0 else 1)
                diagonal = above
            }
        }
        return costs.last()
    }
}
