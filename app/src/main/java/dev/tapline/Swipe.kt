package dev.tapline

import kotlin.math.abs
import kotlin.math.sqrt

data class Pt(val x: Float, val y: Float) {
    fun squared(p: Pt): Float = (x - p.x) * (x - p.x) + (y - p.y) * (y - p.y)
}

val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
val centers = rows.flatMapIndexed { row, letters ->
    letters.mapIndexed { col, letter -> letter to Pt((10 - letters.length) / 2f + col + .5f, row + .5f) }
}.toMap()

fun near(a: Char, b: Char) = centers[a]?.let { centers[b]?.squared(it) ?: 10f }?.let { it <= 1.35f } == true

fun isGlide(key: Char, points: List<Pt>): Boolean {
    if (points.size < 2 || key !in centers) return false
    val start = points.first()
    val end = points.last()
    val travel = points.maxOf(start::squared)
    if (travel < .29f) return false
    if (travel > 1.6f) return true
    if (end.squared(centers.getValue(key)) < .25f) return false
    return start.squared(end) > .64f || (start.squared(end) > .29f &&
        centers.any { (letter, pt) -> letter != key && pt.squared(end) < .20f })
}

private const val SAMPLES = 24

private fun smooth(points: List<Pt>): List<Pt> {
    val result = mutableListOf(points.first())
    for (i in 1 until points.lastIndex) {
        val center = points[i]
        var x = center.x * 2
        var y = center.y * 2
        var weight = 2f
        for (j in maxOf(i - 3, 0)..minOf(i + 3, points.lastIndex)) {
            if (i == j) continue
            val w = (1 - center.squared(points[j]) * 2).coerceAtLeast(0f)
            x += points[j].x * w
            y += points[j].y * w
            weight += w
        }
        val sample = Pt(x / weight, y / weight)
        if (sample.squared(result.last()) > .045f) result.add(sample)
    }
    result.add(points.last())
    return result
}

fun interface WordLikelihood {
    fun score(word: String): Float
}

private class Shape(points: List<Pt>) {
    val length: Float
    val samples = FloatArray(SAMPLES * 2)

    init {
        val d = FloatArray(points.size)
        for (i in 1..points.lastIndex) d[i] = d[i - 1] + sqrt(points[i].squared(points[i - 1]))
        length = d.last()
        var end = 1
        for (i in 0 until SAMPLES) {
            val at = i * length / (SAMPLES - 1)
            while (end < points.lastIndex && d[end] < at) end++
            val ratio = (at - d[end - 1]) / (d[end] - d[end - 1]).coerceAtLeast(.0001f)
            val a = points[end - 1]
            val b = points[end]
            samples[2 * i] = a.x + (b.x - a.x) * ratio
            samples[2 * i + 1] = a.y + (b.y - a.y) * ratio
        }
    }

    // Keep the turns in order while allowing a finger to cut corners or overshoot a key.
    fun difference(template: Shape, cost: FloatArray): Float {
        cost.fill(Float.POSITIVE_INFINITY)
        cost[0] = 0f
        val target = template.samples
        val radius = if (length > 9f) 5 else 3
        for (i in 0 until SAMPLES) {
            val x = samples[2 * i]
            val y = samples[2 * i + 1]
            val begin = maxOf(0, i - radius)
            var diagonal = cost[begin]
            cost[begin] = Float.POSITIVE_INFINITY
            var best = Float.POSITIVE_INFINITY
            for (j in begin..minOf(SAMPLES - 1, i + radius)) {
                val dx = x - target[2 * j]
                val dy = y - target[2 * j + 1]
                val above = cost[j + 1]
                val error = dx * dx + 1.45f * dy * dy
                val step = minOf(diagonal, minOf(above, cost[j]) + .064f)
                cost[j + 1] = error + step
                best = minOf(best, cost[j + 1])
                diagonal = above
            }
            if (best > SAMPLES * 1.8f) return Float.MAX_VALUE
        }
        return cost[SAMPLES] / SAMPLES
    }
}

data class SwipeMatch(val word: String, val cost: Float, val gesture: Float, val personalWord: Boolean = false)

internal const val DIGIT_ROW = "1234567890"
private val numberWords = listOf("401k", "403b", "720p", "1080p", "1440p", "2160p", "2fa")

private fun letter(c: Char) = if (c in DIGIT_ROW) rows.first()[DIGIT_ROW.indexOf(c)] else c

class Swipe(private val frequency: Map<String, Float>) {
    private fun shape(word: String): Shape? {
        val path = word.mapNotNull { centers[letter(it)] }
        return if (path.size < 2) null else Shape(path)
    }
    private val shapes = (frequency.keys.asSequence() + numberWords).mapNotNull { word ->
        shape(word)?.let { word to it }
    }.groupBy { letter(it.first.first()) }

    fun decode(points: List<Pt>, previous: String, habits: Habits, context: WordLikelihood? = null): List<String> =
        rank(points, previous, habits, context).take(3).map { it.word }

    fun rank(points: List<Pt>, previous: String, habits: Habits, context: WordLikelihood?, limit: Int = 12): List<SwipeMatch> {
        if (points.size < 2) return emptyList()
        val stroke = Shape(smooth(points))
        if (stroke.length < .28f) return emptyList()
        val hits = mutableListOf<SwipeMatch>()
        val long = stroke.length > 8f
        val scale = (8f / stroke.length).coerceIn(.34f, 1f)
        val cost = FloatArray(SAMPLES + 1)
        fun consider(word: String, shape: Shape, personalWord: Boolean = false) {
            val start = centers[letter(word.first())] ?: return
            val end = centers[word.last()] ?: return
            val ends = points.first().squared(start) + points.last().squared(end)
            if (ends > 3.5f || abs(shape.length - stroke.length) > 2.8f + stroke.length * .7f) return
            // Cutting a corner shortens a swipe. Extra travel is stronger evidence of a missed turn.
            val extra = stroke.length - shape.length
            val lengthCost = if (extra > 0f) minOf(extra, 2f) * (if (long) .20f else .32f) else -extra * .02f
            val error = stroke.difference(shape, cost) + ends * (if (long) .18f else .24f) + lengthCost
            if (error > 2.1f) return
            val zipf = frequency[word] ?: if (word.first().isDigit()) 3.1f else 4.5f
            val familiarity = (zipf - 4f) * if (context == null) .25f else .18f
            val language = context?.score(word) ?: 0f
            val personal = habits.bonus(previous, word) * .15f
            val gesture = error / scale - personal
            hits.add(SwipeMatch(word, gesture - familiarity - language * 1.3f, gesture, personalWord))
        }
        for ((letter, center) in centers) {
            if (points.first().squared(center) <= 2.7f) {
                for ((word, shape) in shapes[letter].orEmpty()) consider(word, shape)
            }
        }
        for ((word, count) in habits.counts) {
            if ((count >= 2 || word.length >= 4) && ' ' !in word && word !in frequency) shape(word)?.let { consider(word, it, personalWord = true) }
        }
        return hits.sortedBy { it.cost }.take(limit)
    }
}
