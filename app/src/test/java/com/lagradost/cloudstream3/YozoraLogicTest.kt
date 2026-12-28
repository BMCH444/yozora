package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.yozora.Category
import com.lagradost.cloudstream3.yozora.DayWatched
import com.lagradost.cloudstream3.yozora.Health
import com.lagradost.cloudstream3.yozora.StallWatch
import com.lagradost.cloudstream3.yozora.TitleKind
import com.lagradost.cloudstream3.yozora.TmdbItem
import com.lagradost.cloudstream3.yozora.WatchClock
import com.lagradost.cloudstream3.yozora.belongsTo
import com.lagradost.cloudstream3.yozora.findMatch
import com.lagradost.cloudstream3.yozora.healthOf
import com.lagradost.cloudstream3.yozora.mergeResults
import com.lagradost.cloudstream3.yozora.samePlace
import com.lagradost.cloudstream3.yozora.uprightVideoHeight
import com.lagradost.cloudstream3.yozora.weekOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YozoraLogicTest {
    @Suppress("DEPRECATION_ERROR")
    private fun result(name: String, source: String, type: TvType? = TvType.Movie, year: Int? = null) =
        MovieSearchResponse(name, "https://$source/$name/$year", source, type, year = year)

    @Test
    fun sectionNamesTellTheKind() {
        assertEquals(Category.Asian, Category.ofRow("مسلسلات كورية"))
        assertEquals(Category.Asian, Category.ofRow("Korean Series"))
        assertEquals(Category.Movies, Category.ofRow("أفلام أجنبية"))
        assertEquals(Category.Series, Category.ofRow("مسلسلات رمضان"))
        assertEquals(Category.Anime, Category.ofRow("أفلام أنمي"))
        assertEquals(Category.Documentary, Category.ofRow("Documentaries"))
        assertNull(Category.ofRow("Trending now"))
    }

    @Test
    fun titlesGoToTheirKind() {
        val both = setOf(TvType.Movie, TvType.TvSeries)
        assertTrue(belongsTo(Category.Movies, TvType.Movie, "Trending", both))
        assertFalse(belongsTo(Category.Series, TvType.Movie, "Trending", both))
        // The type says series, the section knows better
        assertTrue(belongsTo(Category.Asian, TvType.TvSeries, "K-Drama", both))
        assertFalse(belongsTo(Category.Series, TvType.TvSeries, "K-Drama", both))
        // Without a type only a source that has nothing else is sure
        assertTrue(belongsTo(Category.Anime, null, "New", setOf(TvType.Anime, TvType.OVA)))
        assertFalse(belongsTo(Category.Anime, null, "New", both + TvType.Anime))
        assertFalse(belongsTo(Category.Movies, null, "New", emptySet()))
    }

    @Test
    fun findsOnlyTheRealTitle() {
        val groups = mergeResults(
            "Dune", listOf(listOf(result("Dune Drifter", "a", year = 2020), result("Dune", "a", year = 1984), result("Dune", "b", year = 2021)))
        )
        assertEquals(2021, findMatch(groups, listOf("Dune"), TitleKind.Movie, 2021)?.year)
        assertEquals(1984, findMatch(groups, listOf("Dune"), TitleKind.Movie, 1984)?.year)
        assertNull(findMatch(groups, listOf("Dune"), TitleKind.Movie, 2000))
        assertNull(findMatch(groups, listOf("Dune"), TitleKind.Series, 2021))
        assertNull(findMatch(groups, listOf("Arrival"), TitleKind.Movie, null))
        // The name in the other language is enough
        assertEquals(2021, findMatch(groups, listOf("كثيب", "Dune"), TitleKind.Movie, 2021)?.year)
    }

    @Test
    fun findsTheSameEpisode() {
        val list = listOf(1 to 1, 1 to 2, 2 to 1, 2 to 2)
        assertEquals(3, samePlace(2 to 2, list))
        assertEquals(1, samePlace(null to 2, list))
        assertEquals(0, samePlace(1 to 1, listOf(null to 1, null to 2)))
        assertNull(samePlace(3 to 1, list))
    }

    @Test
    fun oneLongWaitIsTooSlow() {
        val watch = StallWatch()
        watch.onWaiting(0)
        assertFalse(watch.isTooSlow(19_000))
        assertTrue(watch.isTooSlow(20_000))

        watch.onNewLink()
        watch.onWaiting(0)
        watch.onPlaying(5_000)
        assertFalse(watch.isTooSlow(60_000))
        watch.onWaiting(60_000)
        assertFalse(watch.isTooSlow(71_000))
        assertTrue(watch.isTooSlow(72_000))
        watch.onStopped()
        assertFalse(watch.isTooSlow(500_000))
    }

    @Test
    fun manyShortWaitsAreTooSlow() {
        fun waits(length: Long, every: Long): Boolean {
            val watch = StallWatch()
            watch.onPlaying(0)
            var now = 0L
            repeat(4) {
                now += every
                watch.onWaiting(now)
                now += length
                watch.onPlaying(now)
            }
            return watch.isTooSlow(now)
        }
        assertTrue(waits(length = 3_000, every = 10_000))
        // Jumping around in a video that is fine
        assertFalse(waits(length = 400, every = 2_000))
        // Now and then over a whole film
        assertFalse(waits(length = 3_000, every = 300_000))
    }

    @Test
    fun oneFailureIsNotDown() {
        assertEquals(Health.Unknown, healthOf(null))
        assertEquals(Health.Works, healthOf(0))
        assertEquals(Health.Works, healthOf(1))
        assertEquals(Health.Down, healthOf(2))
    }

    @Test
    fun countsOnlyWhatPlayed() {
        val clock = WatchClock()
        assertEquals(0, clock.tick(1_000, true))
        assertEquals(1_000, clock.tick(2_000, true))
        assertEquals(0, clock.tick(3_000, false))
        assertEquals(0, clock.tick(9_000, true))
        assertEquals(500, clock.tick(9_500, true))
        // The phone slept
        assertEquals(0, clock.tick(900_000, true))
    }

    @Test
    fun addsUpTheWeek() {
        val week = weekOf(
            100, mapOf(
                93L to DayWatched(mapOf("Old" to 999L)),
                94L to DayWatched(mapOf("A" to 60L), setOf(1)),
                100L to DayWatched(mapOf("A" to 30L, "B" to 100L), setOf(1, 2)),
            )
        )
        assertEquals(7, week.days.size)
        assertEquals(190, week.seconds)
        assertEquals(2, week.finished)
        assertEquals(listOf("B" to 100L, "A" to 90L), week.mostWatched)
    }

    @Test
    fun videoLeavesRoomForThePage() {
        assertEquals(607, uprightVideoHeight(1080, 2400, 1920, 1080))
        // Very wide films keep the usual shape, or the buttons would not fit
        assertEquals(607, uprightVideoHeight(1080, 2400, 2400, 1000))
        assertEquals(1320, uprightVideoHeight(1080, 2400, 1080, 1920))
        assertEquals(607, uprightVideoHeight(1080, 2400, 0, 0))
    }

    @Test
    fun readsTmdbTitles() {
        val movie = TmdbItem(1, title = "The Blue Elephant", originalTitle = "الفيل الأزرق", releaseDate = "2014-07-28", posterPath = "/a.jpg").toTitle(true)!!
        assertEquals(listOf("The Blue Elephant", "الفيل الأزرق"), movie.names)
        assertEquals(2014, movie.year)
        assertNull(TmdbItem(2, title = "x").toTitle(false))
        assertNull(TmdbItem(3, name = "Show", firstAirDate = "").toTitle(false)!!.year)
    }
}
