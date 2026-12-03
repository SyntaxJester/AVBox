package com.github.tvbox.osc.player.danmu

import android.content.Context
import android.text.TextUtils
import com.github.tvbox.osc.base.App
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 弹幕接口。照 Yumilo 的做法：接口是弹弹play 兼容协议，
 * 换源就是换一个「服务根地址」，内置两条（弹弹play 官方 / Yumilo），也能自己加。
 *
 * 用到的两个接口：
 *  - GET {base}/api/v2/search/episodes?anime=片名&episode=集数&v2=true
 *  - GET {base}/api/v2/comment/{episodeId}?withRelated=true&chConvert=1
 */
data class DanmakuProvider(
    val id: String,
    val name: String,
    val baseUrl: String,
    val appId: String = "",
    val appSecret: String = "",
    val builtIn: Boolean = false,
)

data class DanmakuEpisode(
    val episodeId: String,
    val animeTitle: String,
    val episodeTitle: String,
) {
    val label: String
        get() = if (episodeTitle.isBlank()) animeTitle else "$animeTitle · $episodeTitle"
}

object DanmakuProviders {

    val DANDAN = DanmakuProvider("dandan", "弹弹play", "https://api.dandanplay.net", builtIn = true)
    val YUMILO = DanmakuProvider("yumilo", "Yumilo 弹幕", "https://danmu.yumilo.tech/nb", builtIn = true)

    private const val KEY_CURRENT = "providerId"
    private const val KEY_CUSTOM = "customProviders"

    private val prefs
        get() = App.getInstance()?.getSharedPreferences(DanmakuPrefs.SP_NAME, Context.MODE_PRIVATE)

    fun all(): List<DanmakuProvider> = listOf(DANDAN, YUMILO) + custom()

    fun custom(): List<DanmakuProvider> {
        val raw = prefs?.getString(KEY_CUSTOM, "") ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = obj.optString("url")
                if (url.isBlank()) return@mapNotNull null
                DanmakuProvider(
                    id = obj.optString("id"),
                    name = obj.optString("name").ifBlank { "自定义" },
                    baseUrl = url,
                    appId = obj.optString("appId"),
                    appSecret = obj.optString("appSecret"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun current(): DanmakuProvider {
        val id = prefs?.getString(KEY_CURRENT, "") ?: ""
        return all().firstOrNull { it.id == id } ?: YUMILO
    }

    fun select(id: String) {
        prefs?.edit()?.putString(KEY_CURRENT, id)?.apply()
    }

    fun addCustom(name: String, url: String, appId: String, appSecret: String): DanmakuProvider? {
        val base = url.trim().trimEnd('/')
        if (base.isEmpty() || !(base.startsWith("http://") || base.startsWith("https://"))) return null
        val provider = DanmakuProvider(
            id = "custom-" + base.hashCode().toUInt().toString(16),
            name = name.trim().ifBlank { "自定义" },
            baseUrl = base,
            appId = appId.trim(),
            appSecret = appSecret.trim(),
        )
        val list = custom().filterNot { it.id == provider.id } + provider
        save(list)
        return provider
    }

    fun removeCustom(id: String) {
        save(custom().filterNot { it.id == id })
        if (current().id == id) select(YUMILO.id)
    }

    private fun save(list: List<DanmakuProvider>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("url", p.baseUrl)
                    .put("appId", p.appId)
                    .put("appSecret", p.appSecret)
            )
        }
        prefs?.edit()?.putString(KEY_CUSTOM, arr.toString())?.apply()
    }
}

object DanmakuSource {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** 片名 + 集数搜索，返回候选剧集。 */
    fun search(name: String?, episode: String?, provider: DanmakuProvider = DanmakuProviders.current()): List<DanmakuEpisode> {
        val keyword = name?.trim().orEmpty()
        if (keyword.length < 2) return emptyList()
        val url = StringBuilder(baseOf(provider))
            .append("/api/v2/search/episodes")
            .append("?anime=").append(enc(keyword))
            .append("&v2=true")
        val ep = episode?.trim().orEmpty()
        if (ep.isNotEmpty()) url.append("&episode=").append(enc(ep))
        val body = runCatching { get(url.toString(), provider) }.getOrNull() ?: return emptyList()
        return runCatching { parseSearch(body) }.getOrDefault(emptyList())
    }

    /** 取某一集的弹幕，转成 B 站 XML 交给现有解析器。 */
    fun load(episodeId: String, provider: DanmakuProvider = DanmakuProviders.current()): String? {
        if (episodeId.isBlank()) return null
        val url = baseOf(provider) + "/api/v2/comment/" + enc(episodeId) +
            "?withRelated=true&chConvert=1"
        val body = runCatching { get(url, provider) }.getOrNull() ?: return null
        return runCatching { toXml(body) }.getOrNull()
    }

    /** 自动匹配：搜到第一条就直接拉弹幕。 */
    fun autoMatch(name: String?, episode: String?, provider: DanmakuProvider = DanmakuProviders.current()): String? {
        val hit = search(name, episode, provider).firstOrNull() ?: return null
        return load(hit.episodeId, provider)
    }

    private fun parseSearch(body: String): List<DanmakuEpisode> {
        val root = JSONObject(body)
        val animes = root.optJSONArray("animes") ?: return emptyList()
        val out = ArrayList<DanmakuEpisode>()
        for (i in 0 until animes.length()) {
            val anime = animes.optJSONObject(i) ?: continue
            val title = anime.optString("animeTitle")
            val episodes = anime.optJSONArray("episodes") ?: continue
            for (j in 0 until episodes.length()) {
                val ep = episodes.optJSONObject(j) ?: continue
                val id = ep.optString("episodeId")
                if (id.isBlank()) continue
                out.add(DanmakuEpisode(id, title, ep.optString("episodeTitle")))
            }
        }
        return out
    }

    private fun toXml(body: String): String {
        val root = JSONObject(body)
        val comments = root.optJSONArray("comments") ?: JSONArray()
        val sb = StringBuilder(comments.length() * 48 + 32)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><i><chatserver>danmaku</chatserver>")
        for (i in 0 until comments.length()) {
            val item = comments.optJSONObject(i) ?: continue
            val p = item.optString("p")
            val m = item.optString("m")
            if (p.isBlank() || m.isBlank()) continue
            sb.append("<d p=\"").append(p.replace("\"", "")).append("\">")
            sb.append(escapeXml(m)).append("</d>")
        }
        sb.append("</i>")
        return sb.toString()
    }

    private fun escapeXml(text: String): String {
        val sb = StringBuilder(text.length + 8)
        for (ch in text) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun baseOf(provider: DanmakuProvider): String {
        var base = provider.baseUrl.trim().trimEnd('/')
        if (base.endsWith("/api/v2")) base = base.removeSuffix("/api/v2")
        return base
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun get(url: String, provider: DanmakuProvider): String? {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", "AVBox")
            .header("Accept", "application/json")
        if (provider.appId.isNotBlank()) {
            builder.header("X-AppId", provider.appId)
            builder.header("X-Timestamp", (System.currentTimeMillis() / 1000).toString())
        }
        val response = client.newCall(builder.build()).execute()
        response.use {
            if (!it.isSuccessful) return null
            val body = it.body?.string() ?: return null
            if (TextUtils.isEmpty(body)) return null
            return body
        }
    }
}
