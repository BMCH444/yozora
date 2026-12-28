package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.yozora.HistoryEntry
import com.lagradost.cloudstream3.yozora.SavedTitle
import com.lagradost.cloudstream3.yozora.TitleCollection
import com.lagradost.cloudstream3.yozora.addToHistory
import com.lagradost.cloudstream3.yozora.year
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MyLibraryTest {
    private fun entry(name: String, episode: Int? = null, time: Long = 0) =
        HistoryEntry(SavedTitle(name, "https://a/$name", "A", "TvSeries", time = time), 1, episode)

    @Test
    fun `a title is once in the history, at the top, with its last episode`() {
        val old = listOf(entry("b"), entry("a", 1), entry("c"))
        val new = addToHistory(old, entry("a", 2, 9))
        assertEquals(listOf("a", "b", "c"), new.map { it.title.name })
        assertEquals(2, new.first().episode)
    }

    @Test
    fun `the same title from another source takes the place of the old one`() {
        fun from(name: String, source: String, year: Int? = null) = HistoryEntry(SavedTitle(name, "https://$source/1", source, year = year))
        assertEquals(1, addToHistory(listOf(from("مسلسل Dexter مترجم", "a")), from("Dexter", "b")).size)
        assertEquals(2, addToHistory(listOf(from("Dune", "a", 1984)), from("Dune", "b", 2021)).size)
    }

    @Test
    fun `the history does not grow forever`() {
        val full = (1..200).fold(emptyList<HistoryEntry>()) { list, n -> addToHistory(list, entry("t$n")) }
        val more = addToHistory(full, entry("new"))
        assertEquals(200, more.size)
        assertEquals("new", more.first().title.name)
        assertFalse(more.any { it.title.name == "t1" })
    }

    @Test
    fun `a saved title keeps its kind and year`() {
        val item = SavedTitle("a", "https://a/1", "A", "Anime", year = 2013, time = 5).toItem()
        assertEquals(TvType.Anime, item.type)
        assertEquals(2013, item.releaseDate?.year())
        assertEquals(5L, item.lastUpdatedUnixTime)
    }

    @Test
    fun `a collection knows its titles by their page`() {
        val one = TitleCollection(1, "x", listOf(entry("a").title))
        assertTrue("https://a/a" in one)
        assertFalse("https://a/b" in one)
    }
}
