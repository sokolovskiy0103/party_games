package com.sokolovskiy.party.games.abbr

import org.json.JSONArray
import kotlin.random.Random

/** A news story: its headline (secret until the round ends) and the picture players see (a path under `web/`). */
class News(val title: String, val img: String)

/** Hands out each story once, then reshuffles. Shared across sessions so a reopened game doesn't repeat. */
class NewsBank(news: List<News>) {
    private val all = news
        .map { News(it.title.replace('\u00A0', ' ').trim().replace(Regex("\\s+"), " "), it.img.trim()) }
        .filter { it.img.isNotEmpty() && Headline.parse(it.title).guessable.size in Feed.MIN_WORDS..Feed.MAX_WORDS }
        .distinctBy { it.title }
    private val used = HashSet<String>()

    init { require(all.isNotEmpty()) { "no news" } }

    val size get() = all.size

    fun next(random: Random): News {
        if (all.all { it.title in used }) used.clear()
        val n = all.filter { it.title !in used }.random(random)
        used += n.title
        return n
    }

    fun reset() = used.clear()

    companion object {
        /** `[{"title": "…", "img": "games/abbr/img/….webp"}, …]` */
        fun fromJson(text: String): NewsBank {
            val a = JSONArray(text)
            return NewsBank((0 until a.length()).map { a.getJSONObject(it) }.map { News(it.getString("title"), it.getString("img")) })
        }
    }
}
