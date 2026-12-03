package com.github.tvbox.osc.player

import org.json.JSONObject

/**
 * 详情页预热（照 Arcane 的详情页预取行为）。
 *
 * 详情页一拉到选集，就在后台把「当前选中这一集」的播放地址解析好放进来；
 * 用户点播放时 [com.github.tvbox.osc.sourcedata.PlayLoader] 直接命中，省掉一次整链解析，
 * 观感上就是一点就开。
 *
 * 只缓存解析成功的结果，且有 TTL —— 播放地址带时效，放久了反而会放不出来。
 */
object DetailPreloadCache {

    private const val TTL_MS = 8 * 60 * 1000L

    private const val MAX_ENTRIES = 12

    private class Entry(val json: JSONObject, val at: Long)

    private val entries = object : LinkedHashMap<String, Entry>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_ENTRIES
    }

    private fun keyOf(sourceKey: String?, playFlag: String?, url: String?): String =
        (sourceKey ?: "") + "|" + (playFlag ?: "") + "|" + (url ?: "")

    /** 解析结果里必须有可播地址才值得缓存。 */
    fun isPlayable(json: JSONObject?): Boolean {
        if (json == null) return false
        val url = json.optString("url")
        return url.isNotEmpty()
    }

    @Synchronized
    fun put(sourceKey: String?, playFlag: String?, url: String?, json: JSONObject?) {
        if (!isPlayable(json)) return
        entries[keyOf(sourceKey, playFlag, url)] = Entry(json!!, System.currentTimeMillis())
    }

    /** 取一次即用掉：播放地址只对这一次起播有意义，避免反复拿到同一条过期地址。 */
    @Synchronized
    fun take(sourceKey: String?, playFlag: String?, url: String?): JSONObject? {
        val key = keyOf(sourceKey, playFlag, url)
        val entry = entries.remove(key) ?: return null
        if (System.currentTimeMillis() - entry.at > TTL_MS) return null
        return entry.json
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
