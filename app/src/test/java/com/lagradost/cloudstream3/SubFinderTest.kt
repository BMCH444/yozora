package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.yozora.FoundSub
import com.lagradost.cloudstream3.yozora.SubFile
import com.lagradost.cloudstream3.yozora.SubsWanted
import com.lagradost.cloudstream3.yozora.decodeSubtitles
import com.lagradost.cloudstream3.yozora.episodeOf
import com.lagradost.cloudstream3.yozora.filesFor
import com.lagradost.cloudstream3.yozora.fits
import com.lagradost.cloudstream3.yozora.isUsable
import com.lagradost.cloudstream3.yozora.score
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class SubFinderTest {
    private fun sub(release: String, season: Int? = null, episode: Int? = null) = FoundSub(release, "test", season, episode) { emptyList() }
    private val wanted = SubsWanted("Dark Harbor", "ar", 1, 2, null, video = "Dark.Harbor.S01E02.1080p.WEB-DL.x264-NTb.mkv")
    private fun file(name: String) = SubFile(name, byteArrayOf(1))

    @Test
    fun readsTheEpisodeOfAName() {
        assertEquals(1 to 2, episodeOf("Dark.Harbor.S01E02.720p.WEB.x264"))
        assertEquals(3 to 11, episodeOf("dark harbor 3x11 hdtv"))
        assertEquals(null to 1080, episodeOf("One.Piece.E1080.1080p.srt"))
        assertEquals(null to 7, episodeOf("[Group] Dark Harbor - 07 [1080p].ass"))
        assertEquals(null to 5, episodeOf("الحلقة 5"))
        assertEquals(2 to null, episodeOf("Dark Harbor Season 2 Complete"))
        assertEquals(null to null, episodeOf("Dark.Harbor.2013.DDP5.1x264-GRP"))
    }

    @Test
    fun neverTakesAnotherEpisode() {
        assertTrue(sub("a", 1, 2).fits(wanted))
        assertTrue(sub("the whole season", 1).fits(wanted))
        assertFalse(sub("a", 1, 3).fits(wanted))
        assertFalse(sub("a", 2, 2).fits(wanted))
        val pack = listOf(file("S01E01.srt"), file("S01E02.srt"), file("S02E02.srt"), file("readme.srt"))
        assertEquals(listOf("S01E02.srt"), filesFor(pack, sub("pack", 1), wanted).map { it.name })
        // One file without a number is only right when the service said which episode it is
        assertEquals(0, filesFor(listOf(file("subs.srt")), sub("pack", 1), wanted).size)
        assertEquals(1, filesFor(listOf(file("subs.srt")), sub("this one", 1, 2), wanted).size)
    }

    @Test
    fun theSameReleaseComesFirst() {
        val order = listOf(
            sub("Dark.Harbor.S01E02.HDTV.x264-LOL", 1, 2), sub("Dark.Harbor.S01E02.WEB-DL.1080p-NTb", 1, 2),
            sub("Dark.Harbor.S01E02.WEB.x264-FORCED signs", 1, 2), sub("Dark.Harbor.S01E02.WEBRip-ION10", 1, 2)
        ).sortedByDescending { score(it, wanted) }.map { it.release }
        assertEquals("Dark.Harbor.S01E02.WEB-DL.1080p-NTb", order[0])
        assertEquals("Dark.Harbor.S01E02.WEBRip-ION10", order[1])
    }

    private fun subtitles(line: String, minutes: Int) = (0 until minutes).joinToString("\n") {
        "$it\n%02d:%02d:05,000 --> %02d:%02d:08,000\n$line\n".format(it / 60, it % 60, it / 60, it % 60)
    }

    @Test
    fun readsOldArabicFiles() {
        val text = subtitles("مرحبا، كيف حالك اليوم؟", 40)
        for (charset in listOf("windows-1256", "UTF-8")) {
            assertEquals(text, decodeSubtitles(text.toByteArray(Charset.forName(charset)), "ar"))
        }
        assertEquals(text, decodeSubtitles(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE), "ar"))
    }

    @Test
    fun looksInsideBeforeTrusting() {
        val minute = 60_000L
        val arabic = subtitles("مرحبا، كيف حالك اليوم؟", 40)
        assertTrue(isUsable(arabic, "ar", 42 * minute))
        assertTrue(isUsable(arabic, "ar", null))
        assertFalse("for a longer cut", isUsable(arabic, "ar", 22 * minute))
        assertFalse("for something short", isUsable(arabic, "ar", 100 * minute))
        assertFalse("another language", isUsable(subtitles("Hello, how are you today?", 40), "ar", 42 * minute))
        assertFalse("a web page", isUsable("<html>مرحبا</html>", "ar", null))
        val ass = "[Script Info]\n" + (0 until 24).joinToString("\n") { "Dialogue: 0,0:%02d:01.00,0:%02d:04.00,Default,,0,0,0,,مرحبا كيف حالك".format(it, it) }
        assertTrue(isUsable(ass, "ar", 24 * minute))
    }
}
