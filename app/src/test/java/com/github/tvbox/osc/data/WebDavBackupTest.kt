package com.github.tvbox.osc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** WebDAV 备份的地址规范化与快照内容摘要。 */
class WebDavBackupTest {

    @Test
    fun endpointGetsSchemeAndTrailingSlash() {
        assertEquals("https://dav.example.com/", WebDavClient.normalize("dav.example.com"))
        assertEquals("https://dav.example.com/x/", WebDavClient.normalize("https://dav.example.com/x"))
        assertEquals("http://127.0.0.1:8080/dav/", WebDavClient.normalize(" http://127.0.0.1:8080/dav/ "))
    }

    @Test
    fun emptyEndpointStaysEmpty() {
        assertEquals("", WebDavClient.normalize("   "))
    }

    @Test
    fun payloadCountsEverySection() {
        val payload = WebDavBackup.Payload(
            collects = listOf(
                WebDavBackup.CollectItem(vodId = "1"),
                WebDavBackup.CollectItem(vodId = "2"),
            ),
            history = listOf(WebDavBackup.HistoryItem(vodId = "1")),
            follows = listOf(WebDavBackup.FollowItem(vodId = "1")),
        )
        val text = payload.countText()
        assertTrue(text.contains("收藏 2"))
        assertTrue(text.contains("历史 1"))
        assertTrue(text.contains("追更 1"))
    }

    @Test
    fun payloadToleratesMissingSections() {
        val payload = WebDavBackup.Payload()
        assertTrue(payload.countText().contains("收藏 0"))
        assertFalse(payload.countText().isEmpty())
    }
}
