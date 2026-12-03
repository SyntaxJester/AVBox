package com.github.tvbox.osc.player

import com.github.tvbox.osc.sourcedata.SourceViewModel
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.KV
import com.github.tvbox.osc.util.LOG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * 下一集地址预热。
 *
 * 问题背景：csp（内置源 / 爬虫站点）的每一集，播放地址都得先调一次爬虫 playerContent 才拿到。
 * 一集播完自动续下一集时现调，快的也要一两秒、慢的三五秒，这段时间播放器只能转圈，
 * 用户看到的就是「下一集要等一下」；直链站点因为不用解析，所以看起来是「只有 csp 站卡」。
 *
 * 做法：当前这集一开播，就在后台把下一集的播放地址解析好塞进 [DetailPreloadCache]；
 * 播到快结束时再刷一次（地址有时效）。等真正切过去时 [com.github.tvbox.osc.sourcedata.PlayLoader]
 * 直接命中缓存，整链解析全省，下一集就是立刻起播。
 *
 * 只缓存拿到就直接能播的结果：还要走网页解析（parse / jx）、要嗅探、要本地代理的，
 * 缓存了也没用，直接放弃，交给正常链路。
 */
class NextEpisodePrewarm {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var viewModel: SourceViewModel? = null

    private var collectJob: Job? = null

    private var inFlightKey: String? = null

    private var inFlight: PreloadCoordinator.Snapshot? = null

    private var resolvedKey: String? = null

    private var resolvedAt: Long = 0L

    private fun ensureStarted(): SourceViewModel? {
        viewModel?.let { if (collectJob?.isActive == true) return it }
        val vm = viewModel ?: SourceViewModel().also { viewModel = it }
        collectJob?.cancel()
        collectJob = scope.launch {
            vm.preloadResult.flow.collect { info ->
                try {
                    handleResult(info)
                } catch (th: Throwable) {
                    LOG.e("NextEpisodePrewarm", "handle prewarm result failed", th)
                }
            }
        }
        return vm
    }

    fun schedule(snapshot: PreloadCoordinator.Snapshot?, nearEnd: Boolean = false) {
        if (snapshot == null) return
        if (!KV.get(HawkConfig.PLAY_SEAMLESS_NEXT, HawkConfig.PLAY_SEAMLESS_NEXT_DEFAULT)) return
        val nextUrl = snapshot.nextUrl
        if (nextUrl.isNullOrEmpty()) return
        val key = snapshot.nextKey
        if (key.isNullOrEmpty()) return
        val now = System.currentTimeMillis()
        if (inFlightKey == key) {
            LOG.i("echo-prewarm-skip: in flight " + key)
            return
        }
        val freshWindow = if (nearEnd) NEAR_END_REFRESH_MS else NORMAL_REFRESH_MS
        if (resolvedKey == key && now - resolvedAt < freshWindow) {
            LOG.i("echo-prewarm-skip: fresh " + key)
            return
        }
        val vm = ensureStarted() ?: return
        inFlightKey = key
        inFlight = snapshot
        LOG.i("echo-prewarm-resolve: nearEnd=" + nearEnd + " key=" + key + " url=" + nextUrl)
        vm.getPlayForPreload(
            snapshot.sourceKey,
            snapshot.playFlag,
            prewarmToken(key),
            nextUrl,
            snapshot.nextSubtitleKey + PREWARM_SUFFIX,
        )
    }

    private fun handleResult(info: JSONObject?) {
        val snapshot = inFlight ?: return
        val key = inFlightKey ?: return
        val token = prewarmToken(key)
        if (info == null || token != info.optString("proKey", "")) {
            if (info == null) {
                inFlightKey = null
                inFlight = null
                LOG.i("echo-prewarm-giveup: empty result " + key)
            }
            return
        }
        inFlightKey = null
        inFlight = null
        val reject = rejectReason(info)
        if (reject != null) {
            LOG.i("echo-prewarm-giveup: " + reject + " key=" + key)
            return
        }
        val nextUrl = snapshot.nextUrl
        if (nextUrl.isNullOrEmpty()) return
        // 缓存里存的是「这集本身的键」，播放链路拿到后才会把进度/字幕挂到正确的集上
        runCatching {
            info.put("proKey", snapshot.nextKey)
            info.put("subtKey", snapshot.nextSubtitleKey)
        }
        DetailPreloadCache.put(snapshot.sourceKey, snapshot.playFlag, nextUrl, info)
        resolvedKey = key
        resolvedAt = System.currentTimeMillis()
        LOG.i("echo-prewarm-ready: key=" + key)
    }

    /** 拿到就能直接播才算数，其它一律交给正常链路。 */
    private fun rejectReason(info: JSONObject): String? {
        if (info.optString("parse", "1") == "1") return "parse=1"
        if (info.optString("jx", "0") == "1") return "jx=1"
        if (info.optString("playUrl", "").isNotEmpty()) return "need web parse"
        if (info.optString("msg", "").isNotEmpty()) return "msg=" + info.optString("msg", "")
        val rawUrl = info.opt("url") ?: return "no url"
        if (rawUrl is JSONArray) return "array url"
        val url = rawUrl.toString()
        if (url.isEmpty()) return "empty url"
        if (url.startsWith("[") || url.startsWith("data:application")) return "not playable url"
        if (isLocalProxyUrl(url)) return "local proxy url"
        if (url.contains(".m3u8") && KV.get(HawkConfig.M3U8_PURIFY, false)) return "m3u8 purify"
        return null
    }

    fun invalidate() {
        inFlightKey = null
        inFlight = null
    }

    fun destroy() {
        invalidate()
        resolvedKey = null
        resolvedAt = 0L
        collectJob?.cancel()
        collectJob = null
        viewModel = null
    }

    companion object {

        private const val PREWARM_SUFFIX = "-warm"

        /** 距离播完还有这么久，就再刷一次地址，避免长剧集把缓存放凉。 */
        const val NEAR_END_WINDOW_MS = 100_000L

        private const val NEAR_END_REFRESH_MS = 55_000L

        private const val NORMAL_REFRESH_MS = 6 * 60_000L

        private fun prewarmToken(key: String): String = key + PREWARM_SUFFIX

        private fun isLocalProxyUrl(url: String): Boolean =
            url.startsWith("http://127.0.0.1") || url.startsWith("https://127.0.0.1") ||
                url.startsWith("http://localhost") || url.startsWith("https://localhost")
    }
}
