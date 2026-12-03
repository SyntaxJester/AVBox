package com.github.tvbox.osc.player

import com.github.tvbox.osc.sourcedata.SourceViewModel
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.KV
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.github.tvbox.osc.player.state.PlayState

class PlaybackPreload(private val host: Host) {

    interface Host {
        fun view(): PlaybackViewBridge?

        fun sourceViewModel(): SourceViewModel?

        fun ensureFetch()

        fun onPreloadedResult(info: JSONObject?)
    }

    private var preloadCoordinator: PreloadCoordinator? = null
    private var preloadReadyListener: PreloadManagerHolder.ReadyListener? = null
    private var collectJob: Job? = null

    /** 下一集地址预热：跟「预加载下一集」那个开关无关，只解析地址，不下载数据。 */
    private val prewarm: NextEpisodePrewarm = NextEpisodePrewarm()

    fun init() {
        if (host.sourceViewModel() == null) host.ensureFetch()
        val vm = host.sourceViewModel()
        preloadCoordinator = PreloadCoordinator(vm)
        if (vm != null) {
            collectJob = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                vm.preloadResult.flow.collect { info ->
                    try {
                        preloadCoordinator?.handlePreloadResult(info)
                    } catch (th: Throwable) {
                        com.github.tvbox.osc.util.EchoLog.e("Preload", "handlePreloadResult failed", th)
                    }
                }
            }
        }
        val listener = PreloadManagerHolder.ReadyListener { _ ->
            val view = host.view()
            if (view == null || !view.isPageAlive()) return@ReadyListener
            // 无缝续播开着就不弹「下一集已就绪」，播完直接出画面
            if (seamlessNext()) return@ReadyListener
            view.runOnUi {
                val current = host.view()
                current?.showPreloadReadyTip()
            }
        }
        preloadReadyListener = listener
        PreloadManagerHolder.setReadyListener(listener)
    }

    fun onPlayerState(playState: PlayState) {
        val coordinator = preloadCoordinator ?: return
        val view = host.view()
        if (view == null) return
        try {
            if (playState == PlayState.PLAYING || playState == PlayState.BUFFERED) {
                val snapshot = view.buildPreloadSnapshot()
                prewarm.schedule(snapshot)
                coordinator.scheduleEvaluate(snapshot)
            } else if (playState == PlayState.BUFFERING) {
                coordinator.onMainPlayerBuffering()
            }
        } catch (th: Throwable) {
            // 预加载属于增强功能，任何异常都不允许影响主播放
            com.github.tvbox.osc.util.EchoLog.e("Preload", "onPlayerState failed", th)
        }
    }

    /**
     * 播放进度心跳：快到结尾时再解析一次下一集地址。
     * 播放地址有时效，早解析的放久了会失效，临门一脚刷新才不会翻车。
     */
    fun onPlayhead(positionMs: Long, durationMs: Long) {
        if (!seamlessNext()) return
        if (positionMs <= 0 || durationMs <= 0) return
        val remain = durationMs - positionMs
        if (remain <= 0 || remain > NextEpisodePrewarm.NEAR_END_WINDOW_MS) return
        val view = host.view() ?: return
        try {
            prewarm.schedule(view.buildPreloadSnapshot(), nearEnd = true)
        } catch (th: Throwable) {
            com.github.tvbox.osc.util.EchoLog.e("Preload", "onPlayhead failed", th)
        }
    }

    fun consumeResult(progressKey: String?): Boolean {
        val coordinator = preloadCoordinator ?: return false
        val preResult = coordinator.consumeResult(progressKey)
        if (preResult != null) {
            host.onPreloadedResult(preResult)
            return true
        }
        coordinator.dropPreloadData()
        return false
    }

    fun invalidate() {
        preloadCoordinator?.invalidate()
        prewarm.invalidate()
    }

    fun destroy() {
        PreloadManagerHolder.clearReadyListener(preloadReadyListener)
        preloadReadyListener = null
        collectJob?.cancel()
        collectJob = null
        preloadCoordinator?.destroy()
        preloadCoordinator = null
        prewarm.destroy()
    }

    private fun seamlessNext(): Boolean =
        KV.get(HawkConfig.PLAY_SEAMLESS_NEXT, HawkConfig.PLAY_SEAMLESS_NEXT_DEFAULT)
}
