package com.github.tvbox.osc.util.ratings

import android.content.Context
import com.github.tvbox.osc.util.LOG
import com.github.tvbox.osc.util.TmdbApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * 评分总调度：把 MDBList 和 Trakt 两条线并起来，并且**不再要求先有 TMDB 详情**。
 *
 * 上一版的问题：评分入口直接从 TMDB 详情里取 id，TMDB 开关没开 / 没填 Key /
 * 片名没匹配上，detail 就是 null，评分一次请求都不会发出去——用户填了 MDBList
 * Key 也只看到空白。
 *
 * 现在按这个顺序找编号：TMDB 详情（有就用）→ 本地搜索缓存 → Trakt 搜索（片名）
 * → MDBList 搜索（片名）。找到就能出分。
 */
object RatingsRepository {

    data class Outcome(
        val ratings: List<RatingsApi.Rating>,
        val notice: String = "",
    )

    private const val PREF = "ratings_search_v1"

    suspend fun load(
        context: Context,
        title: String?,
        altTitle: String?,
        year: Int,
        detail: TmdbApi.TmdbDetail?,
        mdblistEnabled: Boolean,
        mdblistKey: String,
        traktEnabled: Boolean,
    ): Outcome = coroutineScope {
        val names = nameCandidates(title, altTitle)
        val isTv = detail?.mediaType == TmdbApi.MEDIA_TV

        // 1. 先看 TMDB 详情里有没有现成编号
        var media = mediaOf(detail)
        var hit: TraktRatingApi.Hit? = null

        // 2. 没有就靠片名找
        if (media == null || media.provider == "imdb") {
            val cached = readSearchCache(context, names, year)
            if (cached != null) {
                media = media ?: cached.first
                hit = cached.second
            }
        }

        if (media == null && names.isNotEmpty()) {
            for (name in names) {
                val found = runCatching {
                    TraktRatingApi.search(name, year, TraktAuth.token(context))
                }.getOrNull()
                if (found != null) {
                    hit = found
                    media = if (found.imdb.isNotBlank()) {
                        RatingsApi.MediaId("imdb", if (found.isTv) "show" else "movie", found.imdb)
                    } else if (found.tmdb > 0) {
                        RatingsApi.MediaId("tmdb", if (found.isTv) "show" else "movie", found.tmdb.toString())
                    } else null
                    writeSearchCache(context, names, year, media, found)
                    break
                }
            }
        }

        if (media == null && names.isNotEmpty() && mdblistEnabled && mdblistKey.isNotBlank()) {
            for (name in names) {
                val found = runCatching {
                    RatingsApi.search(mdblistKey, name, year, isTv)
                }.getOrNull()
                if (found != null) {
                    media = found
                    writeSearchCache(context, names, year, found, null)
                    break
                }
            }
        }

        // 3. 两条线并发取分
        val mdbTask = if (mdblistEnabled && mdblistKey.isNotBlank() && media != null) {
            async { runCatching { RatingsApi.ratings(mdblistKey, media!!) } }
        } else null
        val traktTask = if (traktEnabled) {
            async {
                runCatching {
                    val target = hit
                    if (target != null) {
                        TraktRatingApi.rating(target, TraktAuth.token(context))
                    } else {
                        // 只有编号没有搜索结果时，用片名再搜一次拿 Trakt 编号
                        val name = names.firstOrNull()
                        if (name.isNullOrBlank()) null else {
                            val fresh = TraktRatingApi.search(name, year, TraktAuth.token(context))
                            if (fresh == null) null else TraktRatingApi.rating(fresh, TraktAuth.token(context))
                        }
                    }
                }
            }
        } else null

        val mdbResult = mdbTask?.await()
        val mdbList = mdbResult?.getOrNull().orEmpty()
        val mdbError = mdbResult?.exceptionOrNull()

        val trakt = traktTask?.await()?.getOrNull()

        val merged = merge(mdbList, trakt)

        val notice = when {
            merged.isNotEmpty() -> ""
            mdbError is RatingsApi.Failure && mdbError.code == 401 -> "MDBList Key 无效"
            mdbError is RatingsApi.Failure && mdbError.code == 403 -> "MDBList 拒绝访问"
            mdbError is RatingsApi.Failure && mdbError.code == 429 -> "MDBList 请求额度用完"
            mdbError is RatingsApi.Failure && mdbError.code == 404 -> "MDBList 没这部片的数据"
            mdbError != null -> "MDBList 连不上"
            else -> ""
        }
        if (merged.isNotEmpty()) {
            LOG.i("echo-ratings ok source=${media?.key} count=${merged.size}")
        } else {
            LOG.i("echo-ratings empty title=${title} media=${media?.key} err=${mdbError?.message} trakt=${trakt?.value}")
        }
        Outcome(merged, notice)
    }

