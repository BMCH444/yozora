package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.yozora.Category
import com.lagradost.cloudstream3.yozora.mergeResults
import com.lagradost.cloudstream3.yozora.organise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPageTest {
    private val source = object : MainAPI() {
        override var name = "Kite"
        override var mainUrl = "https://kite.example"
    }

    private fun title(name: String, type: TvType = TvType.TvSeries, year: Int? = null): SearchResponse =
        source.newMovieSearchResponse(name, "https://kite.example/$name$year", type) { this.year = year }

    private fun page(query: String, vararg titles: SearchResponse) =
        mergeResults(query, listOf(titles.toList())).let { organise(query, it) }

    @Test
    fun seasonsStandUnderTheirSeries() {
        val page = page("dark harbor", title("Dark Harbor Season 3"), title("Dark Harbor"), title("Dark Harbor Season 2"))
        assertEquals("Dark Harbor", page.top?.main?.name)
        assertNull(page.top?.main?.season)
        assertEquals(listOf(2, 3), page.top?.sortedParts?.map { it.season })
        assertTrue(page.sections.isEmpty())
    }

    @Test
    fun resultsAreSortedByKindAndFarOnesStayAside() {
        val page = page(
            "harbor", title("Harbor", TvType.Movie, 2001), title("Harbor Nights"), title("Quiet Harbor", TvType.Movie),
            title("Something Else"), title("Harbor Kids", TvType.Anime)
        )
        assertEquals("Harbor", page.top?.main?.name)
        assertEquals(setOf(Category.Series, Category.Movies, Category.Anime), page.sections.map { it.category }.toSet())
        assertEquals(listOf("Something Else"), page.others.map { it.main.name })
        assertEquals(2, page.counts[Category.Movies])
        assertEquals(listOf("Harbor", "Quiet Harbor"), page.of(Category.Movies).map { it.main.name })
    }

    @Test
    fun aRemakeIsNotASeason() {
        val page = page("harbor", title("Harbor", TvType.Movie, 1990), title("Harbor", TvType.Movie, 2020))
        assertEquals(1, page.sections.single().titles.size)
        assertTrue(page.top!!.parts.isEmpty())
    }

    @Test
    fun withoutACloseTitleEverythingIsShown() {
        val page = page("zzz", title("Harbor"), title("Dark Moon", TvType.Movie))
        assertNull(page.top)
        assertEquals(2, page.sections.sumOf { it.titles.size })
        assertTrue(page.others.isEmpty())
        assertTrue(page("zzz").isEmpty)
    }
}
