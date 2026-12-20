package com.sokolovskiy.party.games.abbr

import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/**
 * Pure game logic for «Абревіатури». Not thread-safe: the server guards it with a lock.
 *
 * A typed word close to a word of the headline but not the same (a typo, another ending) opens nothing: it is kept
 * as a claim, and once the headline is revealed the host may accept it — the word then scores its letters (no bonus).
 *
 * Every round everybody gets the same news picture and its headline as first letters only («Т С з н а…»). Each player
 * solves it on their own: a typed word that matches a word of the headline opens it for that player and scores
 * [POINTS_PER_LETTER] per letter, plus [FIRST_BONUS] to whoever guessed it first (with two or more players).
 * A player may open the next letter of a word for [LETTER_COST] points (the score may go below zero); a word opened to
 * the end this way scores nothing. The round ends when everybody has solved the headline or given up, when time runs
 * out, or when the host reveals it. After [rounds] rounds the highest score wins. Works for a single player too.
 *
 * Flow: LOBBY -> ROUND -> REVEAL -> ROUND … -> OVER.
 */
class Game(private val source: () -> News, private val random: Random = Random.Default) {
    enum class Phase { LOBBY, ROUND, REVEAL, OVER }

    class Player(val id: String, var name: String, val joinOrder: Int) {
        var connected = false
        var score = 0
        var words = 0
    }

    /** One player's progress on this round's headline. */
    private class Sheet(n: Int) {
        val solved = BooleanArray(n)
        /** Letters shown of each word (the first is always shown). */
        val shown = IntArray(n) { 1 }
        var gaveUp = false
        var gain = 0
        var lastGuess: String? = null
        var lastHits = 0
        var lastNear = 0
        /** Near misses: word index -> what the player typed. */
        val claims = LinkedHashMap<Int, String>()
        /** Claims the host has accepted / turned down. */
        val accepted = HashSet<Int>()
        val rejected = HashSet<Int>()
    }

    val players = LinkedHashMap<String, Player>()
    var phase = Phase.LOBBY; private set
    var rounds = DEFAULT_ROUNDS; private set
    var seconds = DEFAULT_SECONDS; private set
    var round = 0; private set
    var news: News? = null; private set
    var headline: Headline? = null; private set
    var deadline = 0L; private set
    private val sheets = HashMap<String, Sheet>()
    /** Who opened each word first (by guessing), for the reveal. */
    private val firstBy = HashMap<Int, String>()
    var notice: String? = null; private set
    private var nextOrder = 0

    // ---------- players ----------

    fun add(id: String, name: String): Player =
        players.getOrPut(id) { Player(id, name, nextOrder++) }.also { p ->
            p.name = name
            if (phase == Phase.ROUND) sheets.getOrPut(id) { newSheet() }
        }

    fun remove(pid: String) {
        players.remove(pid) ?: return
        sheets.remove(pid)
        if (phase == Phase.ROUND && players.isEmpty()) { cancel("Усі вийшли — гру перервано."); return }
        if (phase == Phase.ROUND && allFinished()) reveal()
    }

    // ---------- settings ----------

    private fun idle() = phase == Phase.LOBBY || phase == Phase.OVER

    fun setRounds(n: Int): Boolean {
        if (!idle() || n !in ROUNDS) return false
        rounds = n; return true
    }

    fun setSeconds(n: Int): Boolean {
        if (!idle() || n !in SECONDS) return false
        seconds = n; return true
    }

    // ---------- flow ----------

    fun startGame(now: Long): Boolean {
        if (!idle() || players.isEmpty()) return false
        players.values.forEach { it.score = 0; it.words = 0 }
        round = 0
        notice = null
        nextRound(now)
        return true
    }

    private fun newSheet() = Sheet(headline?.words?.size ?: 0)

    private fun nextRound(now: Long) {
        val n = source()
        news = n
        headline = Headline.parse(n.title)
        sheets.clear(); firstBy.clear()
        for (id in players.keys) sheets[id] = newSheet()
        round++
        deadline = if (seconds > 0) now + seconds * 1000L else 0L
        phase = Phase.ROUND
    }

    private fun open(sheet: Sheet, i: Int): Boolean {
        val w = headline!!.words[i]
        return w.free || sheet.solved[i]
    }

    private fun finished(s: Sheet): Boolean = s.gaveUp || headline!!.words.indices.all { open(s, it) }

