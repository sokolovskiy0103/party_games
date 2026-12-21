package com.sokolovskiy.party.games.abbr

import org.junit.Assert.assertArrayEquals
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

    private val root by lazy { listOf("src/main/assets", "app/src/main/assets", "../app/src/main/assets").map { File(it) }.first { it.exists() } }
    private val vocab by lazy { Vocab.fromText(File(root, "data/abbr-vocab.txt").readText()) }

    private fun score(g: Game, id: String) = g.players[id]!!.score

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
    }

    @Test fun typosAndEndingsCountInLongerWords() {
        val h = Headline.parse("Мем'ятний ґрунт Лондоні на зірки")
        assertTrue(Headline.matches("мемятний", h.words[0]))
        assertTrue(Headline.matches("ГРУНТ", h.words[1]))
        assertTrue(Headline.matches("лондони", h.words[2]))
        assertTrue(Headline.matches("лондон", h.words[2]))
        assertTrue(Headline.matches("зірка", h.words[4]))
        assertFalse(Headline.matches("па", h.words[3]))          // short words must be exact
        assertFalse(Headline.matches("пондоні", h.words[2]))     // the first letter is given, so it must be right
        assertFalse(Headline.matches("лндн", h.words[2]))
    }

    @Test fun alignKeepsOrderAndSkipsWrongWords() {
        val h = Headline.parse(title)
        val got = Game.align(Headline.tokens("Тейлор Свіфт співала українською Щедрика в Лондоні"), h)
        assertArrayEquals(booleanArrayOf(true, true, false, true, true, false, true), got)
        // the same word typed in the wrong place doesn't count twice
        val twice = Game.align(Headline.tokens("Лондоні Тейлор"), h)
        assertEquals(1, twice.count { it })
    }

    @Test fun scoresAtRevealWithFullBonus() {
        val (g, ids) = game(2)
        assertTrue(g.startGame(0))
        assertTrue(g.answer(ids[0], "Тейлор Свіфт заспівала українською: Щедрик у Лондоні"))
        assertEquals(0, score(g, ids[0]))   // nothing until the reveal
        assertEquals(Game.Phase.ROUND, g.phase)
        assertTrue(g.answer(ids[1], "Тейлор Свифт співала"))
        assertEquals(Game.Phase.REVEAL, g.phase)
        val letters = listOf("Тейлор", "Свіфт", "заспівала", "українською", "Щедрик", "Лондоні").sumOf { it.length }
        assertEquals(letters * 2 + Game.FULL_BONUS, score(g, ids[0]))
        assertEquals((6 + 5) * 2, score(g, ids[1]))
    }

    @Test fun hintOpensTheWholeWordForAPrice() {
        val (g, ids) = game(1)
        g.startGame(0)
        assertTrue(g.hint(ids[0], 0))
        assertFalse(g.hint(ids[0], 0))
        assertFalse(g.hint(ids[0], 5))   // a free word
        assertEquals(-Game.HINT_COST, score(g, ids[0]))
        val w0 = g.stateJson(ids[0], false, 0).getJSONArray("words").getJSONObject(0)
        assertEquals("Тейлор", w0.getString("text"))
        g.answer(ids[0], "Тейлор Свіфт заспівала українською Щедрик у Лондоні")
        // the hinted word scores nothing and there's no full bonus
        val rest = listOf("Свіфт", "заспівала", "українською", "Щедрик", "Лондоні").sumOf { it.length }
        assertEquals(rest * 2 - Game.HINT_COST, score(g, ids[0]))
        assertEquals(rest * 2 - Game.HINT_COST, g.stateJson(ids[0], false, 0).getJSONObject("me").getInt("gain"))
    }

    @Test fun nothingLeaksBeforeTheReveal() {
        val (g, ids) = game(2)
        g.startGame(0)
        g.hint(ids[0], 1)
        g.answer(ids[0], "Тейлор Свіфт")
        val other = g.stateJson(ids[1], false, 0).toString()
        val host = g.stateJson(null, true, 0).toString()
        for (s in listOf(other, host)) for (w in listOf("Тейлор", "Свіфт", "заспівала", "Лондоні", "ейлор")) assertFalse(w, s.contains(w))
        val mine = g.stateJson(ids[0], false, 0).toString()
        assertTrue(mine.contains("Свіфт"))   // own hint and own answer
        assertFalse(mine.contains("заспівала"))
        assertFalse(mine.contains("hit"))
    }

    @Test fun answersArePublicAfterTheReveal() {
        val (g, ids) = game(2)
        g.startGame(0)
        g.answer(ids[0], "Тейлор щось там")
        g.giveUp(ids[1])
        assertEquals(Game.Phase.REVEAL, g.phase)
        val s = g.stateJson(ids[1], false, 0)
        assertTrue(s.toString().contains("Лондоні"))
        assertEquals("Тейлор щось там", s.getJSONArray("players").getJSONObject(0).getString("answer"))
    }

    @Test fun roundEndsOnTimeAndGameAfterRounds() {
        val (g, ids) = game(1)
        g.setRounds(3)
        g.startGame(1000)
        assertFalse(g.tick(1000 + 119_000))
        assertTrue(g.tick(1000 + 120_000))
        assertEquals(Game.Phase.REVEAL, g.phase)
        repeat(2) { g.next(true, 0); g.forceReveal(true) }
        g.next(true, 0)
        assertEquals(Game.Phase.OVER, g.phase)
        assertFalse(g.answer(ids[0], "x"))
        assertTrue(g.startGame(0))
    }

    @Test fun feedParsingNeedsImageAndFiltersGrimAndRare() {
        val xml = """<rss><channel>
            <item><title><![CDATA[Співачка показала нову сукню на прем'єрі фільму]]></title><enclosure url="http://img.example/a.jpg" type="image/jpeg"/></item>
            <item><title>Вчені знайшли нову планету біля далекої зірки</title><description>&lt;img src="https://img.example/b.jpg"&gt;</description></item>
            <item><title>Без картинки новина про котика та собачку разом</title></item>
            <item><title>Ракетний удар по місту: що відомо зараз</title><enclosure url="https://img.example/c.jpg"/></item>
        </channel></rss>"""
        val items = Feed.parse(xml)
        assertEquals(3, items.size)
        assertEquals("https://img.example/a.jpg", items[0].img)
        assertEquals("https://img.example/b.jpg", items[1].img)
        val ok = items.filter { Feed.playable(it.title, vocab) }.map { it.title }
        assertEquals(listOf("Співачка показала нову сукню на прем'єрі фільму", "Вчені знайшли нову планету біля далекої зірки"), ok)
        assertFalse(Feed.playable("Кіт спить"))   // too short
        assertFalse(Feed.playable("Учёные нашли новую планету рядом с далёкой звездой"))   // Russian
        assertFalse(Feed.playable("Ученые нашли новую планету и сделали это снова"))
        assertFalse(Feed.playable("Обертілліах: змішана естафета принесла Україні першу нагороду", vocab))   // a rare word
    }

    @Test fun dailyFillerIsSkippedAndTemplatesCollapse() {
        for (t in listOf(
            "Яке церковне свято в Україні 20 грудня",
            "Іменини 27 грудня: хто святкує День ангела та найкращі привітання",
            "Гороскоп на завтра: Скорпіонам сумніви, Стрільцям відпочинок",
            "Три знаки Зодіаку пройдуть останнє випробування Всесвіту перед Новим роком",
            "Погода на вихідні: синоптики попередили про сильний мороз",
            "Що приготувати 31 грудня: прості страви для святкового столу",
        )) assertFalse(t, Feed.playable(t))
        assertTrue(Feed.playable("Знайшли старовинну мапу зниклого міста в горах"))   // «таро» inside a word is fine
        assertEquals(Feed.shape("Яке свято 20 грудня: традиції та прикмети"), Feed.shape("Яке свято 27 грудня: традиції та прикмети"))
    }

    @Test fun bundledBankIsPlayableAndHasImages() {
        val f = File(root, "data/abbr-news.json")
        val bank = NewsBank.fromJson(f.readText())
        val arr = org.json.JSONArray(f.readText())
        assertEquals("every bundled story passes the filters", arr.length(), bank.size)
        assertTrue(bank.size >= 15)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            assertTrue(o.getString("title"), Feed.playable(o.getString("title"), vocab))
            val file = File(root, "web/" + o.getString("img"))
            assertTrue(o.getString("img"), file.exists() && file.length() < 180_000)
        }
    }
}
