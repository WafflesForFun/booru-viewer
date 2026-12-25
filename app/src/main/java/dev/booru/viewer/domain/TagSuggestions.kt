package dev.booru.viewer.domain

data class TagSuggestion(val name: String, val count: Long)

/** The word under the cursor: where it sits in the text, and the part to look up. */
data class ActiveWord(val start: Int, val end: Int, val prefix: String)

private const val MIN_PREFIX = 2

/** Null when there is nothing to complete: a short word, a metatag or a wildcard search. */
fun activeWord(text: String, cursor: Int): ActiveWord? {
    var start = cursor.coerceIn(0, text.length)
    var end = start
    while (start > 0 && !text[start - 1].isWhitespace()) start--
    while (end < text.length && !text[end].isWhitespace()) end++
    // A leading "-" or "~" is an operator that stays when the word is replaced.
    while (start < end && text[start] in "-~") start++
    val prefix = text.substring(start, end).lowercase()
    if (prefix.length < MIN_PREFIX || prefix.any { it in ":*%" }) return null
    return ActiveWord(start, end, prefix)
}

/** Returns the new text and cursor position, with one space after the inserted tag. */
fun insertTag(text: String, word: ActiveWord, tag: String): Pair<String, Int> {
    val rest = text.substring(word.end).trimStart()
    val head = text.substring(0, word.start) + tag + " "
    return head + rest to head.length
}