    private fun allFinished() = sheets.isNotEmpty() && players.keys.all { id -> sheets[id]?.let(::finished) ?: true }

    /** A player's guess: one or several words; every unopened word of the headline they match is opened. */
    fun guess(pid: String, text: String): Int {
        if (phase != Phase.ROUND) return 0
        val s = sheets[pid] ?: return 0
        val p = players[pid] ?: return 0
        if (finished(s)) return 0
        val h = headline!!
        var hits = 0
        var near = 0
        for (t in Headline.tokens(text).take(MAX_TOKENS)) {
            var hit = false
            for ((i, w) in h.words.withIndex()) {
                if (open(s, i) || !Headline.matches(t, w)) continue
                hit = true
                s.solved[i] = true
                var pts = POINTS_PER_LETTER * w.letters.size
                if (players.size > 1 && i !in firstBy) { pts += FIRST_BONUS; firstBy[i] = pid }
                firstBy.putIfAbsent(i, pid)   // solo: still remembered for the reveal
                p.score += pts; s.gain += pts; p.words++
                hits++
                s.claims.remove(i)
            }
            if (hit || h.words.any { Headline.norm(it.text) == Headline.norm(t) }) continue
            // not a word of the headline: is it a near miss of a word still closed?
            h.words.indices.filter { !open(s, it) }
                .mapNotNull { i -> Headline.near(t, h.words[i])?.let { i to it } }
                .minByOrNull { it.second }
                ?.let { (i, _) -> s.claims[i] = t.take(40); near++ }
        }
        s.lastGuess = text.trim().take(80)
        s.lastHits = hits
        s.lastNear = near
        if (allFinished()) reveal()
        return hits
    }

    /** Opens the next letter of word [i] for [pid] at [LETTER_COST]. The last letter opens the word for nothing. */
    fun hint(pid: String, i: Int): Boolean {
        if (phase != Phase.ROUND) return false
        val s = sheets[pid] ?: return false
        val p = players[pid] ?: return false
        val h = headline!!
        if (i !in h.words.indices || open(s, i) || s.gaveUp) return false
        p.score -= LETTER_COST; s.gain -= LETTER_COST
        s.shown[i]++
        if (s.shown[i] >= h.words[i].letters.size) { s.solved[i] = true; s.claims.remove(i) }
        if (allFinished()) reveal()
        return true
    }

    fun giveUp(pid: String): Boolean {
        if (phase != Phase.ROUND) return false
        val s = sheets[pid] ?: return false
        if (s.gaveUp) return false
        s.gaveUp = true
        if (allFinished()) reveal()
        return true
    }

    /** Host: show the answer now. */
    fun forceReveal(isHost: Boolean): Boolean {
        if (phase != Phase.ROUND || !isHost) return false
        reveal(); return true
    }

    private fun reveal() {
        phase = Phase.REVEAL
        deadline = 0L
    }

    fun tick(now: Long): Boolean {
        if (phase == Phase.ROUND && deadline > 0 && now >= deadline) { reveal(); return true }
        return false
    }

    /** Host, after the reveal: accept (or turn down) [pid]'s near miss of word [i]. Accepting scores the word's letters. */
    fun judge(isHost: Boolean, pid: String, i: Int, accept: Boolean): Boolean {
        if (phase != Phase.REVEAL || !isHost) return false
        val s = sheets[pid] ?: return false
        val p = players[pid] ?: return false
        if (i !in s.claims || i in s.accepted || i in s.rejected) return false
        if (accept) {
            val pts = POINTS_PER_LETTER * headline!!.words[i].letters.size
            s.accepted += i; s.solved[i] = true
            p.score += pts; s.gain += pts; p.words++
        } else s.rejected += i
        return true
    }

    /** Host, after the reveal: take back a decision on a claim. */
    fun unjudge(isHost: Boolean, pid: String, i: Int): Boolean {
        if (phase != Phase.REVEAL || !isHost) return false
        val s = sheets[pid] ?: return false
        val p = players[pid] ?: return false
        if (s.rejected.remove(i)) return true
        if (!s.accepted.remove(i)) return false
        val pts = POINTS_PER_LETTER * headline!!.words[i].letters.size
        s.solved[i] = false
        p.score -= pts; s.gain -= pts; p.words--
        return true
    }

