package com.github.tvbox.osc.util.ratings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Trakt 片名匹配的回归测试。
 *
 * 这条链路的重点是：没配 TMDB Key 时，靠片名能挑到正确那一部；
 * 挑错了分数就是错的，所以标题 + 年份都要算分。
 */
class TraktRatingApiTest {

    private fun hit(title: String, year: Int, imdb: String = "tt0000001") =
        TraktRatingApi.Hit(imdb = imdb, tmdb = 0, title = title, year = year, isTv = false)

    @Test
    fun exactTitleAndYearScoresHighest() {
        val exact = TraktRatingApi.score(hit("Inception", 2010), "Inception", 2010)
        val sameTitle = TraktRatingApi.score(hit("Inception", 2000), "Inception", 2010)
        val other = TraktRatingApi.score(hit("Interstellar", 2014), "Inception", 2010)
        assertTrue(exact > sameTitle)
        assertTrue(sameTitle > other)
    }

    @Test
    fun punctuationAndCaseAreIgnored() {
        val a = TraktRatingApi.score(hit("Spider-Man: No Way Home", 2021), "spider man no way home", 2021)
        val b = TraktRatingApi.score(hit("Spider-Man: No Way Home", 2021), "Spider-Man: No Way Home", 2021)
        assertEquals(b, a, 0.001)
    }

    @Test
    fun oneYearOffsetKeepsCandidateViable() {
        val same = TraktRatingApi.score(hit("Dune", 2021), "Dune", 2021)
        val offset = TraktRatingApi.score(hit("Dune", 2020), "Dune", 2021)
        assertTrue(same > offset)
        assertTrue(offset > 0)
    }

    @Test
    fun normalizeStripsSpacesAndPunctuation() {
        assertEquals("流浪地球2", TraktRatingApi.normalize("流浪地球 2"))
        assertEquals("thebatman", TraktRatingApi.normalize("The Batman!"))
    }
}
