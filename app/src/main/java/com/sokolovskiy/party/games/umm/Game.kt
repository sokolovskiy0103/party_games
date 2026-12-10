package com.sokolovskiy.party.games.umm

import com.sokolovskiy.party.games.speech.Deck
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** A topic card: what to talk about and the one word that is banned on it. */
data class Card(val topic: String, val ban: String)

/**
 * Pure game logic for «Не мекай!». Not thread-safe: the server guards it with a lock.
 *
 * Players take turns as the speaker. The speaker gets a public card — a topic and a banned word, sometimes a
 * challenge (how to talk) — and must talk on it for [speechSec] seconds without fillers («е-е-е», «ну», «типу»…),
 * the banned word, a long pause or breaking the challenge. Any listener may buzz: the clock stops and the other
 * listeners vote whether the slip was real (the speaker may also admit it).
 *
 * Scoring: a buzz that stands — the buzzer gets [CATCH_PTS] and the turn ends; a buzz voted down — the speaker gets
 * [FALSE_PTS], the buzzer can't buzz again this turn and the clock runs on; the speaker who lasts to the end gets
 * [SURVIVE_PTS]. The game ends when everybody has spoken [cycles] times.
 *
 * Flow: LOBBY -> PREP -> SPEECH <-> BUZZ -> RESULT -> PREP … -> OVER.
 */
