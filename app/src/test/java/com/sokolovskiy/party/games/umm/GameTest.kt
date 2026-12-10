package com.sokolovskiy.party.games.umm

import com.sokolovskiy.party.games.speech.Deck
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class GameTest {

    private fun game(n: Int = 4): Pair<Game, List<String>> {
        val g = Game(
            Deck(listOf(Card("Борщ", "буряк"), Card("Море", "вода"), Card("Кіт", "кіт"))),
            Deck(listOf("Пошепки", "Як робот")),
            Random(3),
        )
        val ids = (1..n).map { "p$it".also { id -> g.add(id, "P$it") } }
        return g to ids
    }

    private fun score(g: Game, id: String) = g.players[id]!!.score

    @Test fun needsThreePlayers() {
        val (g, _) = game(2)
        assertFalse(g.startGame())
        g.add("p3", "P3")
        assertTrue(g.startGame())
        assertEquals(Game.Phase.PREP, g.phase)
        assertEquals("p1", g.speaker)
        assertTrue(g.card != null)
    }

    @Test fun lastingToTheEndScores() {
        val (g, _) = game()
        g.startGame()
        assertFalse(g.beginSpeech("p2", false, 0))
        assertTrue(g.beginSpeech("p1", false, 0))
        assertFalse(g.tick(44_999))
        assertTrue(g.tick(45_000))
        assertEquals(Game.Phase.RESULT, g.phase)
        assertEquals(Game.SURVIVE_PTS, score(g, "p1"))
        assertEquals(1, g.players["p1"]!!.survived)
        assertTrue(g.next("p1", false))
        assertEquals("p2", g.speaker)
    }

    @Test fun buzzStopsTheClockAndAStandingBuzzEndsTheTurn() {
        val (g, _) = game()
        g.startGame(); g.beginSpeech("p1", false, 0)
        assertFalse(g.buzz("p1", 1000)) // the speaker can't buzz
        assertTrue(g.buzz("p2", 10_000))
        assertEquals(Game.Phase.BUZZ, g.phase)
        assertEquals(35_000, g.left)
        assertFalse(g.buzz("p3", 10_100)) // one buzz at a time
        assertFalse(g.vote("p2", true, 10_200)) // the buzzer doesn't vote
        assertTrue(g.vote("p3", true, 10_300))
        assertEquals(Game.Phase.BUZZ, g.phase)
        assertTrue(g.vote("p4", false, 10_400))
        // 1:1 — a tie doesn't stand
        assertEquals(Game.Phase.SPEECH, g.phase)
        assertEquals(10_400 + 35_000, g.deadline)
        assertEquals(Game.FALSE_PTS, score(g, "p1"))
        assertFalse(g.buzz("p2", 11_000)) // blocked for the rest of the turn
        assertTrue(g.buzz("p3", 12_000))
        g.vote("p2", true, 12_100); g.vote("p4", true, 12_200)
        assertEquals(Game.Phase.RESULT, g.phase)
        assertEquals("p3", g.catcher)
        assertEquals(Game.CATCH_PTS, score(g, "p3"))
        assertEquals(Game.FALSE_PTS, score(g, "p1"))
        assertEquals(1, g.players["p1"]!!.spoke)
        assertEquals(1, g.players["p2"]!!.missed)
    }

    @Test fun speakerCanAdmit() {
        val (g, _) = game()
        g.startGame(); g.beginSpeech("p1", false, 0)
        g.buzz("p4", 5000)
        assertFalse(g.admit("p2", 5100))
        assertTrue(g.admit("p1", 5100))
        assertEquals(Game.Phase.RESULT, g.phase)
        assertEquals("p4", g.catcher)
        assertTrue(g.last!!.admitted)
    }

    @Test fun voteTimesOutWithTheVotesSoFar() {
        val (g, _) = game()
        g.startGame(); g.beginSpeech("p1", false, 0)
        g.buzz("p2", 5000)
        g.vote("p3", true, 6000)
        assertFalse(g.tick(5000 + Game.VOTE_MS - 1))
        assertTrue(g.tick(5000 + Game.VOTE_MS))
        assertEquals(Game.Phase.RESULT, g.phase)
        assertEquals("p2", g.catcher)
    }

    @Test fun offlineVotersAreNotWaitedFor() {
        val (g, _) = game()
        g.startGame(); g.beginSpeech("p1", false, 0)
        g.buzz("p2", 5000)
        g.vote("p3", false, 5100)
        assertEquals(Game.Phase.BUZZ, g.phase)
        g.players["p4"]!!.connected = false
        assertTrue(g.tick(5200))
        assertEquals(Game.Phase.SPEECH, g.phase)
    }

    @Test fun votesStaySecretUntilTheyClose() {
        val (g, _) = game()
        g.startGame(); g.beginSpeech("p1", false, 0)
        g.buzz("p2", 5000)
        g.vote("p3", true, 5100)
        for (v in listOf("p1", "p2", "p4", null)) {
            val st = g.stateJson(v, v == null, 5200)
            assertEquals(listOf("p3"), st.getJSONArray("voted").let { a -> (0 until a.length()).map { a.getString(it) } })
            assertFalse(st.optJSONObject("me")?.has("vote") == true)
            assertFalse(st.has("last"))
        }
        assertTrue(g.stateJson("p3", false, 5200).getJSONObject("me").getBoolean("vote"))
    }

    @Test fun buzzerLeavingResumesTheSpeech() {
        val (g, _) = game()
        g.startGame(); g.beginSpeech("p1", false, 0)
        g.buzz("p2", 5000)
        g.remove("p2")
        assertTrue(g.tick(6000))
        assertEquals(Game.Phase.SPEECH, g.phase)
        assertEquals(6000 + 40_000, g.deadline)
        assertEquals(0, score(g, "p1"))
    }

    @Test fun speakerLeavingPassesTheTurn() {
        val (g, _) = game()
        g.startGame(); g.beginSpeech("p1", false, 0)
        g.remove("p1")
        assertEquals(Game.Phase.PREP, g.phase)
        assertEquals("p2", g.speaker)
        g.remove("p2")
        assertEquals(Game.Phase.LOBBY, g.phase)
        assertTrue(g.notice!!.isNotEmpty())
    }

    @Test fun swapOnlyOnceAndOnlyBeforeSpeech() {
        val (g, _) = game()
        g.startGame()
        assertFalse(g.swapCard("p2", false))
        assertTrue(g.swapCard("p1", false))
        assertFalse(g.swapCard("p1", false))
    }

    @Test fun gameEndsAfterAllCycles() {
        val (g, ids) = game(3)
        g.setCycles(2)
        g.startGame()
        val order = ArrayList<String>()
        var t = 0L
        while (g.phase != Game.Phase.OVER) {
            assertEquals(Game.Phase.PREP, g.phase)
            order += g.speaker!!
            g.beginSpeech(g.speaker, false, t)
            t += 100_000
            g.tick(t)
            g.next(null, true)
        }
        assertEquals(ids + ids, order)
        assertNull(g.speaker)
        ids.forEach { assertEquals(2 * Game.SURVIVE_PTS, score(g, it)) }
        assertFalse(g.stateJson("p1", false, t).has("topic"))
    }

    @Test fun settingsOnlyInLobby() {
        val (g, _) = game()
        assertTrue(g.setSpeech(30))
        assertFalse(g.setSpeech(31))
        g.startGame()
        assertFalse(g.setSpeech(60))
        assertFalse(g.setChallenges(false))
    }

    @Test fun noChallengesWhenOff() {
        val (g, _) = game()
        g.setChallenges(false)
        g.startGame()
        repeat(20) { g.skip(true); if (g.phase == Game.Phase.OVER) g.startGame(); assertNull(g.challenge) }
    }

    @Test fun bankParses() {
        val o = listOf("src/main/assets/data", "app/src/main/assets/data").map(::File).first { it.isDirectory }
            .let { JSONObject(File(it, "umm-topics.json").readText()) }
        val t = o.getJSONArray("topics")
        assertTrue(t.length() >= 100)
        for (i in 0 until t.length()) {
            val c = t.getJSONObject(i)
            assertTrue(c.getString("t").isNotBlank())
            assertTrue(c.getString("ban").isNotBlank())
        }
        assertTrue(o.getJSONArray("challenges").length() >= 10)
    }
}
