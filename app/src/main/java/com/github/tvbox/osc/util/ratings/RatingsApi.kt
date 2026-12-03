package com.github.tvbox.osc.util.ratings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.math.BigDecimal
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 影视评分，照 Yumilo 的实现搬过来。
 *
 * 关键点（和原版一致，别改）：
 *  - 只有一个数据源：MDBList。地址 `https://api.mdblist.com/{provider}/{type}/{id}/?apikey=`
 *  - IMDb / TMDB / 烂番茄 / Letterboxd / Trakt / Metacritic 六家分数都在同一次响应的
 *    `ratings` 数组里，Trakt 只是其中一项，不存在单独去 trakt.tv 拉分的做法
 *  - 解析规则：`source` 小写后跟六家对号入座，同源只取第一条；
 *    `value` 里带 `%` 的直接当百分比，否则读 `score` 当百分制，输出成 `N%` / `N/100`
 *  - 请求：不跟随重定向、失败不重试、连接 6s / 读 10s / 整call 12s
 *  - 限流：429 读 `Retry-After` 与 `X-RateLimit-Reset`
 */
object RatingsApi {

    private const val BASE = "https://api.mdblist.com/"

    /** 六家评分来源，顺序就是详情页的显示顺序。 */
    enum class Platform(val source: String, val label: String) {
        IMDB("imdb", "IMDb"),
        TMDB("tmdb", "TMDB"),
        TOMATOES("tomatoes", "烂番茄"),
        LETTERBOXD("letterboxd", "Letterboxd"),
        TRAKT("trakt", "Trakt"),
        METACRITIC("metacritic", "Metacritic"),
    }

    /** value 已经是成品文案（`81%` 或 `78/100`），展示层直接用。 */
    data class Rating(val platform: Platform, val value: String)

    /** provider 是 tmdb/imdb，type 是 movie/show。 */
    data class MediaId(val provider: String, val type: String, val id: String) {
        val key: String get() = "$provider:$type:$id"
    }

