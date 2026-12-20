package com.sokolovskiy.party.games.abbr

/**
 * Common Ukrainian words, to keep only headlines everybody can guess: stems of the most frequent word forms
 * (`data/abbr-vocab.txt`). A word is known if its stem is in the list, so any form of a common word passes.
 */
class Vocab(stems: Collection<String>) {
    private val set = stems.toHashSet()

    fun knows(word: String): Boolean = Headline.norm(word).split('-').filter { it.isNotEmpty() }.all { stem(it) in set }

    companion object {
        // longest first; the same list the vocabulary file was built with
        private val ENDINGS = listOf(
            "ами", "ями", "ові", "еві", "єві", "ого", "ому", "ими", "іми", "ях", "ах", "ою", "ею", "єю",
            "ом", "ем", "ам", "ям", "ів", "їв", "ий", "ій", "ия", "ая", "яя", "ое", "ее", "ые",
            "а", "я", "у", "ю", "і", "и", "е", "є", "о", "ь", "ї", "й", "ы",
        )

        fun stem(t: String): String {
            for (e in ENDINGS) if (t.endsWith(e) && t.length - e.length >= 3) return t.substring(0, t.length - e.length)
            return t
        }

        fun fromText(text: String) = Vocab(text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList())
    }
}
