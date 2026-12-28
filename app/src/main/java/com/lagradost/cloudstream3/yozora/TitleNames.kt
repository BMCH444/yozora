package com.lagradost.cloudstream3.yozora

import java.text.Normalizer
import java.util.Calendar

/** A title without the words a source adds around it. */
data class CleanTitle(val name: String, val year: Int? = null, val season: Int? = null, val episode: Int? = null)

/** "The final season", whichever number it has. */
const val LAST_SEASON = -1

/** One film or series with all the names it is known by. */
data class Work(
    val name: String,
    val names: Set<String>,
    /** The names worth searching for, the best one first. */
    val searchNames: List<String>,
    val kind: TitleKind,
    val year: Int?,
) {
    private val keys = names.map { plainKey(cleanTitle(it).name) }.toSet() + plainKey(name)

    fun isCalled(name: String) = plainKey(cleanTitle(name).name) in keys

    fun fits(other: TitleKind) = sameKind(kind, other) || (kind == TitleKind.Series && other == TitleKind.Anime)
}

private const val AR = """\p{InArabic}"""
private val HAS_LATIN = Regex("""\p{IsLatin}{2,}""")
private val HAS_ARABIC = Regex("""$AR{2,}""")

private val BRACKETS = Regex("""[(\[]([^)\]]*)[)\]]""")
private val YEAR_ONLY = Regex("""(?:19|20)\d{2}""")

/** Words of a source, not of the title. In Arabic without marks, compared letter by letter. */
private val LABELS = setOf(
    "مشاهده", "تحميل", "فيلم", "فلم", "مسلسل", "انمي", "انيمي", "برنامج", "كرتون", "مترجم", "مترجمه", "مدبلج", "مدبلجه", "دبلجه", "ترجمه",
    "بالعربيه", "بالعربي", "للعربيه", "للعربي", "عربي", "العربيه", "كامل", "كامله", "حصريا", "جوده", "بجوده", "عاليه", "اونلاين", "hd", "fhd", "uhd",
    "vostfr", "vf", "vost", "dubbed", "subbed", "bluray", "blu-ray", "web-dl", "webdl", "webrip", "hdrip", "hdcam", "hdtv", "dvdrip", "brrip",
    "480p", "720p", "1080p", "2160p", "x264", "x265", "h264", "h265", "4k"
)
private val PAIRS = listOf("اون" to "لاين", "جميع" to "المواسم", "جميع" to "الحلقات")
private val IN_BRACKETS = Regex("""(?i)(dub|sub|multi|vf|vost|hd|\d{3,4}p|raw|uncensored|tv)\b.*|.*\b(dub|sub|dubbed|subbed|audio|subs)""")

private val ORDINALS = listOf("اول", "ثاني", "ثالث", "رابع", "خامس", "سادس", "سابع", "ثامن", "تاسع", "عاشر")
private val SEASONS = listOf(
    Regex("""(?i)[\s:،,\-–|]*(?:ال)?موسم\s+(?:رقم\s+)?(\d{1,2}|$AR+)(?:\s+(?:و)?(?:الاخير|الأخير))?"""),
    Regex("""(?i)[\s:,\-–|]+(?:the\s+)?(final)\s+season\b"""),
    Regex("""(?i)[\s:,\-–|]+(?:season|saison|temporada)\s+(\d{1,2})\b"""),
    Regex("""(?i)[\s:,\-–|]+(\d{1,2})(?:st|nd|rd|th)\s+season\b"""),
    Regex("""[\s:,\-–|]+S(\d{1,2})(?=\s*$|\s*E\d|\s+$AR)"""),
)
private val EPISODES = listOf(
    Regex("""(?i)[\s:،,\-–|]*(?:ال)?حلق[ةه]\s+(?:رقم\s+)?(\d{1,4})(?:\s+(?:و)?(?:الاخيرة|الأخيرة))?"""),
    Regex("""(?i)[\s:,\-–|]+(?:episode|épisode|ep\.?)\s*(\d{1,4})\b"""),
)
private val EDGE = Regex("""^[\s:،,\-–|~•·.]+(?=\S)|[\s:،,\-–|~•·]+$""")

private fun plainArabic(word: String) = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD).replace(Regex("""\p{Mn}+"""), "")
    .replace(Regex("[أإآٱ]"), "ا").replace('ة', 'ه').replace('ى', 'ي').replace("ـ", "")

private fun seasonNumber(text: String): Int? {
    text.toIntOrNull()?.let { return it }
    val word = plainArabic(text).removePrefix("ال")
    if (word == "final" || word == "اخير") return LAST_SEASON
    val index = ORDINALS.indexOfFirst { word == it || word == it + "ه" }
    return if (index >= 0) index + 1 else null
}

