package dev.tapline

internal const val REVIEW_CHOICES = 64
internal const val REVIEW_WORDS = 12
internal const val REVIEW_MIN = 4

internal data class ReviewWord(
    val start: Int,
    val original: String,
    val choices: List<SwipeMatch>,
    val learned: Pair<String, String>? = null
) {
    val end get() = start + original.length

    fun agreesWith(text: String) = start >= 0 && text.startsWith(original, start)
}

internal data class SwipeReview(val words: List<ReviewWord> = emptyList()) {
    fun add(at: Cursor, after: Cursor, word: String, matches: List<SwipeMatch>, learned: Pair<String, String>?): SwipeReview {
        if (!after.before.endsWith("$word ") || !after.before.startsWith(at.before) ||
            matches.firstOrNull()?.personalWord != false || !matches.first().word.equals(word, true)) return SwipeReview()
        val start = after.before.length - word.length - 1
        if (start < at.before.length) return SwipeReview()
        val prior = words.takeIf { it.all { row -> row.agreesWith(at.before) } }.orEmpty()
        val current = ReviewWord(start, word, matches.filterNot { it.personalWord }.take(REVIEW_CHOICES), learned)
        return SwipeReview((prior + current).takeLast(REVIEW_WORDS))
    }

    fun corrections(picks: List<Int>): List<Correction> {
        require(picks.size == words.size)
        return words.zip(picks).mapNotNull { (word, index) ->
            val chosen = word.choices.getOrNull(index) ?: throw IllegalArgumentException()
            if (index == 0 || word.original.any(Char::isDigit) || chosen.word.any(Char::isDigit)) null
            else Correction(word.start, word.original, chosen.word.matchCase(word.original))
        }
    }

    fun applying(change: Correction): SwipeReview {
        val delta = change.replacement.length - change.original.length
        return SwipeReview(words.map { word ->
            when {
                word.start == change.start -> word.copy(original = change.replacement, learned = word.learned?.let { (before, added) ->
                    before to added.replaceAfterLast(' ', change.replacement, change.replacement)
                })
                word.start > change.start -> word.copy(start = word.start + delta, learned = word.learned?.let { (before, added) ->
                    change.applyTo(before) to added
                })
                else -> word
            }
        })
    }
}
