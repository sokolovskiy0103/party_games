package com.sokolovskiy.party.games.abbr

import java.net.HttpURLConnection
import java.net.URL

/**
 * Fresh news straight from the internet: the host's phone reads a few RSS feeds of light sections (celebrities,
 * science, tech, curiosities), keeps the stories that have a picture and a headline of a playable length, and drops
 * the ones about war and death — this is a party game. Players' browsers load the pictures from the news site.
 *
 * Plain JVM code (no Android), so the desktop dev build fetches the same way.
 */
object Feed {
    val FEEDS = listOf(
        "https://tsn.ua/rss/glamur.rss",
        "https://tsn.ua/rss/full.rss",
        "https://www.ukrinform.ua/rss/block-lastnews",
        "https://rss.unian.net/site/news_ukr.rss",
    )

    /** Feed sections that are never light reading. */
    private val SKIP_CATEGORIES = setOf(
        "події", "політика", "війна", "зброя", "економіка", "регіони", "київ", "киев", "суспільство", "кримінал",
        "фронт", "оборона", "уряд", "бізнес", "енергетика",
        // УНІАН names its sections in Russian
        "война", "оружие", "политика", "финансы", "экономика", "украина", "мир", "происшествия", "криминал",
    )

    /** Stems of words that mark a story as grim; such headlines are left out. */
    /**
     * Daily filler the feeds repeat every day with a new date: holidays, name days, horoscopes, greetings, weather,
     * exchange rates. Matched against the lowercased headline.
     */
    private val ROUTINE = listOf(
        "яке свято", "яке сьогодні свято", "церковне свято", "церковні свята", "свято сьогодні", "свята сьогодні",
        "іменини", "день ангела", "гороскоп", "зодіак", "таро", "астролог", "нумеролог", "місячний календар",
        "народний календар", "прикмети", "що не можна робити", "що можна і не можна", "привітання", "листівк",
        "вірші", "погода", "прогноз погоди", "синоптик", "курс долар", "курс валют", "курс євро", "графік відключень",
        "графіки відключень", "ціни на", "сонник", "магнітна буря", "магнітні бурі",
    )
    /** [ROUTINE] phrases from the start of a word: «таро» but not «старовинний». */
    private val routineRe by lazy { Regex("(?<![\\p{L}'])(?:" + ROUTINE.joinToString("|") { Regex.escape(it) } + ")") }
    private val MONTHS = listOf("січня", "лютого", "березня", "квітня", "травня", "червня", "липня", "серпня", "вересня",
        "жовтня", "листопада", "грудня")
    /** «20 грудня», «1-го січня»: a headline tied to a date is almost always daily filler. */
    private val DATE = Regex("\\d{1,2}(?:-?го)?\\s+(?:${MONTHS.joinToString("|")})", RegexOption.IGNORE_CASE)

    /** The headline's template: its words without numbers and month names, so «Яке свято 20 грудня» and «… 27 грудня» are the same story. */
    fun shape(title: String): String = Headline.parse(title).words.map { Headline.norm(it.text) }
        .filter { w -> w.none { it.isDigit() } && w !in MONTHS }.joinToString(" ")

    /** Daily filler (see [ROUTINE]). */
    fun routine(title: String): Boolean {
        val t = title.lowercase().replace('’', '\'').replace('ʼ', '\'')
        return DATE.containsMatchIn(t) || routineRe.containsMatchIn(t)
    }

    private val GRIM = listOf(
        "війн", "воєн", "фронт", "обстріл", "ракет", "дрон", "шахед", "атак", "удар", "вибух", "загин", "загибл", "помер",
        "смерт", "вбив", "убив", "вбит", "жертв", "поранен", "окупант", "окупац", "зсу", "всу", "рф", "росі", "путін",
        "кремл", "мобіліз", "ппо", "бпла", "полон", "тцк", "трц", "теракт", "збройн", "зброя", "зброї", "військ",
        "генштаб", "санкці", "аварі", "катастроф", "пожеж", "тіло", "труп", "суд", "арешт", "затрим", "корупц",
        "хабар", "наркот", "ґвалт", "згвалт", "самогуб", "морг", "фсб", "мзс", "нато", "ворог", "агрес", "блекаут",
        "відключен", "тривог", "евакуац", "сбу", "дтп", "страт", "протест", "розстріл", "стрілян", "вирок", "шахрай", "банкрут", "кров",
        // politics and money worries aren't party material either
        "трамп", "зеленськ", "залужн", "захаров", "лавров", "орбан", "венс", "конгрес", "сенат", "парламент", "рада",
        "депутат", "міністр", "президент", "вибор", "вето", "відставк", "бюджет", "нбу", "пенсі", "субсиді", "податк",
        "електроенерг", "світло", "світла", "вимика", "мобілізац", "переговор", "ультиматум", "ізраїл",
    )

    private val RUSSIAN_WORDS = setOf("и", "что", "это", "как", "его", "она", "они", "когда", "где", "почему", "нет", "был", "была")

