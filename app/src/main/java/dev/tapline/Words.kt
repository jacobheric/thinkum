package dev.tapline

import org.msgpack.core.MessagePack
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min

internal val shorthand = setOf(
    "lol", "lmao", "rofl", "tbh", "idk", "ik", "idc", "brb", "btw", "imo", "imho",
    "omw", "ily", "omg", "jk", "ngl", "ty", "thx", "ttyl", "np", "rn", "lmk",
    "yeah", "yep", "nah", "ok", "okay", "pls", "plz", "haha", "hahaha",
    "yay", "hmm", "gonna", "wanna", "gotta", "kinda", "y'all", "yup", "nope",
    "tmrw", "tmr", "tho", "fyi", "wfh", "sms", "wifi", "irl", "asap", "u", "ur",
)

private val contractions = listOf(
    "i'm", "i'll", "i've", "i'd", "you're", "you'll", "you'd", "you've", "we're",
    "we've", "we'll", "they're", "they'll", "don't", "can't", "won't", "couldn't",
    "shouldn't", "wouldn't", "didn't", "isn't", "wasn't", "aren't", "weren't",
    "haven't", "hasn't", "doesn't", "it's", "that's", "what's", "let's", "there's",
)
private val common = contractions.filterNot {
    it.replace("'", "") in setOf("ill", "id", "were", "well", "wed", "its", "lets", "cant", "wont")
}.associateBy { it.replace("'", "") } + mapOf(
    "teh" to "the", "thw" to "the", "tge" to "the", "yuo" to "you", "oyu" to "you",
    "adn" to "and", "anf" to "and", "nad" to "and", "hwo" to "how", "taht" to "that",
    "bht" to "but", "tjanks" to "thanks", "thabks" to "thanks", "thansk" to "thanks",
    "becuase" to "because", "tomorow" to "tomorrow", "woudl" to "would",
    "freind" to "friend", "definately" to "definitely", "wierd" to "weird",
)

private val starts = listOf("hey", "i", "yeah")
internal val phrases = listOf(
    "do you want to grab dinner", "do you want to grab coffee", "do you want to grab lunch",
    "i'm on my way home", "i'll be there in a few minutes", "sounds good to me",
    "let me know when you get here", "do you want to go", "are you still coming",
    "i love you too", "see you soon", "see you tomorrow", "see you later",
    "how are you doing", "what time are you leaving", "want to grab dinner",
    "can you pick up", "can we meet up", "what do you think", "i think so",
    "i don't know", "i can do that", "i'd say", "thank you so much", "no worries",
    "be right back", "at the house", "on the way", "in the morning", "a little bit",
    "looking forward to it", "talk to you later", "i'll call you back", "love you",
    "have a good night", "that works for me", "where are you", "i just got home",
    "i'm running late", "be there soon", "let's do it", "how about tomorrow",
)

internal val next = buildMap<String, MutableList<String>> {
    for (phrase in phrases) {
        val tokens = phrase.split(' ')
        for (i in 1 until tokens.size) {
            for (n in 1..min(2, i)) {
                getOrPut(tokens.subList(i - n, i).joinToString(" ")) { mutableListOf() }.add(tokens[i])
            }
        }
    }
}

internal val token = Regex("[a-z]+(?:'[a-z]+)?")
fun String.words() = lowercase().replace('’', '\'').split(' ').takeLast(3).takeLastWhile { token.matches(it) }

fun String.matchCase(example: String) = when {
    example.length > 1 && example.all { it.isUpperCase() } -> uppercase()
    example.firstOrNull()?.isUpperCase() == true -> replaceFirstChar(Char::uppercase)
    else -> this
}

class Habits(val counts: MutableMap<String, Int> = mutableMapOf()) {
    internal val sequences = mutableMapOf<String, Int>()

    internal fun table(key: String) = if (key.startsWith('#')) sequences else counts

    fun learn(previous: String, word: String, delta: Int = 1): Set<String> {
        val changed = mutableSetOf<String>()
        for (key in learningKeys(previous, word)) {
            val map = table(key)
            val count = (map[key] ?: 0) + delta
            if (count <= 0) map.remove(key) else map[key] = min(count, 200)
            changed.add(key)
        }
        fun trim(map: MutableMap<String, Int>, limit: Int) {
            if (map.size <= limit) return
            for ((key, _) in map.entries.sortedBy { it.value }.take(limit / 10)) {
                map.remove(key)
                changed.add(key)
            }
        }
        trim(counts, 1500)
        trim(sequences, 6000)
        return changed
    }

    fun favorites(previous: String): List<String> = counts.asSequence()
        .filter { (key, count) -> count >= 2 && if (previous.isEmpty()) ' ' !in key else key.startsWith("$previous ") }
        .sortedByDescending { it.value }.map { it.key.substringAfter(' ') }.take(16).toList()

