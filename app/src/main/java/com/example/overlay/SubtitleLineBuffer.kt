package com.example.overlay

/**
 * Rolling horizontal word-accumulator tailored for a LOCKED 2-line subtitle box.
 * Words accumulate horizontally across line 1 -> line 2, and oldest words scroll off the front
 * only when the combined text would exceed 2 lines.
 */
class SubtitleLineBuffer(
    private val staleResetMillis: Long = 5_500L,
    private val maxStoredWords: Int = 42,
) {
    private val words = ArrayDeque<String>()
    private var lastUpdateMillis: Long = 0L

    fun appendPhrase(phrase: String, nowMillis: Long = System.currentTimeMillis()) {
        val tokens = phrase.trim()
            .split(Regex("""\s+"""))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return

        // Clear stale old dialogue after a long pause so the box stays crisp and relevant
        if (lastUpdateMillis > 0L && (nowMillis - lastUpdateMillis) > staleResetMillis) {
            words.clear()
        }
        lastUpdateMillis = nowMillis

        tokens.forEach { words.addLast(it) }
        while (words.size > maxStoredWords) {
            words.removeFirst()
        }
    }

    fun currentText(): String = words.joinToString(" ")

    /**
     * Fits the trailing text into at most [maxLines] using the caller's line-count measurer.
     * Drops oldest words from the front until the text fits strictly inside 2 locked lines.
     */
    fun fitToTwoLines(
        maxLines: Int = 2,
        measureLineCount: (String) -> Int,
    ): String {
        if (words.isEmpty()) return ""
        var candidate = words.joinToString(" ")
        while (words.size > 1 && measureLineCount(candidate) > maxLines) {
            words.removeFirst()
            candidate = words.joinToString(" ")
        }
        return candidate
    }

    fun clear() {
        words.clear()
        lastUpdateMillis = 0L
    }
}
