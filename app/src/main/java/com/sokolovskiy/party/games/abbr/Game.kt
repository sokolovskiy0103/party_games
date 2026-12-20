package com.sokolovskiy.party.games.abbr

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure game logic for «Абревіатури». Not thread-safe: the server guards it with a lock.
 *
 * Every round everybody gets the same news picture and its headline as first letters only («К — г с Р: 5 н р…»).
 * Each player writes the whole headline as one answer and may change it until the round ends; nobody learns
 * anything about it before the reveal. A player stuck on a word may open it whole for [HINT_COST] points
 * (the score may go below zero); an opened word scores nothing.
 *
 * At the reveal the answer is lined up with the headline word by word, in order ([align]); every word it gets right
 * scores [POINTS_PER_LETTER] per letter — typos and other endings count ([Headline.matches]). Getting every word
 * without hints adds [FULL_BONUS]. The round ends when everybody has answered or given up, when time runs out, or when
 * the host reveals it. After [rounds] rounds the highest score wins. Works for a single player too.
 *
 * Flow: LOBBY -> ROUND -> REVEAL -> ROUND … -> OVER.
 */
class Game(private val source: () -> News) {
    enum class Phase { LOBBY, ROUND, REVEAL, OVER }

    class Player(val id: String, var name: String, val joinOrder: Int) {
        var connected = false
        var score = 0
        /** Words guessed over the game. */
        var words = 0
        /** Headlines guessed in full. */
        var full = 0
    }

    /** One player's round: the words they opened with hints, their answer, and (after the reveal) what it scored. */
    private class Sheet(n: Int) {
        val opened = BooleanArray(n)
        var answer: String? = null
        var gaveUp = false
        var hintCost = 0
        val matched = BooleanArray(n)
        var gain = 0
        var full = false
        val finished get() = answer != null || gaveUp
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
        players.values.forEach { it.score = 0; it.words = 0; it.full = 0 }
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
        sheets.clear()
        for (id in players.keys) sheets[id] = newSheet()
        round++
        deadline = if (seconds > 0) now + seconds * 1000L else 0L
        phase = Phase.ROUND
    }

    private fun allFinished() = sheets.isNotEmpty() && players.keys.all { id -> sheets[id]?.finished ?: true }

    /** A player's answer: the whole headline as they think it goes. Can be changed until the reveal. */
    fun answer(pid: String, text: String): Boolean {
        if (phase != Phase.ROUND) return false
        val s = sheets[pid] ?: return false
        val t = text.trim().replace(Regex("\\s+"), " ").take(MAX_ANSWER)
        if (t.isEmpty()) return false
        s.answer = t
        s.gaveUp = false
        if (allFinished()) reveal()
        return true
    }

    /** Opens word [i] whole for [pid] at [HINT_COST]; it then scores nothing. */
    fun hint(pid: String, i: Int): Boolean {
        if (phase != Phase.ROUND) return false
        val s = sheets[pid] ?: return false
        val p = players[pid] ?: return false
        val h = headline!!
        if (i !in h.words.indices || h.words[i].free || s.opened[i]) return false
        s.opened[i] = true
        s.hintCost += HINT_COST
        p.score -= HINT_COST
        return true
    }

    fun giveUp(pid: String): Boolean {
        if (phase != Phase.ROUND) return false
        val s = sheets[pid] ?: return false
        if (s.finished) return false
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
        val h = headline!!
        for ((pid, s) in sheets) {
            val p = players[pid] ?: continue
            val got = s.answer?.let { align(Headline.tokens(it), h) } ?: BooleanArray(h.words.size)
            var gain = 0
            var all = true
            for ((i, w) in h.words.withIndex()) {
                if (w.free) continue
                if (s.opened[i] || !got[i]) { all = false; continue }
                s.matched[i] = true
                gain += POINTS_PER_LETTER * w.letters.size
                p.words++
            }
            if (all && s.answer != null) { gain += FULL_BONUS; s.full = true; p.full++ }
            p.score += gain
            s.gain = gain - s.hintCost
        }
        phase = Phase.REVEAL
        deadline = 0L
    }

    fun tick(now: Long): Boolean {
        if (phase == Phase.ROUND && deadline > 0 && now >= deadline) { reveal(); return true }
        return false
    }

    /** Host: REVEAL -> next round, or OVER after the last one. */
    fun next(isHost: Boolean, now: Long): Boolean {
        if (phase != Phase.REVEAL || !isHost) return false
        if (round >= rounds) {
            phase = Phase.OVER
            news = null; headline = null
            sheets.clear()
        } else nextRound(now)
        return true
    }

