package com.github.tvbox.osc.player.badge

import java.security.MessageDigest

/**
 * 一条媒体徽章订阅（对应 Arcane 的 BadgePack）。
 *
 * source 就是那条 HTTPS 徽章包链接：规则在线拉取并缓存，配图可以整包下载到本地离线目录。
 * 应用里不再内置任何图片，也不再内置 raw 规则包，一切都走订阅。
 */
data class BadgeSubscription(
    val id: String,
    val name: String,
    val source: String,
) {
    val isRemote: Boolean get() = source.startsWith("http://") || source.startsWith("https://")
}

/**
 * 订阅目录：首次使用预置的 5 条在线徽章包。
 *
 * 这 5 条是社区在用的那几套（心月 / Streambridge / 西京 / Xperience / Nuvio Liquid），
 * 规则在线拉取、配图可整包下载到本地，解析格式是标准的 groups + filters + imageURL。
 * 用户自己加的订阅会追加在后面，存在本地最多的地方，不随版本更新丢失。
 */
object BadgeSubscriptions {

    private val HEX = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f')

    val PRESET: List<BadgeSubscription> = listOf(
        remote("https://media-badges.app.workbuddy.host/xinyue4capyplayer.json", "心月 · xinyue4capyplayer"),
        remote("https://streambridge-studio-markers.vercel.app/badges-noframe.json", "Streambridge · noframe"),
        remote("https://raw.githubusercontent.com/zxxlxj/rex-m/main/xijing-club/pppboom.json", "西京 · pppboom"),
        remote("https://xperience-app.com/badges/ab7a447b-7858-4acf-a192-592a769426ef.json", "Xperience · elite"),
        remote("https://raw.githubusercontent.com/jyotiprakash101/nuvio-badge-kit/main/liquid.json", "Nuvio · Liquid"),
    )

    fun all(): List<BadgeSubscription> = PRESET

    /** 默认选中第一条在线订阅（有配图）。 */
    fun defaultSelectedId(): String = PRESET.first().id

    /** 订阅 id 由链接推导，同一个链接重复添加会覆盖而不是重复出现。 */
    fun idOf(url: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(url.trim().toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(16)
        sb.append('u')
        for (i in 0 until 7) {
            val v = digest[i].toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    private fun remote(url: String, name: String) = BadgeSubscription(idOf(url), name, url)
}