class Game(
    private val cards: Deck<Card>,
    private val challenges: Deck<String>,
    private val random: Random = Random.Default,
) {
    enum class Phase { LOBBY, PREP, SPEECH, BUZZ, RESULT, OVER }

    class Player(val id: String, var name: String, val joinOrder: Int) {
        var connected = true
        var score = 0
        var spoke = 0
        /** Turns they talked through to the end. */
        var survived = 0
        /** Slips of others they caught. */
        var caught = 0
        /** Their buzzes that were voted down. */
        var missed = 0
    }

    val players = LinkedHashMap<String, Player>()
    var phase = Phase.LOBBY; private set
    var speechSec = DEFAULT_SPEECH; private set
    var cycles = 1; private set
    /** Host setting: some cards come with a challenge. */
    var withChallenges = true; private set
    var round = 0; private set
    var speaker: String? = null; private set
    var card: Card? = null; private set
    var challenge: String? = null; private set
    /** The speaker may swap the card once per turn, before the clock starts. */
    var swapped = false; private set
    /** SPEECH: when the clock runs out; BUZZ: when the vote closes. */
    var deadline = 0L; private set
    /** Speech time left while the clock is stopped (BUZZ). */
    var left = 0L; private set
    var buzzer: String? = null; private set
    /** Listeners who can't buzz again this turn (their buzz was voted down). */
    private val blocked = HashSet<String>()
    /** BUZZ: voter -> «it was a slip». Secret until the vote closes; everybody sees only who has voted. */
    private val votes = HashMap<String, Boolean>()
    /** The last closed vote of this turn, for everyone to see. */
    var last: Verdict? = null; private set
    /** RESULT: who caught the speaker (null — the speaker lasted). */
    var catcher: String? = null; private set
    var notice: String? = null; private set

    class Verdict(val buzzer: String, val yes: Int, val no: Int, val admitted: Boolean) {
        val stands get() = admitted || yes > no
    }

    private var nextOrder = 0
    private var lastSpeakerOrder = -1

    private val active get() = phase != Phase.LOBBY && phase != Phase.OVER

    // ---------- players ----------

    fun add(id: String, name: String): Player =
        players.getOrPut(id) { Player(id, name, nextOrder++) }.also { it.name = name }

    /** A buzzer or voter who leaves mid-vote is dealt with on the next [tick]. */
    fun remove(pid: String) {
        players.remove(pid) ?: return
        votes.remove(pid); blocked.remove(pid)
        if (!active) return
        if (players.size < MIN_PLAYERS) { cancel("Замало гравців — гру перервано."); return }
        if (pid == speaker) {
            notice = "Промовець вийшов — черга переходить далі."
            nextTurn()
        }
    }

    fun listeners(): List<String> = players.keys.filter { it != speaker }

    /** Who votes on the current buzz: the listeners other than the buzzer. */
    fun voters(): List<String> = listeners().filter { it != buzzer }

    // ---------- settings ----------

    fun setSpeech(sec: Int): Boolean {
        if (active || sec !in SPEECH_TIMES) return false
        speechSec = sec
        return true
    }

    fun setCycles(n: Int): Boolean {
        if (active || n !in CYCLES) return false
        cycles = n
        return true
    }

    fun setChallenges(v: Boolean): Boolean {
        if (active) return false
        withChallenges = v
        return true
    }

    // ---------- flow ----------

    fun canStart() = players.size >= MIN_PLAYERS

    fun startGame(): Boolean {
        if (active || !canStart()) return false
        players.values.forEach { it.score = 0; it.spoke = 0; it.survived = 0; it.caught = 0; it.missed = 0 }
        lastSpeakerOrder = -1
        notice = null
        nextTurn()
        return true
    }

    private fun nextTurn() {
        val todo = players.values.filter { it.spoke < cycles }.sortedBy { it.joinOrder }
        if (todo.isEmpty()) { finish(); return }
        val s = todo.firstOrNull { it.joinOrder > lastSpeakerOrder } ?: todo.first()
        lastSpeakerOrder = s.joinOrder
        speaker = s.id
        dealCard()
        swapped = false
        clearBuzz()
        blocked.clear()
        last = null
        catcher = null
        deadline = 0; left = 0
        round++
        phase = Phase.PREP
    }

    private fun dealCard() {
        card = cards.next(random)
        challenge = if (withChallenges && random.nextDouble() < CHALLENGE_SHARE) challenges.next(random) else null
    }

    private fun canDrive(pid: String?, isHost: Boolean) = isHost || (pid != null && pid == speaker)

    fun swapCard(pid: String?, isHost: Boolean): Boolean {
        if (phase != Phase.PREP || !canDrive(pid, isHost) || swapped) return false
        dealCard()
        swapped = true
        return true
    }

    /** Host: this speaker is away — their turn counts as done, without points. */
    fun skip(isHost: Boolean): Boolean {
        if (phase != Phase.PREP || !isHost) return false
        players[speaker]?.let { it.spoke++ }
        nextTurn()
        return true
    }

    fun beginSpeech(pid: String?, isHost: Boolean, now: Long): Boolean {
        if (phase != Phase.PREP || !canDrive(pid, isHost)) return false
        phase = Phase.SPEECH
        deadline = now + speechSec * 1000L
        return true
    }

    fun canBuzz(pid: String?) =
        phase == Phase.SPEECH && pid != null && pid in players && pid != speaker && pid !in blocked

    /** A listener heard a slip: the clock stops and the vote opens. */
    fun buzz(pid: String?, now: Long): Boolean {
        if (!canBuzz(pid) || now >= deadline) return false
        buzzer = pid
        left = deadline - now
        votes.clear()
        phase = Phase.BUZZ
        deadline = now + VOTE_MS
        if (onlineVoters().isEmpty()) settle(now)
        return true
    }

    private fun onlineVoters() = voters().filter { players[it]?.connected == true }

    fun vote(pid: String?, slip: Boolean, now: Long): Boolean {
        if (phase != Phase.BUZZ || pid == null || pid !in voters()) return false
        votes[pid] = slip
        checkVotes(now)
        return true
    }

    fun hasVoted(pid: String) = pid in votes

    /** The speaker owns up: the buzz stands at once. */
    fun admit(pid: String?, now: Long): Boolean {
        if (phase != Phase.BUZZ || pid == null || pid != speaker) return false
        settle(now, admitted = true)
        return true
    }

    /** Every online voter has voted. */
    private fun checkVotes(now: Long): Boolean {
        if (phase != Phase.BUZZ || !onlineVoters().all { it in votes }) return false
        settle(now)
        return true
    }

    private fun settle(now: Long, admitted: Boolean = false) {
        val b = buzzer ?: return
        val v = Verdict(b, votes.values.count { it }, votes.values.count { !it }, admitted)
        last = v
        if (v.stands) {
            players[b]?.let { it.score += CATCH_PTS; it.caught++ }
            catcher = b
            endTurn()
        } else {
            players[speaker]?.let { it.score += FALSE_PTS }
            players[b]?.let { it.missed++ }
            blocked += b
            resume(now)
        }
    }

    /** Back to the speech with the time that was left. */
    private fun resume(now: Long) {
        clearBuzz()
        phase = Phase.SPEECH
        deadline = now + left
        left = 0
    }

    private fun clearBuzz() {
        buzzer = null
        votes.clear()
    }

    private fun endTurn() {
        clearBuzz()
        players[speaker]?.let { it.spoke++ }
        phase = Phase.RESULT
        deadline = 0; left = 0
    }

    fun tick(now: Long): Boolean {
        if (phase == Phase.SPEECH && now >= deadline) {
            catcher = null
            players[speaker]?.let { it.score += SURVIVE_PTS; it.survived++ }
            endTurn()
            return true
        }
        if (phase == Phase.BUZZ && buzzer.let { it == null || it !in players }) { resume(now); return true }
        if (phase == Phase.BUZZ && now >= deadline) { settle(now); return true }
        return checkVotes(now)
    }

    /** RESULT -> next speaker (or OVER). */
    fun next(pid: String?, isHost: Boolean): Boolean {
        if (phase != Phase.RESULT || !canDrive(pid, isHost)) return false
        notice = null
        nextTurn()
        return true
    }

    private fun finish() {
        phase = Phase.OVER
        clearTurn()
    }

    private fun clearTurn() {
        speaker = null; card = null; challenge = null
        clearBuzz(); blocked.clear(); last = null; catcher = null
        deadline = 0; left = 0
    }

    private fun cancel(msg: String) {
        phase = Phase.LOBBY
        clearTurn()
        notice = msg
    }

    fun abort() {
        if (phase != Phase.LOBBY) cancel("Ведучий перервав гру.")
    }

    fun newGame() {
        cancel("")
        notice = null
        players.values.forEach { it.score = 0; it.spoke = 0; it.survived = 0; it.caught = 0; it.missed = 0 }
        cards.reset(); challenges.reset()
    }

    // ---------- state for clients ----------

    fun stateJson(viewer: String?, isHost: Boolean, now: Long): JSONObject {
        val o = JSONObject()
        o.put("phase", phase.name)
        o.put("round", round)
        o.put("now", now)
        o.put("isHost", isHost)
        o.put("minPlayers", MIN_PLAYERS)
        o.put("speechSec", speechSec)
        o.put("speechTimes", JSONArray(SPEECH_TIMES))
        o.put("cycles", cycles)
        o.put("cyclesList", JSONArray(CYCLES))
        o.put("challenges", withChallenges)
        notice?.takeIf { it.isNotEmpty() }?.let { o.put("notice", it) }
        o.put("speaker", speaker ?: JSONObject.NULL)
        card?.let { o.put("topic", it.topic).put("ban", it.ban) }
        challenge?.let { o.put("challenge", it) }
        o.put("swapped", swapped)
        o.put("total", speechSec * 1000L)
        when (phase) {
            Phase.SPEECH -> o.put("deadline", deadline)
            Phase.BUZZ -> o.put("left", left).put("voteDeadline", deadline).put("voteTotal", VOTE_MS)
            else -> {}
        }
        buzzer?.let { o.put("buzzer", it) }
        if (phase == Phase.BUZZ) o.put("voted", JSONArray(voters().filter { it in votes }))
        last?.let {
            o.put("last", JSONObject().put("buzzer", it.buzzer).put("yes", it.yes).put("no", it.no)
                .put("admitted", it.admitted).put("stands", it.stands))
        }
        if (phase == Phase.RESULT) o.put("catcher", catcher ?: JSONObject.NULL)
        o.put("turnsDone", players.values.sumOf { minOf(it.spoke, cycles) })
        o.put("turnsTotal", players.size * cycles)
        o.put("players", JSONArray(players.values.sortedBy { it.joinOrder }.map { p ->
            JSONObject()
                .put("id", p.id).put("name", p.name).put("connected", p.connected)
                .put("score", p.score).put("spoke", p.spoke)
                .put("survived", p.survived).put("caught", p.caught).put("missed", p.missed)
        }))
        val me = viewer?.let { players[it] }
        if (me != null) {
            o.put("me", JSONObject().put("id", me.id).put("name", me.name)
                .put("canBuzz", canBuzz(me.id))
                .put("blocked", me.id in blocked)
                .apply { votes[me.id]?.let { put("vote", it) } })
        }
        return o
    }

    companion object {
        const val MIN_PLAYERS = 3
        const val CATCH_PTS = 1
        const val FALSE_PTS = 1
        const val SURVIVE_PTS = 2
        const val VOTE_MS = 10_000L
        const val DEFAULT_SPEECH = 45
        val SPEECH_TIMES = listOf(30, 45, 60)
        val CYCLES = listOf(1, 2, 3)
        const val CHALLENGE_SHARE = 0.4
    }
}
