package com.github.tvbox.osc.player

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.tvbox.osc.testing.TestApplication

/** 详情页预热缓存：能存能取、取一次就失效、没有播放地址的东西不许进缓存。 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = TestApplication::class)
class DetailPreloadCacheTest {

    @Before
    fun setUp() = DetailPreloadCache.clear()

    @After
    fun tearDown() = DetailPreloadCache.clear()

    private fun playable(url: String = "https://example.com/a.m3u8"): JSONObject =
        JSONObject().put("url", url).put("parse", 0)

    @Test
    fun playableResultIsCachedAndTakenOnce() {
        DetailPreloadCache.put("src", "flag", "raw-url", playable())
        val first = DetailPreloadCache.take("src", "flag", "raw-url")
        assertTrue(first != null && first.optString("url").isNotEmpty())
        // 取过一次就用掉，第二次不该再命中（地址有时效，不能反复复用）
        assertNull(DetailPreloadCache.take("src", "flag", "raw-url"))
    }

    @Test
    fun keyIsScopedBySourceFlagAndUrl() {
        DetailPreloadCache.put("src", "flagA", "u1", playable())
        assertNull(DetailPreloadCache.take("src", "flagB", "u1"))
        assertNull(DetailPreloadCache.take("other", "flagA", "u1"))
        assertNull(DetailPreloadCache.take("src", "flagA", "u2"))
        assertTrue(DetailPreloadCache.take("src", "flagA", "u1") != null)
    }

    @Test
    fun resultWithoutUrlIsNotCached() {
        DetailPreloadCache.put("src", "flag", "u", JSONObject().put("code", 0))
        assertNull(DetailPreloadCache.take("src", "flag", "u"))
        DetailPreloadCache.put("src", "flag", "u", null)
        assertNull(DetailPreloadCache.take("src", "flag", "u"))
    }

    @Test
    fun isPlayableChecksUrlOnly() {
        assertTrue(DetailPreloadCache.isPlayable(playable()))
        assertEquals(false, DetailPreloadCache.isPlayable(null))
        assertEquals(false, DetailPreloadCache.isPlayable(JSONObject().put("url", "")))
    }
}