    /** Host: REVEAL -> next round, or OVER after the last one. */
    fun next(isHost: Boolean, now: Long): Boolean {
        if (phase != Phase.REVEAL || !isHost) return false
        if (round >= rounds) {
            phase = Phase.OVER
            news = null; headline = null
            sheets.clear(); firstBy.clear()
        } else nextRound(now)
        return true
    }

    private fun cancel(msg: String) {
        phase = Phase.LOBBY
        news = null; headline = null; deadline = 0L
        sheets.clear(); firstBy.clear()
        notice = msg
    }

    fun abort() { if (phase != Phase.LOBBY) cancel("Ведучий перервав гру.") }

    fun newGame() {
        cancel("")
        notice = null
        round = 0
        players.values.forEach { it.score = 0; it.words = 0 }
    }

    // ---------- state for clients ----------

    fun stateJson(viewer: String?, isHost: Boolean, now: Long): JSONObject {
        val o = JSONObject()
        o.put("phase", phase.name).put("round", round).put("rounds", rounds).put("seconds", seconds)
        o.put("now", now).put("isHost", isHost)
        o.put("roundsList", JSONArray(ROUNDS)).put("secondsList", JSONArray(SECONDS))
        o.put("letterCost", LETTER_COST).put("perLetter", POINTS_PER_LETTER).put("firstBonus", FIRST_BONUS)
        notice?.takeIf { it.isNotEmpty() }?.let { o.put("notice", it) }
        if (deadline > 0) o.put("deadline", deadline)

        val h = headline
        val reveal = phase == Phase.REVEAL
        val mine = viewer?.let { sheets[it] }
        if (h != null && news != null) {
            o.put("img", news!!.img)
            o.put("total", h.guessable.size)
            o.put("words", JSONArray(h.words.mapIndexed { i, w ->
                val solved = mine?.solved?.get(i) == true
                val j = JSONObject().put("pre", w.pre).put("post", w.post)
                when {
                    w.free -> j.put("text", w.text).put("free", true)
                    reveal -> {
                        j.put("text", w.text).put("solved", solved)
                        firstBy[i]?.let { j.put("first", players[it]?.name ?: "") }
                    }
                    solved -> j.put("text", w.text).put("solved", true)
                    // only the letters this viewer has opened: never the word or its length
                    else -> j.put("shown", w.letters.take(mine?.shown?.get(i) ?: 1).joinToString(""))
                }
                j
            }))
        }

        o.put("players", JSONArray(players.values.sortedBy { it.joinOrder }.map { p ->
            val s = sheets[p.id]
            JSONObject().put("id", p.id).put("name", p.name).put("connected", p.connected)
                .put("score", p.score).put("wordsTotal", p.words)
                .apply {
                    if (s != null && h != null) {
                        put("solved", h.words.indices.count { !h.words[it].free && s.solved[it] })
                        put("finished", finished(s)).put("gaveUp", s.gaveUp)
                        put("gain", s.gain)
                    }
                }
        }))

        // near misses are only shown once the headline is public
        if (reveal && h != null) o.put("claims", JSONArray(players.values.sortedBy { it.joinOrder }.flatMap { p ->
            val s = sheets[p.id] ?: return@flatMap emptyList<JSONObject>()
            s.claims.map { (i, typed) ->
                JSONObject().put("pid", p.id).put("name", p.name).put("i", i).put("typed", typed).put("word", h.words[i].text)
                    .put("pts", POINTS_PER_LETTER * h.words[i].letters.size)
                    .put("state", if (i in s.accepted) "ok" else if (i in s.rejected) "no" else "open")
            }
        }))

        val me = viewer?.let { players[it] }
        if (me != null) {
            o.put("me", JSONObject().put("id", me.id).put("score", me.score).apply {
                if (mine != null) {
                    put("gain", mine.gain).put("gaveUp", mine.gaveUp).put("finished", finished(mine))
                    mine.lastGuess?.let { put("lastGuess", it).put("lastHits", mine.lastHits).put("lastNear", mine.lastNear) }
                    put("claims", mine.claims.size)
                }
            })
        }
        return o
    }

    companion object {
        const val DEFAULT_ROUNDS = 5
        const val DEFAULT_SECONDS = 120
        const val POINTS_PER_LETTER = 2
        const val LETTER_COST = 3
        const val FIRST_BONUS = 3
        const val MAX_TOKENS = 20
        val ROUNDS = listOf(3, 5, 7, 10)
        /** 0 — no time limit. */
        val SECONDS = listOf(60, 120, 180, 0)
    }
}
