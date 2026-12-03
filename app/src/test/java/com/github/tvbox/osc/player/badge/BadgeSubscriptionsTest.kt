package com.github.tvbox.osc.player.badge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 守住订阅目录这条线：
 * 内置图片和内置规则包都不再打包，目录里只剩 5 条在线订阅，
 * 默认选第一条，id 由链接决定、同一链接不会重复出现。
 */
class BadgeSubscriptionsTest {

    @Test
    fun defaultIsFirstOnlinePack() {
        val all = BadgeSubscriptions.all()
        // 只有 5 条在线订阅，一条内置都没有
        assertEquals(5, all.size)
        assertTrue(all.all { it.isRemote })
        assertEquals(BadgeSubscriptions.PRESET.first().id, BadgeSubscriptions.defaultSelectedId())
        assertTrue(all.any { it.id == BadgeSubscriptions.defaultSelectedId() })
    }

    @Test
    fun presetsCoverRequestedSources() {
        val urls = BadgeSubscriptions.PRESET.map { it.source }
        assertEquals(BadgeSubscriptions.PRESET.size, urls.distinct().size)
        assertTrue(urls.any { it.contains("xinyue4capyplayer") })
        assertTrue(urls.any { it.contains("streambridge") })
        assertTrue(urls.any { it.contains("pppboom.json") })
        assertTrue(urls.any { it.contains("xperience-app.com") })
        assertTrue(urls.any { it.contains("nuvio-badge-kit") })
        assertTrue(BadgeSubscriptions.PRESET.all { it.isRemote })
    }

    @Test
    fun idIsStableAndDistinct() {
        val url = "https://example.com/a.json"
        assertEquals(BadgeSubscriptions.idOf(url), BadgeSubscriptions.idOf(url))
        assertEquals(BadgeSubscriptions.idOf(url), BadgeSubscriptions.idOf("  $url  "))
        assertTrue(BadgeSubscriptions.idOf(url) != BadgeSubscriptions.idOf("https://example.com/b.json"))
        assertTrue(BadgeSubscriptions.idOf(url).startsWith("u"))
        assertTrue(BadgeSubscriptions.idOf(url).matches(Regex("u[0-9a-f]{14}")))
    }

    @Test
    fun everyPresetIsRemote() {
        val remote = BadgeSubscriptions.PRESET.first()
        assertTrue(remote.isRemote)
        assertFalse(BadgeSubscription("x", "n", "file:///sdcard/a.json").isRemote)
    }

    @Test
    fun downloadProgressMath() {
        assertEquals(0, BadgeDownloadState(total = 0, processed = 0).percent)
        assertEquals(50, BadgeDownloadState(total = 10, processed = 5).percent)
        assertEquals(100, BadgeDownloadState(total = 10, processed = 10).percent)
    }

    @Test
    fun stateResolvesSelectedSubscription() {
        val subs = BadgeSubscriptions.all()
        val state = BadgePackState(subscriptions = subs, selectedId = subs[2].id)
        assertEquals(subs[2].id, state.selected()?.id)
        assertEquals(null, BadgePackState(subscriptions = subs, selectedId = "none").selected())
    }
}
