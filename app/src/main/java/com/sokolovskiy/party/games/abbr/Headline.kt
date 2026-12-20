package com.sokolovskiy.party.games.abbr

/**
 * A headline split into words to guess. Punctuation around a word (and the hyphen inside «онлайн-шоу») stays visible;
 * one-letter words and anything with digits are [Word.free]: shown from the start and worth nothing.
 */
class Headline(val words: List<Word>) {

    /** [pre] and [post] are the visible text around the word (spaces, quotes, commas, a hyphen). */
    class Word(val pre: String, val text: String, val post: String) {
        val key = norm(text)
        val free = text.codePointCount(0, text.length) <= 1 || text.any { it.isDigit() } || key.length <= 1
        val letters: List<String> = text.codePoints().toArray().map { String(Character.toChars(it)) }
    }

    val guessable get() = words.filter { !it.free }

    companion object {
        private val wordRe = Regex("[\\p{L}\\p{N}'’ʼ`]+")

        fun parse(title: String): Headline {
            val words = ArrayList<Word>()
            var last = 0
            var pending = ""
            for (m in wordRe.findAll(title)) {
                val raw = m.value
                // apostrophes at the edges are quotes, not part of the word
                val core = raw.trim('\'', '’', 'ʼ', '`')
                if (core.isEmpty()) continue
                val start = m.range.first + raw.indexOf(core)
                val gap = title.substring(last, start)
                if (words.isEmpty()) pending = gap
                else words[words.size - 1] = words.last().let { Word(it.pre, it.text, gap) }
                words += Word(if (words.isEmpty()) pending else "", core, "")
                last = start + core.length
            }
            if (words.isNotEmpty()) words[words.size - 1] = words.last().let { Word(it.pre, it.text, title.substring(last)) }
            return Headline(words)
        }

        /** What two spellings of a word are compared by: case, apostrophes, ґ/г and ё/е don't matter. */
        fun norm(s: String): String = s.lowercase()
            .replace("'", "").replace("’", "").replace("ʼ", "").replace("`", "")
            .replace('ё', 'е').replace('ґ', 'г')

        /** Does a typed word match the headline's word? Exactly, after [norm]: the form of the word matters. */
        fun matches(typed: String, w: Word): Boolean = norm(typed) == w.key

        /**
         * How far a typed word is from the headline's word, if it's close enough to be a typo or another ending
         * («Лондони», «зірка» for «зірки»), else null. Such near misses are left for the host to accept.
         */
        fun near(typed: String, w: Word): Int? {
            val t = norm(typed)
            if (t == w.key || w.free || t.length < 2 || w.key.any { it.isDigit() }) return null
            val allowed = when {
                w.key.length <= 3 -> 1
                w.key.length <= 7 -> 2
                else -> 3
            }
            val d = levenshtein(t, w.key, allowed)
            return d.takeIf { it <= allowed && t[0] == w.key[0] || it <= 1 && w.key.length >= 4 }
        }

        /** Splits what a player typed into words, the same way a headline is split. */
        fun tokens(typed: String): List<String> =
            wordRe.findAll(typed).map { it.value.trim('\'', '’', 'ʼ', '`') }.filter { it.isNotEmpty() }.toList()

        private fun levenshtein(a: String, b: String, cap: Int): Int {
            if (kotlin.math.abs(a.length - b.length) > cap) return cap + 1
            var prev = IntArray(b.length + 1) { it }
            var cur = IntArray(b.length + 1)
            for (i in 1..a.length) {
                cur[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                }
                val t = prev; prev = cur; cur = t
            }
            return prev[b.length]
        }
    }
}
