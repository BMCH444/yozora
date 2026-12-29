package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadEpisodeMetadata
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadItem
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadResumePackage
import com.lagradost.cloudstream3.yozora.HomeRow
import com.lagradost.cloudstream3.yozora.RowPart
import com.lagradost.cloudstream3.yozora.comingNext
import com.lagradost.cloudstream3.yozora.groupQueue
import com.lagradost.cloudstream3.yozora.inRange
import com.lagradost.cloudstream3.yozora.mixRows
import com.lagradost.cloudstream3.yozora.rowTopic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeMixTest {
    @Suppress("DEPRECATION_ERROR")
    private fun film(name: String, source: String) = MovieSearchResponse(name, "https://$source/$name", source, TvType.Movie)

    private fun row(name: String, source: String?, next: Boolean, vararg titles: String) =
        HomeRow(name, titles.map { film(it, source ?: "main") }, listOf(RowPart(source, name, next)))

    @Test
    fun rowsAboutTheSameAreOne() {
        assertEquals(rowTopic("Latest Movies"), rowTopic("أحدث الأفلام"))
        assertEquals(rowTopic("Derniers films ajoutés"), rowTopic("الأفلام المضافة حديثًا"))
        assertEquals(rowTopic("Trending now"), rowTopic("الأكثر مشاهدة"))
        assertEquals(rowTopic("Movies"), rowTopic("أفلام"))
        assertNotEquals(rowTopic("Latest Movies"), rowTopic("Latest Series"))
        assertNotEquals(rowTopic("Movies"), rowTopic("Latest Movies"))
        // Any other word means something else
        assertNotEquals(rowTopic("Korean movies"), rowTopic("Movies"))
        assertNotEquals(rowTopic("أفلام أجنبية"), rowTopic("أفلام عربية"))
        assertNotEquals(rowTopic("★"), rowTopic("♥"))
    }

    @Test
    fun mixesSources() {
        val mixed = mixRows(
            listOf(
                listOf(row("Latest movies", null, false, "Dune", "Heat"), row("Korean drama", null, true, "Signal")),
                listOf(row("أحدث الأفلام", "b", true, "فيلم Dune مترجم", "Alien")),
                listOf(row("Movies of Egypt", "c", false, "Cairo Station")),
            )
        )
        assertEquals(listOf("Latest movies", "Movies of Egypt", "Korean drama"), mixed.map { it.name })
        // The same film of two sources shows once, and each source has its turn
        assertEquals(3, mixed[0].items.size)
        assertEquals("Alien", mixed[0].items[2].name)
        assertEquals(listOf(null, "b"), mixed[0].parts.map { it.source })
        assertTrue(mixed[0].hasNext)
    }

    @Test
    fun oneSourceStaysAsItIs() {
        val rows = listOf(row("Latest movies", null, false, "Dune", "Dune (1984)"), row("أحدث الأفلام", null, false, "Heat"))
        assertEquals(rows, mixRows(listOf(rows)))
        // The others did not answer
        assertEquals(rows, mixRows(listOf(rows, emptyList(), emptyList())))
        assertEquals(emptyList<HomeRow>(), mixRows(emptyList()))
    }

    @Test
    fun picksEpisodes() {
        val list = (1..12).toList()
        assertEquals(listOf(5, 6, 7), inRange(list, 5, 7) { it })
        assertEquals(listOf(5, 6, 7), inRange(list, 7, 5) { it })
        assertEquals(listOf(11, 12), inRange(list, 11, null) { it })
        assertEquals(listOf(1, 2), inRange(list, null, 2) { it })
        assertEquals(emptyList<Int>(), inRange(list, null, null) { it })
        // After the last watched one, without those that are there already
        assertEquals(listOf(5, 7, 8), comingNext(list, 3, { it == 1 || it == 4 }, { it == 6 }))
        assertEquals(listOf(1, 2, 3), comingNext(list, 3, { false }, { false }))
        assertEquals(emptyList<Int>(), comingNext(list, 3, { it == 12 }, { false }))
    }

    private fun waiting(id: Int, parent: Int) = DownloadResumePackage(
        DownloadItem(null, null, DownloadEpisodeMetadata(id, parent, "t$parent", null, null, null, 1, id, null), emptyList()), null
    ).toWrapper()

    @Test
    fun groupsTheQueue() {
        val groups = groupQueue(listOf(waiting(1, 10), waiting(2, 20)), listOf(waiting(2, 20), waiting(3, 30), waiting(4, 10), waiting(4, 10)))
        assertEquals(listOf(10, 20, 30), groups.map { it.parent })
        assertEquals(listOf(1, 4), groups[0].all.map { it.id })
        assertEquals(0, groups[1].waiting.size)
    }
}
