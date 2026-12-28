package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.yozora.LAST_SEASON
import com.lagradost.cloudstream3.yozora.TitleKind
import com.lagradost.cloudstream3.yozora.Work
import com.lagradost.cloudstream3.yozora.arabicSpellings
import com.lagradost.cloudstream3.yozora.cleanTitle
import com.lagradost.cloudstream3.yozora.isSimilar
import com.lagradost.cloudstream3.yozora.mergeResults
import com.lagradost.cloudstream3.yozora.titleKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("DEPRECATION_ERROR", "DEPRECATION")
class TitleNamesTest {
    private fun name(text: String) = cleanTitle(text).name

    @Test
    fun removesWhatSourcesAdd() {
        listOf(
            "Dexter مسلسل", "مسلسل Dexter مترجم", "Dexter مترجم بالعربية", "Dexter (مترجم)", "Dexter [Dub]", "مشاهدة مسلسل Dexter اون لاين",
            "مسلسل Dexter دكستر مترجم", "Dexter VOSTFR", "Dexter 1080p WEB-DL", "Dexter (2006)", "Dexter - مترجم"
        ).forEach { assertEquals(it, "Dexter", name(it)) }
        assertEquals("Attack on Titan", name("هجوم العمالقة Attack on Titan"))
        assertEquals("هجوم العمالقة", name("انمي هجوم العمالقة مترجم"))
    }

    @Test
    fun findsYearAndSeason() {
        val film = cleanTitle("فيلم Dune: Part Three 2026 مترجم")
        assertEquals("Dune: Part Three" to 2026, film.name to film.year)
        assertEquals(2, cleanTitle("مسلسل Dexter الموسم الثاني مترجم").season)
        assertEquals("Dexter", name("مسلسل Dexter الموسم الثاني مترجم"))
        assertEquals(3, cleanTitle("Attack on Titan Season 3").season)
        assertEquals("Attack on Titan", name("Attack on Titan 3rd Season"))
        assertEquals(LAST_SEASON, cleanTitle("Attack on Titan: The Final Season").season)
        val episode = cleanTitle("مسلسل Dexter الموسم 1 الحلقة 5 مترجمة")
        assertEquals(Triple("Dexter", 1, 5), Triple(episode.name, episode.season, episode.episode))
    }

    @Test
    fun keepsRealNames() {
        listOf(
            "Blade Runner 2049", "1917", "2012", "Season of the Witch", "Hello, Love, Again", "The Movie", "Se7en", "الفيل الأزرق",
            "S", "K-On!", "مسلسل", "Subservience", "La casa de papel", "進撃の巨人", "Four Seasons"
        ).forEach { assertEquals(it, name(it)) }
    }

    @Test
    fun seasonsStayApart() {
        assertEquals(titleKey("Dexter"), titleKey("مسلسل Dexter الموسم الاول"))
        assertNotEquals(titleKey("Dexter"), titleKey("Dexter Season 2"))
    }

    @Test
    fun sameTitleInAnyLanguageIsOneResult() {
        val work = Work(
            "Attack on Titan", setOf("Attack on Titan", "Shingeki no Kyojin", "هجوم العمالقة", "進撃の巨人"),
            listOf("Attack on Titan", "Shingeki no Kyojin", "هجوم العمالقة"), TitleKind.Series, 2013
        )
        fun anime(source: String, name: String, type: TvType) = AnimeSearchResponse(name, "$source/$name", source, type)
        val groups = mergeResults(
            "هجوم عمالقة", listOf(
                listOf(anime("A", "انمي هجوم العمالقة مترجم", TvType.Anime), anime("A", "هجوم السمك", TvType.Anime)),
                listOf(anime("B", "Shingeki no Kyojin (Dub)", TvType.Anime), anime("B", "Shingeki no Kyojin Season 2", TvType.Anime)),
                listOf(anime("C", "Attack on Titan", TvType.TvSeries)),
            ), work
        )
        assertEquals("Attack on Titan", groups.first().name)
        assertEquals(3, groups.first().sourceCount)
        assertEquals(3, groups.size)
        assertEquals(2, groups.single { it.season == 2 }.season)
        assertEquals("Attack on Titan", groups.single { it.season == 2 }.name)
    }

    @Test
    fun forgivesSmallMistakes() {
        assertTrue(isSimilar("attack one titan", "Attack on Titan"))
        assertTrue(isSimilar("shinjeku no kyojin", "Shingeki no Kyojin"))
        assertTrue(isSimilar("هجوم عمالقة", "هجوم العمالقة"))
        assertTrue(isSimilar("breaking", "Breaking Bad"))
        assertFalse(isSimilar("dexter", "Kaiketsu Zorori"))
        assertFalse(isSimilar("naruto", "Haikyu"))
    }

    @Test
    fun triesTheArticle() {
        assertTrue("هجوم العمالقة" in arabicSpellings("هجوم عمالقة"))
        assertTrue("دكستر" in arabicSpellings("ديكستر"))
        assertTrue("بريكنغ باد" in arabicSpellings("بريكنج باد"))
        assertTrue(arabicSpellings("attack").isEmpty())
    }
}
