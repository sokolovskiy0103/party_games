package com.sokolovskiy.party.games.umm

import com.sokolovskiy.party.core.GameEnv
import com.sokolovskiy.party.core.GameModule
import com.sokolovskiy.party.core.GameSession
import com.sokolovskiy.party.games.speech.Deck
import org.json.JSONObject

class UmmModule : GameModule {
    override val id = "umm"
    override val title = "Не мекай!"
    override val subtitle = "Говори на тему без «е-е-е», «ну» й забороненого слова — решта ловить кожну запинку"
    override val minPlayers = Game.MIN_PLAYERS
    override val emoji = "🙊"

    /** Shared across sessions so cards don't repeat when the game is reopened the same evening. */
    private var cards: Deck<Card>? = null
    private var challenges: Deck<String>? = null

    override fun create(env: GameEnv): GameSession {
        val c = cards ?: JSONObject(env.asset("umm-topics.json")).let { o ->
            val ch = o.getJSONArray("challenges")
            challenges = Deck((0 until ch.length()).map { ch.getString(it).trim() }.filter { it.isNotEmpty() })
            val a = o.getJSONArray("topics")
            Deck((0 until a.length()).map { a.getJSONObject(it) }.map { Card(it.getString("t").trim(), it.getString("ban").trim()) })
                .also { cards = it }
        }
        return Session(Game(c, challenges!!), env)
    }

    private class Session(private val game: Game, private val env: GameEnv) : GameSession {

        override fun onJoin(id: String, name: String) { game.add(id, name) }

        override fun onLeave(id: String) = game.remove(id)

        private fun syncOnline() {
            for (p in env.room.players.values) game.players[p.id]?.connected = p.connected
        }

        override fun handle(pid: String?, isHost: Boolean, msg: JSONObject, now: Long) {
            syncOnline()
            when (msg.optString("t")) {
                "swap" -> game.swapCard(pid, isHost)
                "begin" -> game.beginSpeech(pid, isHost, now)
                "buzz" -> game.buzz(pid, now)
                "vote" -> game.vote(pid, msg.optBoolean("v"), now)
                "admit" -> game.admit(pid, now)
                "next" -> game.next(pid, isHost)
            }
            if (isHost) when (msg.optString("t")) {
                "speech" -> game.setSpeech(msg.optInt("v", 0))
                "cycles" -> game.setCycles(msg.optInt("v", 0))
                "challenges" -> game.setChallenges(msg.optBoolean("v"))
                "start" -> game.startGame()
                "skip" -> game.skip(true)
                "abort" -> game.abort()
                "newGame" -> game.newGame()
            }
        }

        override fun state(pid: String?, isHost: Boolean, now: Long): JSONObject {
            syncOnline()
            return game.stateJson(pid, isHost, now)
        }

        override fun tick(now: Long): Boolean {
            syncOnline()
            return game.tick(now)
        }
    }
}
