package com.sokolovskiy.party.games.abbr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GameTest {

    private val title = "Тейлор Свіфт заспівала українською: «Щедрик» у Лондоні"
    private fun game(n: Int = 2, t: String = title): Pair<Game, List<String>> {
        val g = Game({ News(t, "games/abbr/img/x.webp") })
        val ids = (1..n).map { "p$it".also { id -> g.add(id, "P$it") } }
        return g to ids
    }

    @Test fun parsesWordsAndPunctuation() {
        val h = Headline.parse(title)
        assertEquals(listOf("Тейлор", "Свіфт", "заспівала", "українською", "Щедрик", "у", "Лондоні"), h.words.map { it.text })
        assertEquals(": «", h.words[3].post)
        assertEquals("» ", h.words[4].post)
        assertTrue(h.words[5].free)
        assertEquals(6, h.guessable.size)
        val hy = Headline.parse("Онлайн-шоу зібрало 2 млн глядачів!")
        assertEquals(listOf("Онлайн", "шоу", "зібрало", "2", "млн", "глядачів"), hy.words.map { it.text })
        assertEquals("-", hy.words[0].post)
        assertTrue(hy.words[3].free)
        assertEquals("!", hy.words.last().post)
        assertEquals("Д'Артаньян", Headline.parse("«Д'Артаньян» повертається").words[0].text)
    }

    @Test fun matchingIgnoresCaseAndApostrophesButNotForm() {
        val h = Headline.parse("Мем'ятний ґрунт Лондоні")
        assertTrue(Headline.matches("мемятний", h.words[0]))
        assertTrue(Headline.matches("ГРУНТ", h.words[1]))
        assertFalse(Headline.matches("лондони", h.words[2]))
        assertEquals(1, Headline.near("лондони", h.words[2]))
        assertEquals(1, Headline.near("лондон", h.words[2]))
        assertEquals(null, Headline.near("париж", h.words[2]))
        assertEquals(null, Headline.near("Лондоні", h.words[2]))
    }

    @Test fun nearMissesAreClaimsTheHostCanAccept() {
        val (g, ids) = game(2)
        g.startGame(0)
        assertEquals(0, g.guess(ids[0], "Лондони"))
        val me = g.stateJson(ids[0], false, 0)
        assertEquals(1, me.getJSONObject("me").getInt("lastNear"))
        assertFalse("claims stay hidden during the round", me.has("claims"))
        assertFalse(g.judge(true, ids[0], 6, true))   // not before the reveal
        g.forceReveal(true)
        val claims = g.stateJson(ids[1], false, 0).getJSONArray("claims")
        assertEquals(1, claims.length())
        assertEquals("Лондоні", claims.getJSONObject(0).getString("word"))
        assertFalse(g.judge(false, ids[0], 6, true))  // host only
        assertTrue(g.judge(true, ids[0], 6, true))
        assertEquals(14, g.players[ids[0]]!!.score)
        assertFalse(g.judge(true, ids[0], 6, true))
        assertTrue(g.unjudge(true, ids[0], 6))
        assertEquals(0, g.players[ids[0]]!!.score)
        assertTrue(g.judge(true, ids[0], 6, false))
        assertEquals(0, g.players[ids[0]]!!.score)
    }

    @Test fun exactGuessDropsTheClaim() {
        val (g, ids) = game(1)
        g.startGame(0)
        g.guess(ids[0], "Лондони")
        g.guess(ids[0], "Лондоні")
        g.forceReveal(true)
        assertEquals(0, g.stateJson(ids[0], false, 0).getJSONArray("claims").length())
    }

    @Test fun soloGame() {
        val (g, ids) = game(1)
        assertTrue(g.startGame(0))
        assertEquals(2, g.guess(ids[0], "тейлор СВІФТ"))
        assertEquals(Game.Phase.ROUND, g.phase)
    }

    @Test fun scoresPerLetterWithFirstBonus() {
        val (g, ids) = game(2)
        g.startGame(0)
        assertEquals(1, g.guess(ids[0], "Тейлор"))
        assertEquals(6 * 2 + 3, g.players[ids[0]]!!.score)
        assertEquals(1, g.guess(ids[1], "тейлор"))
        assertEquals(6 * 2, g.players[ids[1]]!!.score)
        assertEquals(0, g.guess(ids[0], "тейлор"))   // already open
        assertEquals(0, g.guess(ids[0], "кіт"))
    }

    @Test fun hintsCostAndLastLetterScoresNothing() {
        val (g, ids) = game(1, "Кіт їде на самокаті вулицями Києва")
        g.startGame(0)
        assertTrue(g.hint(ids[0], 0))
        assertEquals(-3, g.players[ids[0]]!!.score)
        val w0 = g.stateJson(ids[0], false, 0).getJSONArray("words").getJSONObject(0)
        assertEquals("Кі", w0.getString("shown"))
        assertTrue(g.hint(ids[0], 0))   // "Кіт" fully opened
        assertFalse(g.hint(ids[0], 0))
        assertEquals(-6, g.players[ids[0]]!!.score)
        assertEquals(0, g.guess(ids[0], "кіт"))
    }

    @Test fun hiddenWordsNeverLeak() {
        val (g, ids) = game(2)
        g.startGame(0)
        g.guess(ids[0], "Свіфт")
        val other = g.stateJson(ids[1], false, 0).toString()
        val host = g.stateJson(null, true, 0).toString()
        for (s in listOf(other, host)) for (w in listOf("Тейлор", "Свіфт", "заспівала", "Лондоні")) assertFalse(w, s.contains(w))
        val mine = g.stateJson(ids[0], false, 0).toString()
        assertTrue(mine.contains("Свіфт"))
        assertFalse(mine.contains("Тейлор"))
        assertFalse(mine.contains(title))
    }

    @Test fun roundEndsWhenAllFinishedOrTimeUp() {
        val (g, ids) = game(2)
        g.startGame(0)
        g.guess(ids[0], "Тейлор Свіфт заспівала українською Щедрик Лондоні")
        assertEquals(Game.Phase.ROUND, g.phase)
        g.giveUp(ids[1])
        assertEquals(Game.Phase.REVEAL, g.phase)
        assertTrue(g.stateJson(ids[1], false, 0).toString().contains("Лондоні"))
        assertTrue(g.next(true, 1000))
        assertEquals(Game.Phase.ROUND, g.phase)
        assertFalse(g.tick(1000 + 119_000))
        assertTrue(g.tick(1000 + 120_000))
        assertEquals(Game.Phase.REVEAL, g.phase)
    }

    @Test fun gameOverAfterRounds() {
        val (g, ids) = game(1)
        g.setRounds(3)
        g.startGame(0)
        repeat(3) { g.forceReveal(true); g.next(true, 0) }
        assertEquals(Game.Phase.OVER, g.phase)
        g.guess(ids[0], "x")
        assertTrue(g.startGame(0))
    }

    @Test fun feedParsingNeedsImageAndFiltersGrim() {
        val xml = """<rss><channel>
            <item><title><![CDATA[Тейлор Свіфт показала нову сукню на прем'єрі фільму]]></title><enclosure url="http://img.example/a.jpg" type="image/jpeg"/></item>
            <item><title>Вчені знайшли нову планету біля далекої зірки</title><description>&lt;img src="https://img.example/b.jpg"&gt;</description></item>
            <item><title>Без картинки новина про котика та собачку разом</title></item>
            <item><title>Ракетний удар по місту: що відомо зараз</title><enclosure url="https://img.example/c.jpg"/></item>
        </channel></rss>"""
        val items = Feed.parse(xml)
        assertEquals(3, items.size)
        assertEquals("https://img.example/a.jpg", items[0].img)
        assertEquals("https://img.example/b.jpg", items[1].img)
        val ok = items.filter { Feed.playable(it.title) }.map { it.title }
        assertEquals(listOf("Тейлор Свіфт показала нову сукню на прем'єрі фільму", "Вчені знайшли нову планету біля далекої зірки"), ok)
        assertFalse(Feed.playable("Кіт спить"))   // too short
        assertFalse(Feed.playable("Учёные нашли новую планету рядом с далёкой звездой"))   // Russian
        assertFalse(Feed.playable("Ученые нашли новую планету и сделали это снова"))
    }

    @Test fun bundledBankIsPlayableAndHasImages() {
        val root = listOf("src/main/assets", "app/src/main/assets", "../app/src/main/assets").map { File(it) }.first { it.exists() }
        val f = File(root, "data/abbr-news.json")
        val bank = NewsBank.fromJson(f.readText())
        assertTrue(bank.size >= 20)
        val arr = org.json.JSONArray(f.readText())
        for (i in 0 until arr.length()) {
            val img = arr.getJSONObject(i).getString("img")
            val file = File(root, "web/$img")
            assertTrue(img, file.exists() && file.length() < 180_000)
        }
    }
}
