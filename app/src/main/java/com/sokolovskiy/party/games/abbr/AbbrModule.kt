package com.sokolovskiy.party.games.abbr

import com.sokolovskiy.party.core.GameEnv
import com.sokolovskiy.party.core.GameModule
import com.sokolovskiy.party.core.GameSession
import org.json.JSONObject
import kotlin.concurrent.thread
import kotlin.random.Random

class AbbrModule(private val fetcher: ((Vocab?) -> List<News>) = { Feed.fetch(it) }) : GameModule {
    override val id = "abbr"
    override val title = "Абревіатури"
    override val subtitle = "Картинка новини й лише перші літери заголовка — вгадай усі слова"
    override val minPlayers = 1
    override val emoji = "📰"

    /** Built-in stories for when the phone has no internet. */
    private var bank: NewsBank? = null
    /** Common words: fresh headlines with rarer ones are skipped. */
    private var vocab: Vocab? = null

    /** Fresh stories from the feeds, and which of them were already played this evening. */
    private var live: List<News> = emptyList()
    private val usedLive = HashSet<String>()
    private var fetchedAt = 0L
    private var fetching = false
    private var fetchFailed = false

    override fun create(env: GameEnv): GameSession {
        val b = bank ?: NewsBank.fromJson(env.asset("abbr-news.json")).also { bank = it }
        if (vocab == null) vocab = runCatching { Vocab.fromText(env.asset("abbr-vocab.txt")) }.getOrNull()
        lateinit var s: Session
        s = Session(env) { next(b, s.useLive) }
        refresh(env)
        return s
    }

    private fun next(b: NewsBank, useLive: Boolean): News {
        if (useLive) {
            // remembered by template, so tomorrow's «Яке свято …» or a reworded repeat doesn't come back
            val fresh = live.filter { Feed.shape(it.title) !in usedLive }
            if (fresh.isNotEmpty()) return fresh.random().also { usedLive += Feed.shape(it.title) }
        }
        return b.next(Random.Default)
    }

    /** Re-reads the feeds in the background if the last fetch is older than [STALE_MS] (or failed). Called under the lock. */
    private fun refresh(env: GameEnv) {
        val now = System.currentTimeMillis()
        if (fetching || (live.isNotEmpty() && now - fetchedAt < STALE_MS)) return
        fetching = true
        thread(name = "abbr-feed", isDaemon = true) {
            val v = vocab
            val got = runCatching { fetcher(v) }.getOrDefault(emptyList())
            env.locked {
                fetching = false
                fetchFailed = got.isEmpty()
                if (got.isNotEmpty()) { live = got; fetchedAt = System.currentTimeMillis() }
            }
            env.changed()
        }
    }

    private inner class Session(private val env: GameEnv, source: () -> News) : GameSession {
        val game = Game(source)
        var useLive = true

        override fun onJoin(id: String, name: String) { game.add(id, name) }

        override fun onLeave(id: String) = game.remove(id)

        override fun handle(pid: String?, isHost: Boolean, msg: JSONObject, now: Long) {
            when (msg.optString("t")) {
                "answer" -> pid?.let { game.answer(it, msg.optString("text")) }
                "hint" -> pid?.let { game.hint(it, msg.optInt("i", -1)) }
                "giveUp" -> pid?.let { game.giveUp(it) }
            }
            if (isHost) when (msg.optString("t")) {
                "rounds" -> game.setRounds(msg.optInt("v"))
                "seconds" -> game.setSeconds(msg.optInt("v"))
                "live" -> useLive = msg.optBoolean("v", true)
                "refresh" -> { fetchedAt = 0L; refresh(env) }
                "start" -> { refresh(env); game.startGame(now) }
                "reveal" -> game.forceReveal(true)
                "next" -> { refresh(env); game.next(true, now) }
                "abort" -> game.abort()
                "newGame" -> game.newGame()
            }
        }

        override fun state(pid: String?, isHost: Boolean, now: Long): JSONObject {
            for (p in env.room.players.values) game.players[p.id]?.connected = p.connected
            return game.stateJson(pid, isHost, now).put("feed", JSONObject()
                .put("live", useLive)
                .put("fetching", fetching)
                .put("failed", fetchFailed && live.isEmpty())
                .put("fresh", live.count { Feed.shape(it.title) !in usedLive }))
        }

        override fun tick(now: Long) = game.tick(now)
    }

    companion object {
        const val STALE_MS = 30 * 60 * 1000L
    }
}
