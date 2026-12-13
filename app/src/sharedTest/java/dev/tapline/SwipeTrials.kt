package dev.tapline

import java.util.Random
import kotlin.math.roundToInt
import kotlin.math.sqrt

object SwipeTrials {
    private fun trace(word: String, random: Random): List<Pt> {
        fun noise(radius: Float) = random.nextGaussian().toFloat() * radius
        val dx = noise(.18f)
        val dy = noise(.14f)
        val targets = word.map { c ->
            val center = centers.getValue(c)
            Pt(center.x + dx + noise(.34f), center.y + dy + noise(.27f))
        }
        val points = mutableListOf(targets.first())
        for ((a, b) in targets.zipWithNext()) {
            val n = 3 + (sqrt(a.squared(b)) * 3).roundToInt()
            val bend = noise(.22f)
            for (i in 1..n) {
                val t = i.toFloat() / n
                points.add(Pt(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t + 4 * bend * t * (1 - t)))
            }
        }
        return points.mapIndexed { i, point ->
            val window = points.subList(maxOf(0, i - 2), minOf(points.size, i + 3))
            val meanX = window.sumOf { it.x.toDouble() }.toFloat() / window.size
            val meanY = window.sumOf { it.y.toDouble() }.toFloat() / window.size
            Pt((meanX + noise(.08f)).coerceIn(.01f, 9.99f), (meanY + noise(.07f)).coerceIn(.01f, 2.99f))
        }
    }


    data class Results(val hits: Int, val top3: Int, val total: Int, val misses: Map<String, Int>) {
        override fun toString() = "$hits first, $top3 top three of $total. Top misses " +
            misses.entries.sortedByDescending { it.value }.take(12)
    }

    suspend fun run(swipe: Swipe, ai: ContextModel? = null): List<Results> {
        val sentences = listOf(
            "this is a test of the emergency",
            "will you call me when you get home", "meet me at the store after work",
            "would you like to grab coffee", "thanks for picking that up",
            "how are you doing today", "see you tomorrow morning", "on my way now",
            "we should go for a walk", "could you send me the address",
            "can we do that next week", "the kids are going to be late",
        )
        val conversation = listOf(
            "the concert sounded amazing until the rain started coming through the roof",
            "the funny part is that nobody noticed until after the inspection was over",
            "what happens if the insurance company refuses to cover the original repair",
            "apparently the local library has a recording studio you can reserve for free",
            "turns out the cat was watching a squirrel on the other side of the screen",
        )
        return listOf(sentences.take(1), sentences.drop(1), conversation).map { group ->
            val random = Random(4287)
            var hits = 0
            var top3 = 0
            var total = 0
            val misses = mutableMapOf<String, Int>()
            for (sentence in group) {
                val tokens = sentence.split(' ')
                for ((index, word) in tokens.withIndex()) {
                    if (word.length < 2) continue
                    val prefix = tokens.take(index).joinToString(" ")
                    val context = if (index > 0) ai?.forecast(prefix)?.likelihood else null
                    repeat(if (group.size == 1) 100 else 15) {
                        val picks = swipe.decode(trace(word, random), tokens.getOrNull(index - 1).orEmpty(), Habits(), context)
                        total++
                        if (picks.firstOrNull() == word) hits++ else {
                            val miss = "$word > " + (picks.firstOrNull() ?: "none")
                            misses[miss] = (misses[miss] ?: 0) + 1
                        }
                        if (word in picks) top3++
                    }
                }
            }
            Results(hits, top3, total, misses)
        }
    }
}