    private fun cancel(msg: String) {
        phase = Phase.LOBBY
        news = null; headline = null; deadline = 0L
        sheets.clear()
        notice = msg
    }

    fun abort() { if (phase != Phase.LOBBY) cancel("Ведучий перервав гру.") }

    fun newGame() {
        cancel("")
        notice = null
        round = 0
        players.values.forEach { it.score = 0; it.words = 0; it.full = 0 }
    }

    // ---------- state for clients ----------

    fun stateJson(viewer: String?, isHost: Boolean, now: Long): JSONObject {
        val o = JSONObject()
        o.put("phase", phase.name).put("round", round).put("rounds", rounds).put("seconds", seconds)
        o.put("now", now).put("isHost", isHost)
        o.put("roundsList", JSONArray(ROUNDS)).put("secondsList", JSONArray(SECONDS))
        o.put("hintCost", HINT_COST).put("perLetter", POINTS_PER_LETTER).put("fullBonus", FULL_BONUS)
        notice?.takeIf { it.isNotEmpty() }?.let { o.put("notice", it) }
        if (deadline > 0) o.put("deadline", deadline)

        val h = headline
        val reveal = phase == Phase.REVEAL
        val mine = viewer?.let { sheets[it] }
        if (h != null && news != null) {
            o.put("img", news!!.img)
            o.put("total", h.guessable.size)
            o.put("words", JSONArray(h.words.mapIndexed { i, w ->
                val opened = mine?.opened?.get(i) == true
                val j = JSONObject().put("pre", w.pre).put("post", w.post).put("first", w.letters.first())
                when {
                    w.free -> j.put("text", w.text).put("free", true)
                    reveal -> j.put("text", w.text).put("hit", mine?.matched?.get(i) == true).put("opened", opened)
                    // only words this viewer opened with a hint: the rest stay a first letter, length unknown
                    opened -> j.put("text", w.text).put("opened", true)
                }
                j
            }))
        }

        o.put("players", JSONArray(players.values.sortedBy { it.joinOrder }.map { p ->
            val s = sheets[p.id]
            JSONObject().put("id", p.id).put("name", p.name).put("connected", p.connected)
                .put("score", p.score).put("wordsTotal", p.words).put("fullTotal", p.full)
                .apply {
                    if (s != null) {
                        put("answered", s.answer != null).put("gaveUp", s.gaveUp)
                        // everybody's answer is public once the headline is
                        if (reveal) {
                            put("gain", s.gain).put("full", s.full)
                            s.answer?.let { put("answer", it) }
                            put("hits", s.matched.count { it })
                        }
                    }
                }
        }))

        val me = viewer?.let { players[it] }
        if (me != null) {
            o.put("me", JSONObject().put("id", me.id).put("score", me.score).apply {
                if (mine != null) {
                    put("gaveUp", mine.gaveUp).put("hints", mine.opened.count { it })
                    mine.answer?.let { put("answer", it) }
                    if (reveal) put("gain", mine.gain).put("full", mine.full)
                }
            })
        }
        return o
    }

    companion object {
        const val DEFAULT_ROUNDS = 5
        const val DEFAULT_SECONDS = 120
        const val POINTS_PER_LETTER = 2
        const val HINT_COST = 5
        const val FULL_BONUS = 10
        const val MAX_ANSWER = 300

        val ROUNDS = listOf(3, 5, 7, 10)
        /** 0 — no time limit. */
        val SECONDS = listOf(60, 120, 180, 0)

        /**
         * Which words of the headline an answer gets, keeping the order: the longest run of typed words that match
         * headline words in sequence (a missing, extra or wrong word doesn't shift the rest).
         */
        fun align(tokens: List<String>, h: Headline): BooleanArray {
            val w = h.words
            val n = tokens.size
            val m = w.size
            val best = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
                best[i][j] = maxOf(best[i + 1][j], best[i][j + 1],
                    if (Headline.matches(tokens[i], w[j])) 1 + best[i + 1][j + 1] else 0)
            }
            val got = BooleanArray(m)
            var i = 0; var j = 0
            while (i < n && j < m) {
                if (Headline.matches(tokens[i], w[j]) && best[i][j] == 1 + best[i + 1][j + 1]) { got[j] = true; i++; j++ }
                else if (best[i][j] == best[i + 1][j]) i++
                else j++
            }
            return got
        }
    }
}
