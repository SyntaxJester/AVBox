package com.github.tvbox.osc.player

import com.github.tvbox.osc.util.HawkConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 解析接口：只对「网页地址」动手，能直接播的媒体地址一律不碰。 */
class WebPageResolverTest {

    @Test
    fun plainPlayerPageIsWebPage() {
        assertTrue(WebPageResolver.looksLikeWebPage("https://www.example.com/play/12345.html"))
        assertTrue(WebPageResolver.looksLikeWebPage("https://www.example.com/show?id=88"))
    }

    @Test
    fun mediaUrlsAreNotWebPages() {
        assertFalse(WebPageResolver.looksLikeWebPage("https://cdn.example.com/a/index.m3u8"))
        assertFalse(WebPageResolver.looksLikeWebPage("https://cdn.example.com/a/movie.mp4"))
        assertFalse(WebPageResolver.looksLikeWebPage("https://cdn.example.com/a/movie.mp4?sign=abc"))
        assertFalse(WebPageResolver.looksLikeWebPage("https://cdn.example.com/live.m3u8?token=1"))
        assertFalse(WebPageResolver.looksLikeWebPage("https://cdn.example.com/a/index.mpd"))
        assertFalse(WebPageResolver.looksLikeWebPage("https://cdn.example.com/a/stream.flv"))
    }

    @Test
    fun nonHttpSchemesAreIgnored() {
        assertFalse(WebPageResolver.looksLikeWebPage("rtmp://live.example.com/app"))
        assertFalse(WebPageResolver.looksLikeWebPage("data:application/dash+xml;base64,AAA"))
        assertFalse(WebPageResolver.looksLikeWebPage(null))
        assertFalse(WebPageResolver.looksLikeWebPage(""))
        assertFalse(WebPageResolver.looksLikeWebPage("/local/path/file.mp4"))
    }

    @Test
    fun switchDefaultsOn() {
        assertTrue(HawkConfig.WEB_PARSE_ENABLED_DEFAULT)
    }
}
