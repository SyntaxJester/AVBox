package com.github.tvbox.osc.util.ratings

import com.github.tvbox.osc.util.LOG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Trakt 的评分通道，照 Yumilo 用的那个 Trakt 应用走。
 *
 * Trakt 的分数是公开数据（`/movies/{id}/ratings`），不需要用户登录；
 * 绑定账号只是把请求带上 Bearer token（限流更宽、以后同步也用得上）。
 *
 * 这里不依赖 TMDB：先 `/search/movie|show` 用片名搜到 imdb / tmdb 编号，
 * 再拿编号取分。这样即使用户没配 TMDB Key，Trakt 分也能出来。
 */
object TraktRatingApi {

    private const val BASE = "https://api.trakt.tv"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    data class Hit(
        val imdb: String,
        val tmdb: Int,
        val title: String,
        val year: Int,
        val isTv: Boolean,
    )

    /** 用片名在 Trakt 里找片。电影和剧集都搜一遍，挑最像的。 */
    suspend fun search(title: String, year: Int, token: String? = null): Hit? = withContext(Dispatchers.IO) {
        val query = title.trim()
        if (query.isEmpty()) return@withContext null
        val candidates = ArrayList<Hit>()
        for (isTv in booleanArrayOf(false, true)) {
            runCatching { searchType(query, year, isTv, token) }.getOrDefault(emptyList<Hit>()).forEach {
                candidates.add(it)
            }
        }
        candidates
            .sortedWith(
                compareByDescending<Hit> { score(it, query, year) }
                    .thenByDescending { it.imdb.isNotBlank() },
            )
            .firstOrNull()
    }

    private fun searchType(query: String, year: Int, isTv: Boolean, token: String?): List<Hit> {
        val type = if (isTv) "show" else "movie"
        val url = BASE.toHttpUrl().newBuilder()
            .addPathSegments("search/$type")
            .addQueryParameter("query", query)
            .addQueryParameter("limit", "6")
            .apply { if (year > 0) addQueryParameter("years", "$year,${year + 1},${year - 1}") }
            .build()
        val array = getJsonArray(url.toString(), token) ?: return emptyList()
        val out = ArrayList<Hit>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val media = item.optJSONObject(type) ?: continue
            val ids = media.optJSONObject("ids") ?: continue
            val imdb = ids.optString("imdb").trim()
            val tmdb = ids.optInt("tmdb", 0)
            if (imdb.isBlank() && tmdb <= 0) continue
            out.add(
                Hit(
                    imdb = imdb,
                    tmdb = tmdb,
                    title = media.optString("title"),
                    year = media.optInt("year", 0),
                    isTv = isTv,
                )
            )
        }
        return out
    }

    /** 取 Trakt 分数，输出成 `8.8/10` 这种成品文案。 */
    suspend fun rating(hit: Hit, token: String? = null): RatingsApi.Rating? = withContext(Dispatchers.IO) {
        val type = if (hit.isTv) "shows" else "movies"
        val id = when {
            hit.imdb.isNotBlank() -> hit.imdb
            hit.tmdb > 0 -> "tmdb-${hit.tmdb}"
            else -> return@withContext null
        }
        val json = getJson(url = "$BASE/$type/$id/ratings", token = token) ?: return@withContext null
        val value = json.optDouble("rating", Double.NaN)
        val votes = json.optInt("votes", 0)
        if (value.isNaN() || value <= 0.0 || votes < 1) return@withContext null
        RatingsApi.Rating(RatingsApi.Platform.TRAKT, format(value))
    }

    private fun format(value: Double): String {
        val rounded = Math.round(value * 10.0) / 10.0
        val text = if (rounded == Math.floor(rounded)) rounded.toInt().toString() else rounded.toString()
        return "$text/10"
    }

    internal fun score(hit: Hit, query: String, year: Int): Double {
        val a = normalize(hit.title)
        val b = normalize(query)
        var score = when {
            a == b -> 60.0
            a.startsWith(b) || b.startsWith(a) -> 45.0
            a.contains(b) || b.contains(a) -> 30.0
            else -> 0.0
        }
        if (a.isEmpty() || b.isEmpty()) score = 0.0
        if (year > 0 && hit.year > 0) {
            score += when ((hit.year - year).let { if (it < 0) -it else it }) {
                0 -> 30.0
                1 -> 12.0
                else -> -20.0
            }
        }
        return score
    }

    internal fun normalize(text: String): String = text.lowercase(Locale.ROOT)
        .replace(Regex("[\\s\\p{Punct}]+"), "")
        .replace("第", "")

    private fun getJson(url: String, token: String?): JSONObject? {
        return runCatching {
            client.newCall(request(url, token)).execute().use { response ->
                if (!response.isSuccessful) {
                    LOG.i("echo-trakt ${response.code} $url")
                    return@use null
                }
                JSONObject(response.body?.string().orEmpty())
            }
        }.onFailure { LOG.e("echo-trakt " + it.message) }.getOrNull()
    }

    private fun getJsonArray(url: String, token: String?): JSONArray? {
        return runCatching {
            client.newCall(request(url, token)).execute().use { response ->
                if (!response.isSuccessful) {
                    LOG.i("echo-trakt ${response.code} $url")
                    return@use null
                }
                JSONArray(response.body?.string().orEmpty())
            }
        }.onFailure { LOG.e("echo-trakt " + it.message) }.getOrNull()
    }

    private fun request(url: String, token: String?): Request =
        Request.Builder()
            .url(url)
            .header("trakt-api-version", "2")
            .header("trakt-api-key", TraktAuth.CLIENT_ID)
            .apply { if (!token.isNullOrBlank()) header("Authorization", "Bearer $token") }
            .build()
}