    fun bonus(previous: String, word: String): Float =
        min(1.5f, (counts[word] ?: 0) * .2f) + min(2.5f, (counts["$previous $word"] ?: 0) * .7f)
}

data class Prediction(val picks: List<String>, val correction: String? = null)

class Words(input: InputStream) {
    private val frequency = buildMap {
        MessagePack.newDefaultUnpacker(input).use { data ->
            val buckets = data.unpackArrayHeader() - 1
            data.skipValue()
            repeat(buckets) { bucket ->
                repeat(data.unpackArrayHeader()) {
                    val word = data.unpackString()
                    if (word.length in 2..22 && token.matches(word)) put(word, 9f - bucket / 100f)
                }
            }
        }
        (shorthand + contractions + starts + "a").forEach { put(it, max(4.6f, get(it) ?: 0f)) }
    }
    private val prefixes = frequency.keys.groupBy { it.first() }
    val swipe = Swipe(frequency)
    private val candidates = frequency.keys.filter { it.length >= 4 }.groupBy { it.first() to it.length }

    fun predict(previous: String, raw: String, habits: Habits): Prediction {
        val word = raw.lowercase().replace('’', '\'')
        val history = previous.trimEnd(' ').words()
        val prev = history.lastOrNull().orEmpty()
        val likely = (habits.favorites(prev) + next[history.takeLast(2).joinToString(" ")].orEmpty() +
            next[prev].orEmpty()).distinct()
        if (word.isEmpty()) return Prediction((likely + starts).distinct().take(3))
        if (word.length > 22) return Prediction(emptyList())
        val personal = habits.counts[word] ?: 0
        val fixed = common[word]?.takeIf { it != word && personal < 2 }
        val known = word in frequency || personal >= 2 || (personal == 1 && word.length >= 4)
        val options = mutableMapOf<String, Float>()
        fun score(candidate: String, cost: Float) {
            if (candidate == word) return
            val zipf = frequency[candidate] ?: return
            val weight = zipf * .54f - cost + habits.bonus(prev, candidate) +
                (if (candidate in likely) 1.1f else 0f) - (if (candidate.first() != word.first()) .4f else 0f)
            options[candidate] = max(options[candidate] ?: -100f, weight)
        }
        if (!known && word.length >= 3 && fixed == null) {
            val letters = "abcdefghijklmnopqrstuvwxyz'"
            for (i in 0..word.length) {
                val left = word.take(i)
                val right = word.drop(i)
                if (i < word.length) {
                    score(left + right.drop(1), if (word.getOrNull(i - 1) == word[i]) .35f else 1.3f)
                    if (i + 1 < word.length) score(left + right[1] + right[0] + right.drop(2), .1f)
                }
                for (c in letters) {
                    score(left + c + right, if (c == '\'') .2f else 1.2f)
                    if (i < word.length && c != word[i]) {
                        score(left + c + right.drop(1), if (near(c, word[i])) .7f else 2.4f)
                    }
                }
            }
            if (options.isEmpty() && word.length >= 6) {
                for (n in word.length - 2..word.length + 2) {
                    for (candidate in candidates[word.first() to n].orEmpty()) {
                        if (twoEdits(word, candidate)) score(candidate, 2.4f)
                    }
                }
            }
        }
        val ranked = options.entries.sortedByDescending { it.value }
        val first = ranked.firstOrNull()
        val correction = if (raw.drop(1).any(Char::isUpperCase)) null
            else fixed ?: first?.takeIf {
                word.length >= 4 && it.value > 1.15f && it.value - (ranked.getOrNull(1)?.value ?: -10f) >= .38f
            }?.key
        val completions = (likely.asSequence() + habits.favorites("").asSequence() +
            prefixes[word.first()].orEmpty().asSequence())
            .filter { it != word && it.startsWith(word) }.distinct().take(3).toList()
        val literal = word.takeIf { correction != null && !known }
        val picks = (listOfNotNull(correction, literal) + completions.take(1) + ranked.map { it.key } + completions)
            .distinct().take(3).map { it.matchCase(raw) }
        return Prediction(picks, correction?.matchCase(raw))
    }

    private fun twoEdits(a: String, b: String): Boolean {
        var prev = IntArray(b.length + 1) { it }
        var row = IntArray(b.length + 1)
        for (i in a.indices) {
            row[0] = i + 1
            var best = row[0]
            for (j in b.indices) {
                row[j + 1] = minOf(prev[j + 1] + 1, row[j] + 1, prev[j] + if (a[i] == b[j]) 0 else 1)
                best = min(best, row[j + 1])
            }
            if (best > 2) return false
            val tmp = prev
            prev = row
            row = tmp
        }
        return prev.last() <= 2
    }
}
