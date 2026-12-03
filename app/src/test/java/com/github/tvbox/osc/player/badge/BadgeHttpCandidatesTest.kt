package com.github.tvbox.osc.player.badge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 徽章网络通道的候选链（不挂代理也能拉到图的关键）。
 *
 * GitHub raw 在国内被 DNS 污染时直连必挂，所以原地址后面必须跟着镜像；
 * 非 GitHub 的普通域名不该被塞镜像（xperience / vercel 这些直连是通的）。
 */
class BadgeHttpCandidatesTest {

    @Test
    fun githubRawHasMirrorsAfterOriginal() {
        val url = "https://raw.githubusercontent.com/jyotiprakash101/nuvio-badge-kit/main/liquid.json"
        val chain = BadgeHttp.candidates(url)
        assertEquals(url, chain.first())
        assertTrue(chain.size >= 3)
        assertTrue(chain.any { it.contains("jsdelivr") })
        assertTrue(chain.any { it.contains("ghfast.top") })
        assertTrue(chain.drop(1).none { it == url })
    }

    @Test
    fun githubBlobRawHasMirrors() {
        val url = "https://github.com/zxxlxj/rex-m/raw/main/xijing-club/pppboom.json"
        val chain = BadgeHttp.candidates(url)
        assertEquals(url, chain.first())
        assertTrue(chain.size >= 3)
    }

    @Test
    fun plainHostsKeepSingleCandidate() {
        val url = "https://streambridge-studio-markers.vercel.app/badges-noframe.json"
        assertEquals(listOf(url), BadgeHttp.candidates(url))
    }

    @Test
    fun nonHttpSourceIsReturnedAsIs() {
        assertEquals(listOf("assets/badges/local.json"), BadgeHttp.candidates(" assets/badges/local.json "))
    }
}