    class Failure(val code: Int, message: String) : Exception(message)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    /** 拉一次评分。网络错误抛 [Failure]，调用方按缓存兜底。 */
    suspend fun ratings(apiKey: String, media: MediaId): List<Rating> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext emptyList()
        parse(request(apiKey, media))
    }

    private fun request(apiKey: String, media: MediaId): JSONObject {
        val url = BASE.toHttpUrl().newBuilder()
            .addPathSegments("${media.provider}/${media.type}/${media.id}/")
            .addQueryParameter("apikey", apiKey)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            val code = response.code
            val body = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
            if (code in 200..299) {
                if (body.isBlank()) throw Failure(code, "MDBList 返回空响应")
                return runCatching { JSONObject(body) }.getOrElse {
                    throw Failure(code, "MDBList 返回的数据不完整")
                }
            }
            if (code == 429) {
                val retryAfter = response.header("Retry-After")
                val reset = response.header("X-RateLimit-Reset")
                val wait = retryAfter?.trim()?.toLongOrNull() ?: 0L
                val message = when {
                    wait > 0 -> "MDBList 请求太频繁，${wait} 秒后再试"
                    !reset.isNullOrBlank() -> "MDBList 请求太频繁，稍后再试"
                    else -> "MDBList 请求太频繁，稍后再试"
                }
                throw Failure(code, message)
            }
            val detail = runCatching {
                val obj = JSONObject(body)
                obj.optString("error").ifBlank { obj.optString("response") }
            }.getOrNull()
            throw Failure(code, detail?.takeIf { it.isNotBlank() } ?: "MDBList 请求失败（$code）")
        }
    }

    /**
     * 没有 TMDB 详情时（没配 TMDB Key / 没匹配到），用片名直接在 MDBList 里搜编号。
     * 原来评分完全依赖 TMDB 详情，没配 TMDB Key 就一次请求都不发——这就是「填了
     * MDBList Key 也不出分」的直接原因，这里补上兜底。
     */
    suspend fun search(apiKey: String, title: String, year: Int, isTv: Boolean): MediaId? =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank() || title.isBlank()) return@withContext null
            val type = if (isTv) "show" else "movie"
            val url = BASE.toHttpUrl().newBuilder()
                .addPathSegments("search/$type")
                .addQueryParameter("query", title.trim())
                .addQueryParameter("limit", "6")
                .addQueryParameter("apikey", apiKey)
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()
            val array = runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    org.json.JSONArray(response.body?.string().orEmpty())
                }
            }.getOrNull() ?: return@withContext null

            var best: MediaId? = null
            var bestScore = Double.NEGATIVE_INFINITY
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val ids = item.optJSONObject("ids")
                val tmdb = item.optInt("tmdb_id", 0)
                    .takeIf { it > 0 }
                    ?: ids?.optInt("tmdb", 0)?.takeIf { it > 0 }
                    ?: item.optInt("tmdb", 0).takeIf { it > 0 }
                val imdb = item.optString("imdb_id").ifBlank { ids?.optString("imdb").orEmpty() }.trim()
                val media = when {
                    tmdb != null -> MediaId("tmdb", type, tmdb.toString())
                    imdb.matches(Regex("tt[0-9]{5,12}")) -> MediaId("imdb", type, imdb)
                    else -> continue
                }
                val name = item.optString("title").ifBlank { item.optString("name") }
                val hitYear = item.optInt("year", 0)
                    .takeIf { it > 0 }
                    ?: item.optInt("release_year", 0)
                val score = similarity(name, title) +
                    if (year > 0 && hitYear > 0) {
                        if (hitYear == year) 30.0 else if (Math.abs(hitYear - year) == 1) 12.0 else -20.0
                    } else 0.0
                if (score > bestScore) {
                    bestScore = score
                    best = media
                }
            }
            best
        }

    private fun similarity(candidate: String, query: String): Double {
        val a = candidate.lowercase(Locale.ROOT).replace(Regex("[\\s\\p{Punct}]+"), "")
        val b = query.lowercase(Locale.ROOT).replace(Regex("[\\s\\p{Punct}]+"), "")
        if (a.isEmpty() || b.isEmpty()) return 0.0
        return when {
            a == b -> 60.0
            a.startsWith(b) || b.startsWith(a) -> 45.0
            a.contains(b) || b.contains(a) -> 30.0
            else -> 0.0
        }
    }

    /** 解析 `ratings` 数组，照原版：同源只取一条，最后按六家固定顺序输出。 */
    fun parse(json: JSONObject): List<Rating> {
        val array = json.optJSONArray("ratings") ?: return emptyList()
        val picked = LinkedHashMap<Platform, Rating>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val source = item.optString("source").lowercase(Locale.ROOT)
            val platform = Platform.values().firstOrNull { it.source == source } ?: continue
            if (picked.containsKey(platform)) continue
            val text = formatValue(item) ?: continue
            picked[platform] = Rating(platform, text)
        }
        return Platform.values().mapNotNull { picked[it] }
    }

    private fun formatValue(item: JSONObject): String? {
        val raw = item.opt("value")
            ?.takeUnless { it == JSONObject.NULL }
            ?.toString()
            ?.trim()
            .orEmpty()
        val percentNumber = raw.removeSuffix("%").toDoubleOrNull()
            ?.takeIf { it >= 0.0 && it <= 100.0 }
        if (percentNumber != null) {
            val text = plain(percentNumber)
            return if (raw.endsWith("%")) "$text%" else text
        }
        val score = item.optDouble("score", Double.NaN)
        if (score.isNaN() || score <= 0.0 || score > 100.0) return null
        return plain(score) + "/100"
    }

    /** 去掉多余的零：81.0 → "81"，8.50 → "8.5"。 */
    private fun plain(value: Double): String {
        val decimal = BigDecimal.valueOf(value)
        return if (decimal.signum() == 0) BigDecimal.ZERO.toPlainString() else decimal.stripTrailingZeros().toPlainString()
    }
}
