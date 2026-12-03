package com.github.tvbox.osc.util.ratings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 评分缓存的往返与失效，照 Yumilo 的内存 + 磁盘两层。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RatingsStoreTest {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    @Test
    fun roundTripsThroughDisk() {
        val media = RatingsApi.MediaId("tmdb", "show", "1399")
        val ratings = listOf(
            RatingsApi.Rating(RatingsApi.Platform.IMDB, "8.5"),
            RatingsApi.Rating(RatingsApi.Platform.TRAKT, "79%"),
        )
        RatingsStore(context()).put(media, ratings)

        // 新实例 = 内存是空的，只能靠磁盘
        val restored = RatingsStore(context()).get(media)
        assertEquals(2, restored?.size)
        assertEquals("IMDb", restored!![0].platform.label)
        assertEquals("79%", restored[1].value)
    }

    @Test
    fun keepsDifferentMediaApart() {
        val store = RatingsStore(context())
        val movie = RatingsApi.MediaId("tmdb", "movie", "11")
        val show = RatingsApi.MediaId("tmdb", "show", "11")
        store.put(movie, listOf(RatingsApi.Rating(RatingsApi.Platform.TMDB, "70/100")))
        store.put(show, listOf(RatingsApi.Rating(RatingsApi.Platform.TMDB, "90/100")))

        assertEquals("70/100", store.get(movie)!![0].value)
        assertEquals("90/100", store.get(show)!![0].value)
    }

    @Test
    fun emptyResultIsRememberedButShortLived() {
        val media = RatingsApi.MediaId("imdb", "movie", "tt0111161")
        val store = RatingsStore(context())
        store.put(media, emptyList())
        // 空结果会记一笔，避免来回打接口
        assertTrue(RatingsStore(context()).get(media)?.isEmpty() == true)

        store.remove(media)
        assertNull(RatingsStore(context()).get(media))
    }
}
