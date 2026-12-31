package com.sokolovskiy.party.core

import kotlin.random.Random

/**
 * Remembers which questions of a bank were already asked, oldest first, so they don't come back
 * until the bank runs out, even after an app restart. [saved] is what [save] was last given.
 * Texts are kept as hashes: a collision only skips a question.
 */
class Played(saved: String = "", private val save: (String) -> Unit = {}) {
    private val seen = LinkedHashSet(saved.split(' ').filter { it.isNotEmpty() })

    /** A random item of [pool] not asked yet. If all were, the half asked longest ago is eligible again. */
    fun <T> pick(pool: List<T>, random: Random, text: (T) -> String): T {
        fun hash(item: T) = Integer.toHexString(text(item).hashCode())
        var fresh = pool.filter { hash(it) !in seen }
        if (fresh.isEmpty()) {
            val keys = pool.map { hash(it) }.toSet()
            seen.removeAll(seen.filter { it in keys }.let { it.take((it.size + 1) / 2) }.toSet())
            fresh = pool.filter { hash(it) !in seen }
        }
        val item = fresh.random(random)
        seen += hash(item)
        save(seen.joinToString(" "))
        return item
    }
}
