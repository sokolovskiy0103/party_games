package com.sokolovskiy.party.core

import com.sokolovskiy.party.games.truth.Game
import com.sokolovskiy.party.games.truth.Question
import com.sokolovskiy.party.games.truth.QuestionBank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PlayedTest {
    private val pool = (1..10).map { "Q$it" }

    @Test fun nothingRepeatsAcrossRestarts() {
        var disk = ""
        val asked = List(10) { Played(disk) { disk = it }.pick(pool, Random(it)) { q -> q } }
        assertEquals(pool.toSet(), asked.toSet())
    }

    @Test fun exhaustedPoolBringsBackTheOldestHalf() {
        val p = Played()
        val asked = List(10) { p.pick(pool, Random(it)) { q -> q } }
        val again = List(5) { p.pick(pool, Random(it)) { q -> q } }
        assertEquals(asked.take(5).toSet(), again.toSet())
    }

    @Test fun singleItemPoolKeepsWorking() {
        val p = Played()
        repeat(3) { assertEquals("Q", p.pick(listOf("Q"), Random(1)) { q -> q }) }
    }

    @Test fun exhaustingOnePoolLeavesOthersAlone() {
        val p = Played()
        p.pick(listOf("X"), Random(1)) { it }
        repeat(11) { i -> p.pick(pool, Random(i)) { it } }
        assertEquals("Y", p.pick(listOf("X", "Y"), Random(1)) { it })
    }

    @Test fun newGameDoesNotForgetAskedQuestions() {
        val g = Game(QuestionBank(pool.map { Question(it, false) } + Question("A", true)), Random(1))
        repeat(4) { g.add("p$it", "P$it") }
        g.setSpice(Game.Spice.CLEAN)
        val asked = List(10) { g.startGame(); g.question!!.q.also { g.newGame() } }
        assertTrue(asked.toSet() == pool.toSet())
    }
}
