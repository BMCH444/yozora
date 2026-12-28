package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.yozora.TitleKind
import com.lagradost.cloudstream3.yozora.mergeResults
import com.lagradost.cloudstream3.yozora.titleKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SearchMergeTest {
    @Suppress("DEPRECATION_ERROR")
    private fun result(name: String, source: String, type: TvType? = TvType.Movie, year: Int? = null) =
        MovieSearchResponse(name, "https://$source/$name", source, type, year = year)

    @Test
    fun cleansNames() {
        assertEquals(titleKey("Amélie"), titleKey("AMELIE (2001)"))
        assertEquals(titleKey("Spider-Man: Home"), titleKey("Spider Man Home"))
        assertEquals(titleKey("One Piece (Dub)"), titleKey("One Piece"))
        assertEquals(titleKey("فيلم الرسالة مترجم"), titleKey("الرساله"))
        assertNotEquals(titleKey("Alien"), titleKey("Aliens"))
        // A name made only of symbols must not match every other such name
        assertNotEquals(titleKey("!!!"), titleKey("???"))
    }

    @Test
    fun joinsTheSameTitle() {
        val groups = mergeResults(
            "metropolis", listOf(
                listOf(result("Metropolis", "a", year = 1927), result("Other", "a")),
                listOf(result("METROPOLIS (1927)", "b")),
            )
        )
        assertEquals(2, groups.size)
        assertEquals(2, groups[0].sourceCount)
        assertEquals(1927, groups[0].year)
    }

    @Test
    fun keepsRemakesAndSeriesApart() {
        val groups = mergeResults(
            "dune", listOf(
                listOf(result("Dune", "a", year = 1984), result("Dune", "a", year = 2021)),
                listOf(result("Dune", "b", TvType.TvSeries, 2000)),
            )
        )
        assertEquals(3, groups.size)
        assertEquals(1, groups.count { it.kind == TitleKind.Series })
    }

    @Test
    fun closestNameFirst() {
        val names = mergeResults(
            "alien", listOf(listOf(result("My Alien", "a"), result("Zoo", "a"), result("Aliens", "a"), result("Alien", "a")))
        ).map { it.name }
        assertEquals(listOf("Alien", "Aliens", "My Alien", "Zoo"), names)
    }

    @Test
    fun nothingFound() {
        assertEquals(0, mergeResults("x", emptyList()).size)
        assertEquals(0, mergeResults("x", listOf(emptyList())).size)
    }
}
