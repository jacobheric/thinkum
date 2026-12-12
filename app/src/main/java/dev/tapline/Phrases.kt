package dev.tapline

import java.security.MessageDigest
import java.util.Base64

private const val window = 10
private val space = Regex(" +")

private fun String.tail() = substringAfterLast('\n').lowercase().replace('’', '\'')
    .trimEnd(' ').split(space).takeLast(window - 1).takeLastWhile { it.length <= 20 && token.matches(it) }

// Longer sequences need an exact count, but we don't need to save the text of the phrase.
private fun fingerprint(words: List<String>): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(words.joinToString(" ").toByteArray())
    return "#" + Base64.getEncoder().encodeToString(digest.copyOf(12))
}

internal fun learningKeys(previous: String, addition: String): List<String> {
    val words = addition.lowercase().replace('’', '\'').split(' ')
    if (words.any { it.length > 20 || !token.matches(it) }) return emptyList()
    val history = previous.tail().toMutableList()
    return buildList {
        for (word in words) {
            add(word)
            history.lastOrNull()?.let { add("$it $word") }
            history.add(word)
            for (size in 3..minOf(history.size, window)) add(fingerprint(history.takeLast(size)))
        }
    }
}

private val familiar = (phrases + listOf(
    "a penny saved is a penny earned", "take me out to the ballgame",
    "a picture is worth a thousand words", "a stitch in time saves nine",
    "better late than never", "better safe than sorry", "the early bird catches the worm",
    "when it rains it pours", "where there's a will there's a way", "so far so good",
    "two wrongs don't make a right", "actions speak louder than words",
    "if it ain't broke don't fix it", "all good things come to an end",
    "long time no see", "speak of the devil", "at the end of the day",
    "on the other hand", "as a matter of fact", "as far as i know",
    "as soon as i can", "as soon as you can", "in the middle of nowhere",
    "i'll let you know", "i'll text you when i get there", "i'll call you when i get home",
    "let me know what you think", "let me know when you're free", "let me know if you need anything",
    "do you have a minute", "do you want me to", "what time will you be home",
    "what do you want for dinner", "what are you up to", "how was your day",
    "sorry i missed your call", "sorry for the late reply", "thanks for letting me know",
    "thanks for the heads up", "thanks for checking in", "hope you have a great day",
    "have a good weekend", "see you in a bit", "see you in the morning",
    "i'll be right there", "i'll be home soon", "i'm on my way back",
    "on my way home", "i'm almost there", "i'm about to leave", "i'll see you soon",
    "give me a call", "call me when you get a chance", "are you on your way",
    "this is a test of the emergency broadcast system"
)).map { it.split(' ') }

private val openings = buildMap<String, MutableSet<String>> {
    for (phrase in familiar) {
        for (size in 2 until phrase.size) {
            val start = phrase.take(size).joinToString(" ")
            getOrPut(start) { mutableSetOf() }.add(phrase.drop(size).joinToString(" "))
        }
    }
}

internal fun Habits.completion(text: String): String? {
    val words = text.tail()
    val prefixes = (words.size downTo 2).map(words::takeLast)
    prefixes.firstNotNullOfOrNull(::continued)?.let { return it }
    for (prefix in prefixes) {
        val matches = openings[prefix.joinToString(" ")] ?: continue
        val ending = matches.singleOrNull() ?: return null
        if (ending.count { it == ' ' } >= 5) return null
        if (prefix.size >= 3 || prefix.sumOf { it.length } >= 6) return ending
    }
    return null
}

private fun Habits.continued(prefix: List<String>): String? {
    if (sequences.isEmpty()) return null
    val history = prefix.toMutableList()
    while (history.size < window) {
        val matches = favorites(history.last()).mapNotNull { word ->
            val count = sequences[fingerprint(history + word)] ?: return@mapNotNull null
            if (count >= 2) word to count else null
        }
        val best = matches.maxByOrNull { it.second } ?: break
        if (best.second * 2 <= matches.sumOf { it.second }) break
        history.add(best.first)
    }
    return history.drop(prefix.size).joinToString(" ").ifEmpty { null }
}