/** Takes labels away from both ends. Inside the title they may be real words. */
private fun trimLabels(text: String): Pair<String, Boolean> {
    var words = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }
    val all = words.size
    fun label(word: String) = plainArabic(word).trim(':', '-', '،', ',', '|', '–', '.') .let { it.isEmpty() || it in LABELS }
    fun pair(a: String, b: String) = (plainArabic(a) to plainArabic(b)) in PAIRS
    while (words.isNotEmpty()) {
        words = when {
            words.size > 1 && pair(words[0], words[1]) -> words.drop(2)
            words.size > 1 && pair(words[words.size - 2], words.last()) -> words.dropLast(2)
            label(words.first()) -> words.drop(1)
            label(words.last()) -> words.dropLast(1)
            else -> break
        }
    }
    return words.joinToString(" ") to (words.size < all)
}

fun cleanTitle(raw: String): CleanTitle {
    var text = raw.replace(Regex("""\s+"""), " ").trim()
    var year: Int? = null
    var season: Int? = null
    var episode: Int? = null

    text = BRACKETS.replace(text) { match ->
        val inside = match.groupValues[1].trim()
        when {
            YEAR_ONLY.matches(inside) -> { year = inside.toInt(); " " }
            inside.isEmpty() || IN_BRACKETS.matches(inside) || trimLabels(inside).first.isEmpty() -> " "
            else -> match.value
        }
    }.trim()

    for (pattern in EPISODES) {
        val found = pattern.find(text)?.takeIf { it.range.first > 0 } ?: continue
        episode = found.groupValues[1].toIntOrNull()
        text = text.removeRange(found.range).trim()
        break
    }
    for (pattern in SEASONS) {
        val found = pattern.find(text)?.takeIf { it.range.first > 0 } ?: continue
        season = seasonNumber(found.groupValues[1]) ?: continue
        text = text.removeRange(found.range).trim()
        break
    }

    val (trimmed, hadLabels) = trimLabels(text)
    var name = trimmed.replace(EDGE, "").trim()

    // "2049" may belong to the name, but not when the source also wrote "film" and "subtitled" around it
    if (hadLabels && year == null) {
        val last = name.substringAfterLast(' ', "")
        if (YEAR_ONLY.matches(last) && last.toInt() in 1950..Calendar.getInstance().get(Calendar.YEAR) + 2) {
            year = last.toInt()
            name = trimLabels(name.substringBeforeLast(' ')).first.replace(EDGE, "").trim()
        }
    }

    // Both languages side by side: the Latin one is the name that every source shares
    if (HAS_ARABIC.containsMatchIn(name) && HAS_LATIN.containsMatchIn(name)) {
        val latin = name.split(Regex("""[^\s]*$AR+[^\s]*""")).map { it.replace(EDGE, "").trim() }.maxBy { it.length }
        if (latin.length >= 3) name = latin
    }
    return if (name.none { it.isLetterOrDigit() }) CleanTitle(raw.trim()) else CleanTitle(name, year, season, episode)
}

/** Only the letters and the numbers of a name. */
fun plainKey(name: String): String =
    plainArabic(name).replace("&", " and ").replace(Regex("""['’`]"""), "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
        .ifEmpty { name.lowercase().trim() }

private fun distance(a: String, b: String): Int {
    var before = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val now = IntArray(b.length + 1)
        now[0] = i
        for (j in 1..b.length) {
            now[j] = minOf(before[j] + 1, now[j - 1] + 1, before[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        }
        before = now
    }
    return before[b.length]
}

/** Is this what the user meant, with a few wrong letters or only the beginning? */
fun isSimilar(typed: String, name: String): Boolean {
    val a = plainKey(typed)
    val b = plainKey(name)
    if (a.length >= 3 && (b.startsWith(a) || " $b ".contains(" $a "))) return true
    return distance(a, b) <= maxOf(a.length, b.length) / 4
}

/** People leave out the article, and foreign names are written in more than one way. */
fun arabicSpellings(text: String): List<String> {
    if (!HAS_ARABIC.containsMatchIn(text)) return emptyList()
    val words = text.trim().split(Regex("""\s+"""))
    fun with(word: String) = if (word.startsWith("ال")) word else "ال$word"
    val articles = listOf(words.dropLast(1) + with(words.last()), words.map(::with), words.map { it.removePrefix("ال") })
        .map { it.joinToString(" ") }
    // دكستر and ديكستر, بريكنغ and بريكنج
    val first = words.first()
    val short = first.indices.drop(1).dropLast(1).filter { first[it] in "ياو" && first.length > 4 }
        .map { (listOf(first.removeRange(it, it + 1)) + words.drop(1)).joinToString(" ") }
    val other = if ('ج' in text) listOf(text.trim().replace('ج', 'غ')) else emptyList()
    return (articles + other + short.take(2)).distinct().filter { it != text.trim() }
}

fun isLatin(name: String) = HAS_LATIN.containsMatchIn(name) && name.none { it.isLetter() && !Character.UnicodeScript.of(it.code).let { s -> s == Character.UnicodeScript.LATIN } }

fun isArabic(name: String) = HAS_ARABIC.containsMatchIn(name)