    class Item(val title: String, val img: String)

    /** Fetches every feed; a feed that fails is skipped. Blocking: call it off the room lock. */
    fun fetch(vocab: Vocab?, feeds: List<String> = FEEDS, timeoutMs: Int = 7000): List<News> =
        feeds.flatMap { url -> runCatching { parse(get(url, timeoutMs)) }.getOrDefault(emptyList()) }
            .filter { playable(it.title, vocab) }
            .distinctBy { shape(it.title) }
            .map { News(it.title, it.img) }

    private fun get(url: String, timeoutMs: Int): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (PartyGames RSS)")
        c.setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml, */*")
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
        } finally { c.disconnect() }
    }

    private val itemRe = Regex("<item\\b[\\s\\S]*?</item>", RegexOption.IGNORE_CASE)
    private val titleRe = Regex("<title\\b[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
    private val catRe = Regex("<category\\b[^>]*>([\\s\\S]*?)</category>", RegexOption.IGNORE_CASE)
    private val imgRes = listOf(
        Regex("<enclosure\\b[^>]*\\burl=[\"']([^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE),
        Regex("<media:content\\b[^>]*\\burl=[\"']([^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE),
        Regex("<media:thumbnail\\b[^>]*\\burl=[\"']([^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE),
        Regex("<img\\b[^>]*\\bsrc=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE),
        Regex("<image>\\s*(?:<!\\[CDATA\\[)?\\s*(https?://[^<\\]\\s]+)", RegexOption.IGNORE_CASE),
    )

    /** Items with a title and a picture, from RSS 2.0 text. Enclosures that aren't images are skipped. */
    fun parse(xml: String): List<Item> = itemRe.findAll(xml).mapNotNull { m ->
        val block = m.value
        val title = titleRe.find(block)?.groupValues?.get(1)?.let(::clean) ?: return@mapNotNull null
        val cats = catRe.findAll(block).map { clean(it.groupValues[1]).lowercase().replace('c', 'с') }.toList()
        if (cats.any { it in SKIP_CATEGORIES }) return@mapNotNull null
        // descriptions are often escaped HTML: unescape once so <img> inside them is found too
        val text = block.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")
        val img = imgRes.asSequence().flatMap { it.findAll(text).map { r -> r.groupValues[1].trim() } }
            .firstOrNull { isImage(it) } ?: return@mapNotNull null
        Item(title, bigger(img.replaceFirst(Regex("^http://"), "https://")))
    }.toList()

    /** BBC feeds carry 240 px thumbnails; its image server makes any width from the same path. */
    private fun bigger(url: String) = url.replace(Regex("^(https://ichef\\.bbci\\.co\\.uk/ace/(?:ws|standard)/)\\d+/"), "$1800/")

    private fun isImage(url: String): Boolean {
        if (!url.startsWith("http")) return false
        val path = url.substringBefore('?').lowercase()
        return !path.endsWith(".mp3") && !path.endsWith(".mp4") && !path.endsWith(".m3u8") && !path.endsWith(".pdf")
    }

    private fun clean(s: String): String = s
        .replace(Regex("<!\\[CDATA\\[([\\s\\S]*?)]]>"), "$1")
        .replace(Regex("<[^>]+>"), "")
        .replace("&quot;", "\"").replace("&#039;", "'").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&laquo;", "«").replace("&raquo;", "»").replace("&nbsp;", " ").replace("&#8217;", "’")
        .replace("&mdash;", "—").replace("&ndash;", "–").replace("&hellip;", "…")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        .replace('\u00A0', ' ').replace('\u202F', ' ').replace('\u2009', ' ')
        .replace(Regex("\\s+"), " ").trim()

    const val MIN_WORDS = 4
    const val MAX_WORDS = 9

    /** A headline worth playing: Ukrainian, [MIN_WORDS]–[MAX_WORDS] words to guess, all of them common, nothing grim. */
    fun playable(title: String, vocab: Vocab? = null): Boolean {
        val n = Headline.parse(title).guessable.size
        if (n !in MIN_WORDS..MAX_WORDS || title.length > 110 || routine(title)) return false
        val letters = title.filter { it.isLetter() }
        if (letters.count { it in 'а'..'я' || it in 'А'..'Я' || it in "іїєґІЇЄҐ" } < letters.length * 0.7) return false
        // Ukrainian only: a letter Russian doesn't have, and none that only Russian has
        if (letters.any { it in "ыэъЫЭЪёЁ" } || letters.none { it in "іїєґІЇЄҐ" }) return false
        val words = Headline.parse(title).words.map { Headline.norm(it.text) }
        if (words.any { it in RUSSIAN_WORDS }) return false
        if (words.any { w -> GRIM.any { w.startsWith(it) } }) return false
        return vocab == null || Headline.parse(title).guessable.all { vocab.knows(it.text) }
    }
}
