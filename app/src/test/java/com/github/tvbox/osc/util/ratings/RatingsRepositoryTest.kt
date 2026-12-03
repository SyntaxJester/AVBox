package com.github.tvbox.osc.util.ratings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 评分合并的回归测试：两条来源不能重复、顺序要固定。
 */
class RatingsRepositoryTest {

    private fun rating(platform: RatingsApi.Platform, value: String) = RatingsApi.Rating(platform, value)

    @Test
    fun insertsTraktBeforeMetacriticWhenMdbListHasNoTrakt() {
        val merged = RatingsRepository.merge(
            listOf(
                rating(RatingsApi.Platform.IMDB, "8.8/10"),
                rating(RatingsApi.Platform.METACRITIC, "74/100"),
            ),
            rating(RatingsApi.Platform.TRAKT, "8.7/10"),
        )
        assertEquals(
            listOf(
                RatingsApi.Platform.IMDB,
                RatingsApi.Platform.TRAKT,
                RatingsApi.Platform.METACRITIC,
            ),
            merged.map { it.platform },
        )
    }

    @Test
    fun appendsTraktWhenMdbListHasNoMetacritic() {
        val merged = RatingsRepository.merge(
            listOf(rating(RatingsApi.Platform.IMDB, "8.8/10")),
            rating(RatingsApi.Platform.TRAKT, "8.7/10"),
        )
        assertEquals(2, merged.size)
        assertEquals(RatingsApi.Platform.TRAKT, merged.last().platform)
    }

    @Test
    fun keepsMdbListTraktAndDropsDuplicate() {
        val merged = RatingsRepository.merge(
            listOf(rating(RatingsApi.Platform.TRAKT, "88%")),
            rating(RatingsApi.Platform.TRAKT, "8.7/10"),
        )
        assertEquals(1, merged.size)
        assertEquals("88%", merged.first().value)
    }

    @Test
    fun returnsOnlyTraktWhenMdbListIsEmpty() {
        val merged = RatingsRepository.merge(emptyList(), rating(RatingsApi.Platform.TRAKT, "8.7/10"))
        assertEquals(1, merged.size)
        assertEquals(RatingsApi.Platform.TRAKT, merged.first().platform)
    }

    @Test
    fun returnsEmptyWhenBothMissing() {
        assertTrue(RatingsRepository.merge(emptyList(), null).isEmpty())
    }
}