    internal fun merge(
        mdbList: List<RatingsApi.Rating>,
        trakt: RatingsApi.Rating?,
    ): List<RatingsApi.Rating> {
        if (mdbList.isEmpty() && trakt == null) return emptyList()
        if (trakt == null) return mdbList
        if (mdbList.any { it.platform == RatingsApi.Platform.TRAKT }) return mdbList
        // Trakt 排在 Letterboxd 后面，和六家原本的顺序对齐
        val out = ArrayList<RatingsApi.Rating>(mdbList.size + 1)
        var inserted = false
        for (rating in mdbList) {
            if (!inserted && rating.platform == RatingsApi.Platform.METACRITIC) {
                out.add(trakt)
                inserted = true
            }
            out.add(rating)
        }
        if (!inserted) out.add(trakt)
        return out
    }

    private fun mediaOf(detail: TmdbApi.TmdbDetail?): RatingsApi.MediaId? {
        if (detail == null) return null
        val type = if (detail.mediaType == TmdbApi.MEDIA_TV) "show" else "movie"
        if (detail.id > 0) return RatingsApi.MediaId("tmdb", type, detail.id.toString())
        val imdb = detail.imdbId?.trim().orEmpty()
        if (imdb.matches(Regex("tt[0-9]{5,12}"))) {
            return RatingsApi.MediaId("imdb", type, imdb)
        }
        return null
    }

    private fun nameCandidates(title: String?, altTitle: String?): List<String> {
        val out = LinkedHashSet<String>()
        title?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        altTitle?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        return out.toList()
    }

    // ------------------------------------------------------------ 搜索缓存

    private fun cacheKey(names: List<String>, year: Int): String? {
        val name = names.firstOrNull() ?: return null
        return (name + "|" + year).lowercase()
    }

    private fun readSearchCache(
        context: Context,
        names: List<String>,
        year: Int,
    ): Pair<RatingsApi.MediaId?, TraktRatingApi.Hit?>? {
        val key = cacheKey(names, year) ?: return null
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(key, null) ?: return null
        return runCatching {
            val parts = raw.split("\u0001")
            val provider = parts.getOrNull(0).orEmpty()
            val type = parts.getOrNull(1).orEmpty()
            val id = parts.getOrNull(2).orEmpty()
            val imdb = parts.getOrNull(3).orEmpty()
            val tmdb = parts.getOrNull(4)?.toIntOrNull() ?: 0
            val title = parts.getOrNull(5).orEmpty()
            val hitYear = parts.getOrNull(6)?.toIntOrNull() ?: 0
            val isTv = parts.getOrNull(7) == "1"
            val media = if (provider.isNotBlank() && type.isNotBlank() && id.isNotBlank()) {
                RatingsApi.MediaId(provider, type, id)
            } else null
            val hit = if (imdb.isNotBlank() || tmdb > 0) {
                TraktRatingApi.Hit(imdb, tmdb, title, hitYear, isTv)
            } else null
            if (media == null && hit == null) null else media to hit
        }.getOrNull()
    }

    private fun writeSearchCache(
        context: Context,
        names: List<String>,
        year: Int,
        media: RatingsApi.MediaId?,
        hit: TraktRatingApi.Hit?,
    ) {
        val key = cacheKey(names, year) ?: return
        val payload = listOf(
            media?.provider.orEmpty(),
            media?.type.orEmpty(),
            media?.id.orEmpty(),
            hit?.imdb.orEmpty(),
            hit?.tmdb?.toString().orEmpty(),
            hit?.title.orEmpty(),
            hit?.year?.toString().orEmpty(),
            if (hit?.isTv == true) "1" else "0",
        ).joinToString("\u0001")
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(key, payload).apply()
    }
}
