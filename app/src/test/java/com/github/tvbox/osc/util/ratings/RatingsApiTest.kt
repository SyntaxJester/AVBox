package com.github.tvbox.osc.util.ratings

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 评分解析的回归测试，规则照 Yumilo：
 *  - source 对号入座六家，同源只取第一条
 *  - value 带 % 的原样带 %，value 是数字的去掉多余零
 *  - value 缺失/解析不出时退到 score，输出 N/100
 *  - 最终顺序固定：IMDb、TMDB、烂番茄、Letterboxd、Trakt、Metacritic
 *
 * 走 Robolectric 是因为纯 JVM 单测里的 org.json 是空壳（returnDefaultValues），
 * optJSONArray 永远拿不到东西，测了也白测。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RatingsApiTest {

    private fun parse(json: String) = RatingsApi.parse(JSONObject(json))

    @Test
    fun parsesAllSixSourcesInOrder() {
        val list = parse(
            """
            {"ratings":[
              {"source":"metacritic","value":"74%"},
              {"source":"letterboxd","value":"4.1"},
              {"source":"trakt","value":"79%"},
              {"source":"tmdb","value":"81%"},
              {"source":"imdb","value":null,"score":85},
              {"source":"tomatoes","value":"92%"}
            ]}
            """.trimIndent()
        )
        assertEquals(6, list.size)
        assertEquals(
            listOf("IMDb", "TMDB", "烂番茄", "Letterboxd", "Trakt", "Metacritic"),
            list.map { it.platform.label },
        )
        assertEquals("85/100", list[0].value)
        assertEquals("92%", list[2].value)
        assertEquals("4.1", list[3].value)
        assertEquals("79%", list[4].value)
    }

    @Test
    fun keepsFirstValueOfDuplicateSource() {
        val list = parse("""{"ratings":[{"source":"imdb","value":"7.7%"},{"source":"imdb","value":"9.9%"}]}""")
        assertEquals(1, list.size)
        assertEquals("7.7%", list[0].value)
    }

    @Test
    fun fallsBackToScoreWhenValueMissing() {
        val list = parse("""{"ratings":[{"source":"tmdb","score":78}]}""")
        assertEquals(1, list.size)
        assertEquals("78/100", list[0].value)
    }

    @Test
    fun ignoresUnknownSourceAndInvalidNumbers() {
        val list = parse(
            """{"ratings":[
              {"source":"rogerebert","value":"90%"},
              {"source":"imdb","value":"abc"},
              {"source":"tmdb","value":"150%"},
              {"source":"trakt","score":0}
            ]}"""
        )
        assertTrue(list.isEmpty())
    }

    @Test
    fun trimsTrailingZeros() {
        val list = parse("""{"ratings":[{"source":"imdb","value":"8.50"},{"source":"tmdb","value":"7.0%"}]}""")
        assertEquals("8.5", list[0].value)
        assertEquals("7%", list[1].value)
    }

    @Test
    fun emptyAndBrokenPayloadsGiveEmptyList() {
        assertTrue(parse("""{}""").isEmpty())
        assertTrue(parse("""{"ratings":"oops"}""").isEmpty())
        assertTrue(parse("""{"ratings":[]}""").isEmpty())
    }

    @Test
    fun mediaIdKeyUsesProviderAndType() {
        val media = RatingsApi.MediaId("tmdb", "show", "12345")
        assertEquals("tmdb:show:12345", media.key)
    }
}
