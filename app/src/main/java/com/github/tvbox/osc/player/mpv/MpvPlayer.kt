package com.github.tvbox.osc.player.mpv

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import com.github.tvbox.osc.player.KernelPlayer
import com.github.tvbox.osc.player.TrackInfo
import com.github.tvbox.osc.player.TrackInfoBean
import com.github.tvbox.osc.player.state.PlayState
import com.github.tvbox.osc.player.state.PlaybackStateMachine
import com.github.tvbox.osc.util.KV
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.LOG
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import `is`.xyz.mpv.MPVLib

/**
 * MPV 内核（libmpv 直连）。
 *
 * 内核来源是 Android 版 libmpv（mpv 官方播放核心），播放参数按 mpv-Yaozhi 的
 * 整合包取值移植：gpu-next/hwdec 自动、中文优先的 alang/slang、字幕观感、
 * 大缓存与 keep-open 行为等。Yaozhi 包里的 Windows 专属项（D3D11、AI 超分
 * 补帧依赖、窗口 UI）在 Android 上不适用，这里不照搬。
 *
 * 渲染：直接把 SurfaceView 的 Surface 交给 libmpv（attachSurface），
 * 由 libmpv 自己的 gpu/android 上下文出画面，不需要外部 GL 线程。
 */
class MpvPlayer(context: Context) : KernelPlayer(), MPVLib.EventObserver {

    private val appContext: Context = context.applicationContext

    private val stateMachine = PlaybackStateMachine()

    private val mainHandler = Handler(Looper.getMainLooper())

    private var attachedSurface: Surface? = null

    private var surfaceWidth = 0

    private var surfaceHeight = 0

    /** 最近一次成功推给 mpv 的 Surface 尺寸（字符串形式，做去重用）。 */
    private var lastSurfaceSize: String? = null

    /** 当前视频输出；gpu 是 gpu-context=android 的稳定组合，出不了画面时换 gpu-next 再试一次。 */
    @Volatile
    private var currentVo: String = VO_PRIMARY

    private var voRetried = false

    private var pendingUrl: String? = null

    private var pendingHeaders: Map<String, String>? = null

    @Volatile
    private var urlLoaded = false

    private var userStop = false

    @Volatile
    private var preparedNotified = false

    @Volatile
    private var buffering = false

    @Volatile
    private var durationSec = 0.0

    @Volatile
    private var positionSec = 0.0

    @Volatile
    private var cacheSec = 0.0

    @Volatile
    private var videoWidth = 0

    @Volatile
    private var videoHeight = 0

    @Volatile
    private var videoRotation = 0

    private var volume = 1f

    private var pendingSpeed: Float = 1f

    private var looping = false

    private var audioOnly = false

    private var pendingSeekMs = -1L

    private var tracks = TrackInfo()

    /** 同一个 libmpv 实例是进程单例，观察者要跟着播放器实例走，避免旧实例继续收事件。 */
    private var observerRegistered = false

    private val stateLock = Any()

    override val playState: PlayState
        get() = stateMachine.currentState

    override val stateFlow: StateFlow<PlayState>
        get() = stateMachine.state

    // ---------------------------------------------------------------- 内核生命周期

    override fun initPlayer() {
        registerObserver()
        if (!ensureEngine()) {
            stateMachine.onError()
            mPlayerEventListener?.onError()
            return
        }
        mainHandler.post {
            if (preparedNotified) return@post
            MPVLib.setPropertyString("pause", "yes")
            MPVLib.setPropertyString("speed", pendingSpeed.toString())
            MPVLib.setPropertyString("volume", (volume * 100f).toInt().toString())
            MPVLib.setPropertyString("loop-file", if (looping) "inf" else "no")
            MPVLib.setPropertyString("vid", if (audioOnly) "no" else "auto")
        }
        stateMachine.onReset()
    }

    override fun setDataSource(path: String, headers: Map<String, String>?) {
        stateMachine.onContentReplaced()
        pendingUrl = path
        pendingHeaders = headers
        urlLoaded = false
        preparedNotified = false
        userStop = false
        durationSec = 0.0
        positionSec = 0.0
        cacheSec = 0.0
        synchronized(stateLock) { tracks = TrackInfo() }
    }

    override fun prepareAsync() {
        if (!ensureEngine()) {
            stateMachine.onError()
            mPlayerEventListener?.onError()
            return
        }
        stateMachine.onPrepareRequested()
        markStartPositionApplied()
        val startMs = startPosition
        if (startMs > 0) pendingSeekMs = startMs
        mainHandler.post { loadPendingFile() }
    }

    override fun start(): Boolean {
        if (!ensureEngine()) return false
        if (!urlLoaded) {
            mainHandler.post { loadPendingFile() }
            return true
        }
        mainHandler.post {
            MPVLib.setPropertyString("pause", "no")
            stateMachine.onPlayRequested()
            mPlayerEventListener?.onKernelPlayStateChanged()
        }
        return true
    }

    override fun pause(): Boolean {
        if (!urlLoaded) return false
        mainHandler.post {
            MPVLib.setPropertyString("pause", "yes")
            stateMachine.onPauseRequested()
            mPlayerEventListener?.onKernelPlayStateChanged()
        }
        return true
    }

    override fun stop(): Boolean {
        if (!ensureEngine()) return false
        userStop = true
        mainHandler.post {
            MPVLib.command(arrayOf("stop"))
            stateMachine.onStopRequested()
        }
        return true
    }

    override fun abortStart() {
        stateMachine.onStartAborted()
    }

    override fun reset() {
        preparedNotified = false
        urlLoaded = false
        buffering = false
        durationSec = 0.0
        positionSec = 0.0
        cacheSec = 0.0
        synchronized(stateLock) { tracks = TrackInfo() }
        if (ensureEngine()) {
            mainHandler.post { runCatching { MPVLib.command(arrayOf("stop")) } }
        }
        stateMachine.onReset()
    }

    override fun release() {
        unregisterObserver()
        preparedNotified = false
        urlLoaded = false
        pendingUrl = null
        pendingHeaders = null
        buffering = false
        if (ensureEngine()) {
            mainHandler.post {
                runCatching { MPVLib.command(arrayOf("stop")) }
            }
        }
        detachVideoSurface()
        stateMachine.onReset()
    }

    override fun keepRenderViewOnReset(): Boolean = true

    // ---------------------------------------------------------------- 播放状态

    override val isPlaying: Boolean
        get() = urlLoaded && runCatching { MPVLib.getPropertyBoolean("pause") == false }.getOrDefault(false)

    override fun seekTo(time: Long) {
        if (stateMachine.currentState == PlayState.PAUSED) stateMachine.onSeekWhilePaused()
        if (!ensureEngine() || !urlLoaded) {
            pendingSeekMs = time
            return
        }
        val seconds = (time / 1000.0).coerceAtLeast(0.0)
        positionSec = seconds
        mainHandler.post {
            runCatching {
                MPVLib.command(arrayOf("seek", seconds.toString(), "absolute", "exact"))
            }
        }
    }

    override val currentPosition: Long
        get() = (positionSec * 1000.0).toLong().coerceAtLeast(0L)

    override val duration: Long
        get() = (durationSec * 1000.0).toLong().coerceAtLeast(0L)

    override val bufferedPercentage: Int
        get() {
            if (durationSec <= 0.0) return 0
            return ((cacheSec / durationSec) * 100).toInt().coerceIn(0, 100)
        }

    override val speed: Float
        get() = pendingSpeed

    override val tcpSpeed: Long
        get() = runCatching { MPVLib.getPropertyInt("cache-speed")?.toLong() ?: 0L }.getOrDefault(0L)

    override fun setSpeed(speed: Float) {
        pendingSpeed = speed
        if (!ensureEngine()) return
        mainHandler.post { runCatching { MPVLib.setPropertyString("speed", speed.toString()) } }
    }

    override fun setVolume(leftVolume: Float, rightVolume: Float) {
        volume = leftVolume.coerceIn(0f, 1f)
        if (!ensureEngine()) return
        mainHandler.post {
            runCatching { MPVLib.setPropertyString("volume", (volume * 100f).toInt().toString()) }
        }
    }

    /** 竖拍视频的旋转角交给 mpv 自己处理，不去转视图（转视图会让画面和 Surface 错位）。 */
    fun setVideoRotation(degree: Int) {
        videoRotation = degree
        if (!ensureEngine()) return
        mainHandler.post {
            runCatching {
                MPVLib.setPropertyString("video-rotate", degree.toString())
                LOG.i("echo-render: mpv video-rotate=$degree")
            }
        }
    }

    override fun setLooping(isLooping: Boolean) {
        looping = isLooping
        if (!ensureEngine()) return
        mainHandler.post {
            runCatching { MPVLib.setPropertyString("loop-file", if (isLooping) "inf" else "no") }
        }
    }

    override fun setOptions() {
        if (!ensureEngine()) return
        mainHandler.post {
            runCatching {
                MPVLib.setPropertyString("pause", "yes")
                MPVLib.setPropertyString("volume", (volume * 100f).toInt().toString())
            }
        }
    }

    fun setAudioOnlyMode(audioOnly: Boolean) {
        this.audioOnly = audioOnly
        if (!ensureEngine()) return
        mainHandler.post {
            runCatching { MPVLib.setPropertyString("vid", if (audioOnly) "no" else "auto") }
        }
    }

    fun isAudioOnlyMode(): Boolean = audioOnly

    // ---------------------------------------------------------------- Surface

    override fun setSurface(surface: Surface?) {
        if (surface == null) {
            detachVideoSurface()
            return
        }
        attachSurfaceInternal(surface)
    }

    override fun setDisplay(holder: SurfaceHolder?) {
        val surface = holder?.surface
        if (surface != null && surface.isValid) attachSurfaceInternal(surface)
    }

    fun setSurfaceSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (surfaceWidth == width && surfaceHeight == height && attachedSurface != null) return
        surfaceWidth = width
        surfaceHeight = height
        mainHandler.post { pushSurfaceSize() }
    }

    /** 把当前 Surface 尺寸推给 mpv（android 渲染上下文按它开 viewport）。 */
    private fun pushSurfaceSize() {
        val w = surfaceWidth
        val h = surfaceHeight
        if (w <= 0 || h <= 0) return
        if (attachedSurface == null) return
        val size = "${w}x$h"
        if (size == lastSurfaceSize) return
        lastSurfaceSize = size
        runCatching { MPVLib.setPropertyString("android-surface-size", size) }
        LOG.i("echo-render: mpv surface-size=$size")
    }

    override fun detachVideoSurface() {
        if (attachedSurface == null) return
        // 只摘 Surface，不动 vo：运行中把 vo 设成 null 会把视频输出整个拆掉，
        // 再挂回来时画面容易停在残缺状态。
        runCatching { MPVLib.detachSurface() }
        attachedSurface = null
        lastSurfaceSize = null
        LOG.i("echo-render: mpv detach surface")
    }

    private fun attachSurfaceInternal(surface: Surface) {
        if (!ensureEngine()) return
        if (attachedSurface === surface) return
        attachedSurface = surface
        mainHandler.post {
            runCatching {
                // 顺序很关键：先尺寸，后 Surface，再 vo。反了 mpv 会先按旧尺寸开 viewport。
                pushSurfaceSize()
                MPVLib.attachSurface(surface)
                MPVLib.setPropertyString("vo", currentVo)
                MPVLib.setPropertyString("force-window", "yes")
                // attach 之后再补推一次，覆盖 libplayer 内部可能用过的默认尺寸。
                lastSurfaceSize = null
                pushSurfaceSize()
                LOG.i("echo-render: mpv attach surface vo=$currentVo size=${surfaceWidth}x$surfaceHeight")
                scheduleRenderCheck()
            }
        }
    }

    /** 起播后校验：尺寸没变化过、或 mpv 报的画面尺寸和 Surface 差太多，就重推一次尺寸。 */
    private fun scheduleRenderCheck() {
        mainHandler.removeCallbacks(renderCheck)
        mainHandler.postDelayed(renderCheck, RENDER_CHECK_DELAY_MS)
    }

    private val renderCheck = Runnable {
        if (attachedSurface == null) return@Runnable
        val dw = runCatching { MPVLib.getPropertyInt("dwidth") ?: 0 }.getOrDefault(0)
        val dh = runCatching { MPVLib.getPropertyInt("dheight") ?: 0 }.getOrDefault(0)
        val osdW = runCatching { MPVLib.getPropertyInt("osd-dimensions/w") ?: 0 }.getOrDefault(0)
        val osdH = runCatching { MPVLib.getPropertyInt("osd-dimensions/h") ?: 0 }.getOrDefault(0)
        LOG.i(
            "echo-render: mpv check surface=${surfaceWidth}x$surfaceHeight osd=${osdW}x$osdH " +
                "video=${dw}x$dh vo=$currentVo",
        )
        if (urlLoaded && dw <= 0) {
            // 起了但没画面：换一次 vo 重新出图（gpu <-> gpu-next），只换一次，避免来回抖。
            if (!voRetried) {
                voRetried = true
                currentVo = if (currentVo == VO_PRIMARY) VO_FALLBACK else VO_PRIMARY
                LOG.i("echo-render: mpv no frame, retry vo=$currentVo")
                runCatching {
                    MPVLib.setPropertyString("vo", currentVo)
                    pendingUrl?.let { MPVLib.command(arrayOf("loadfile", it, "replace")) }
                    mainHandler.postDelayed({ scheduleRenderCheck() }, 6000)
                }
            }
        }
        if (osdW > 0 && osdH > 0 && surfaceWidth > 0 &&
            (kotlin.math.abs(osdW - surfaceWidth) > 2 || kotlin.math.abs(osdH - surfaceHeight) > 2)
        ) {
            // mpv 里的画布尺寸和真实 Surface 对不上：重推一次，强制它重新开 viewport。
            LOG.i("echo-render: mpv size mismatch, resync ${surfaceWidth}x$surfaceHeight")
            lastSurfaceSize = null
            pushSurfaceSize()
        }
    }

    // ---------------------------------------------------------------- 轨道

    override fun getTrackInfo(): TrackInfo {
        refreshTracks()
        synchronized(stateLock) { return tracks }
    }

    override fun setTrack(track: TrackInfoBean?) {
        if (track == null) return
        val target = track.type
        val id = track.trackId
        if (!ensureEngine()) return
        mainHandler.post {
            runCatching {
                when (target) {
                    TRACK_AUDIO -> MPVLib.command(arrayOf("set", "aid", id.toString()))
                    TRACK_SUBTITLE -> MPVLib.command(arrayOf("set", "sid", id.toString()))
                    else -> MPVLib.command(arrayOf("set", "vid", id.toString()))
                }
                MPVLib.setPropertyString("pause", if (isPlaying) "no" else "yes")
            }
        }
        if (target == TRACK_SUBTITLE && id > 0) {
            // 选择字幕后把字幕量打开，避免轨切了但画面没字幕
            mainHandler.post { runCatching { MPVLib.setPropertyString("sub-visibility", "yes") } }
        }
        refreshTracks()
    }

    private fun refreshTracks() {
        if (!ensureEngine() || !urlLoaded) return
        val info = TrackInfo()
        val count = runCatching { MPVLib.getPropertyInt("track-list/count") ?: 0 }.getOrDefault(0)
        if (count <= 0) return
        for (i in 0 until count.coerceAtMost(MAX_TRACKS)) {
            val type = runCatching { MPVLib.getPropertyString("track-list/$i/type") }.getOrNull() ?: continue
            val bean = TrackInfoBean()
            bean.trackId = runCatching { MPVLib.getPropertyInt("track-list/$i/id") ?: 0 }.getOrDefault(0)
            bean.index = i
            bean.language = runCatching { MPVLib.getPropertyString("track-list/$i/lang") }.getOrNull()
            val title = runCatching { MPVLib.getPropertyString("track-list/$i/title") }.getOrNull()
            bean.name = title?.takeIf { it.isNotBlank() } ?: bean.language
            bean.selected = runCatching {
                MPVLib.getPropertyBoolean("track-list/$i/selected") ?: false
            }.getOrDefault(false)
            bean.formatKey = runCatching { MPVLib.getPropertyString("track-list/$i/codec") }.getOrNull()
            when (type) {
                "audio" -> {
                    bean.type = TRACK_AUDIO
                    info.addAudio(bean)
                }

                "sub" -> {
                    bean.type = TRACK_SUBTITLE
                    info.addSubtitle(bean)
                }

                else -> {
                    bean.type = TRACK_VIDEO
                    info.addVideo(bean)
                }
            }
        }
        synchronized(stateLock) { tracks = info }
    }

    // ---------------------------------------------------------------- 载入

    private fun loadPendingFile() {
        val url = pendingUrl ?: return
        if (!ensureEngine()) return
        if (attachedSurface == null) return
        runCatching {
            val headerFields = pendingHeaders
                ?.filterKeys { it.isNotBlank() }
                ?.entries
                ?.joinToString(",") { (k, v) -> "$k: $v" }
            if (!headerFields.isNullOrBlank()) {
                MPVLib.setOptionString("http-header-fields", headerFields)
            }
            MPVLib.command(arrayOf("loadfile", url, "replace"))
            MPVLib.setPropertyString("pause", "no")
            urlLoaded = true
            voRetried = false
            scheduleRenderCheck()
            val seek = pendingSeekMs
            if (seek > 0) {
                pendingSeekMs = -1L
                MPVLib.command(arrayOf("seek", (seek / 1000.0).toString(), "absolute", "exact"))
            }
        }.onFailure {
            LOG.e("echo-mpv: loadfile failed: " + it.message, it)
            stateMachine.onError()
            mPlayerEventListener?.onError()
        }
    }

    // ---------------------------------------------------------------- 事件

    override fun eventProperty(property: String) = Unit

    override fun eventProperty(property: String, value: Long) = onProperty(property, value)

    override fun eventProperty(property: String, value: Boolean) = onProperty(property, value)

    override fun eventProperty(property: String, value: String) = onProperty(property, value)

    override fun eventProperty(property: String, value: Double) = onProperty(property, value)

    override fun event(eventId: Int) {
        when (eventId) {
            MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> onFileLoaded()
            MPVLib.MpvEvent.MPV_EVENT_END_FILE -> onEndFile()
            MPVLib.MpvEvent.MPV_EVENT_VIDEO_RECONFIG -> postMain {
                notifyVideoSize()
                scheduleRenderCheck()
            }
        }
    }

    private fun onProperty(property: String, value: Any?) {
        when (property) {
            "time-pos" -> if (value is Double) positionSec = value
            "duration" -> if (value is Double) durationSec = value
            "demuxer-cache-time" -> if (value is Double) cacheSec = value
            "paused-for-cache" -> if (value is Boolean) onCacheState(value)
            "eof-reached" -> if (value is Boolean && value) postMain { onPlaybackCompleted() }
            "width" -> if (value is Long) videoWidth = value.toInt()
            "height" -> if (value is Long) videoHeight = value.toInt()
        }
    }

    private fun onFileLoaded() {
        postMain {
            if (!preparedNotified) {
                preparedNotified = true
                stateMachine.onPrepared()
                stateMachine.onRenderingStart()
                mPlayerEventListener?.onPrepared()
                mPlayerEventListener?.onInfo(MEDIA_INFO_RENDERING_START, 0)
            }
            refreshTracks()
            notifyVideoSize()
            mPlayerEventListener?.onKernelPlayStateChanged()
        }
    }

    private fun onEndFile() {
        if (userStop) {
            userStop = false
            return
        }
        val eof = runCatching { MPVLib.getPropertyBoolean("eof-reached") ?: false }.getOrDefault(false)
        postMain {
            if (eof) {
                onPlaybackCompleted()
            } else {
                stateMachine.onError()
                mPlayerEventListener?.onError()
            }
        }
    }

    private fun onPlaybackCompleted() {
        urlLoaded = false
        stateMachine.onCompletion()
        mPlayerEventListener?.onCompletion()
    }

    private fun onCacheState(caching: Boolean) {
        postMain {
            if (caching && !buffering) {
                buffering = true
                stateMachine.onBufferingStart()
                mPlayerEventListener?.onInfo(MEDIA_INFO_BUFFERING_START, bufferedPercentage)
            } else if (!caching && buffering) {
                buffering = false
                stateMachine.onBufferingEnd(isPlaying)
                mPlayerEventListener?.onInfo(MEDIA_INFO_BUFFERING_END, bufferedPercentage)
            }
        }
    }

    private fun notifyVideoSize() {
        val w = runCatching { MPVLib.getPropertyInt("dwidth") ?: 0 }.getOrDefault(0)
        val h = runCatching { MPVLib.getPropertyInt("dheight") ?: 0 }.getOrDefault(0)
        val rotate = runCatching {
            MPVLib.getPropertyInt("video-params/rotate") ?: 0
        }.getOrDefault(0)
        if (w > 0 && h > 0 && (w != videoWidth || h != videoHeight)) {
            videoWidth = w
            videoHeight = h
            mPlayerEventListener?.onVideoSizeChanged(w, h)
        }
        if (rotate != 0 && rotate != videoRotation) {
            videoRotation = rotate
            mPlayerEventListener?.onInfo(MEDIA_INFO_VIDEO_ROTATION_CHANGED, rotate)
        }
    }

    private fun postMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    // ---------------------------------------------------------------- 初始化

    private fun registerObserver() {
        if (!ensureEngine()) return
        if (observerRegistered) return
        runCatching {
            MPVLib.addObserver(this)
            observerRegistered = true
        }
    }

    private fun unregisterObserver() {
        if (!observerRegistered) return
        runCatching { MPVLib.removeObserver(this) }
        observerRegistered = false
    }

    private fun ensureEngine(): Boolean {
        if (created) return true
        synchronized(ENGINE_LOCK) {
            if (created) return true
            // 先确认 ABI 有对应的 libmpv 才会走到这里，否则整条 MPV 路径回退 Exo
            if (!isAvailable()) return false
            return runCatching {
                val configDir = File(appContext.filesDir, "mpv").apply { mkdirs() }
                val cacheDir = File(appContext.cacheDir, "mpv").apply { mkdirs() }
                MPVLib.create(appContext)
                MPVLib.setOptionString("config", "no")
                MPVLib.setOptionString("config-dir", configDir.absolutePath)
                MPVLib.setOptionString("gpu-shader-cache-dir", cacheDir.absolutePath)
                MPVLib.setOptionString("icc-cache-dir", cacheDir.absolutePath)
                applyYaozhiProfile()
                MPVLib.init()
                MPVLib.setOptionString("force-window", "no")
                MPVLib.setOptionString("idle", "once")
                observeProperties()
                created = true
                true
            }.getOrElse {
                LOG.e("echo-mpv: init failed: " + it.message, it)
                false
            }
        }
    }

    /** 照 mpv-Yaozhi 整合包的可迁移取值设一遍播放参数（Windows 专属项不动）。 */
    private fun applyYaozhiProfile() {
        MPVLib.setOptionString("vo", currentVo)
        MPVLib.setOptionString("gpu-context", "android")
        MPVLib.setOptionString("opengl-es", "yes")
        MPVLib.setOptionString("gpu-api", "opengl")
        // 画面在 Surface 里居中，黑边由 mpv 自己加；不要拉伸、不要裁。
        MPVLib.setOptionString("keepaspect", "yes")
        MPVLib.setOptionString("video-align-x", "0.5")
        MPVLib.setOptionString("video-align-y", "0.5")
        MPVLib.setOptionString("video-zoom", "0")
        MPVLib.setOptionString("hwdec", HWDEC)
        MPVLib.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        MPVLib.setOptionString("ao", "audiotrack,opensles")
        MPVLib.setOptionString("audio-set-media-role", "yes")
        MPVLib.setOptionString("audio-pitch-correction", "yes")
        MPVLib.setOptionString("keep-open", "yes")
        MPVLib.setOptionString("cache", "yes")
        MPVLib.setOptionString("demuxer-max-bytes", DEMUXER_MAX)
        MPVLib.setOptionString("demuxer-max-back-bytes", DEMUXER_BACK)
        // 字幕：Yaozhi 包的中文优先与观感
        MPVLib.setOptionString("sub-auto", "fuzzy")
        MPVLib.setOptionString("sub-file-paths", "subs;subtitles;字幕")
        MPVLib.setOptionString("slang", "chi,zh,zh-CN,zh-Hans,chs,sc,eng,en")
        MPVLib.setOptionString("alang", "chi,zh,zh-CN,zh-Hans,chs,sc,jpn,ja,eng,en")
        MPVLib.setOptionString("sub-font-size", "42")
        MPVLib.setOptionString("sub-border-size", "2.5")
        MPVLib.setOptionString("sub-shadow-offset", "1")
        MPVLib.setOptionString("sub-ass-override", "no")
        MPVLib.setOptionString("tls-verify", "yes")
        val ca = ensureCaBundle()
        if (ca != null) MPVLib.setOptionString("tls-ca-file", ca.absolutePath)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            MPVLib.setOptionString("demuxer-max-bytes", DEMUXER_MAX)
        }
    }

    /** mpv 走 TLS 需要一份 CA 证书；从 assets 落到私有目录供 libmpv 读。 */
    private fun ensureCaBundle(): File? {
        return runCatching {
            val target = File(appContext.filesDir, "cacert.pem")
            if (!target.exists() || target.length() <= 0L) {
                appContext.assets.open("cacert.pem").use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
            target.takeIf { it.exists() && it.length() > 0L }
        }.getOrNull()
    }

    private fun observeProperties() {
        for (property in arrayOf(
            "time-pos",
            "duration",
            "demuxer-cache-time",
            "paused-for-cache",
            "eof-reached",
            "width",
            "height",
        )) {
            runCatching { MPVLib.observeProperty(property, formatOf(property)) }
        }
    }

    private fun formatOf(property: String): Int = when (property) {
        "paused-for-cache", "eof-reached" -> MPVLib.MpvFormat.MPV_FORMAT_FLAG
        else -> MPVLib.MpvFormat.MPV_FORMAT_DOUBLE
    }

    companion object {
        private const val TAG = "MpvPlayer"

        /** gpu-context=android 配 vo=gpu 是最稳的组合；出不了画面时退 gpu-next 再试 */
        private const val VO_PRIMARY = "gpu"

        private const val VO_FALLBACK = "gpu-next"

        /** 起播后多久做一次渲染自检（毫秒） */
        private const val RENDER_CHECK_DELAY_MS = 2500L

        private const val HWDEC = "mediacodec-copy"

        private const val DEMUXER_MAX = "67108864"

        private const val DEMUXER_BACK = "33554432"

        private const val MAX_TRACKS = 32

        private const val TRACK_VIDEO = 0
        private const val TRACK_AUDIO = 1
        private const val TRACK_SUBTITLE = 2

        private val ENGINE_LOCK = Any()

        @Volatile
        private var created = false

        @Volatile
        private var availability: Boolean? = null

        /** 当前设备有没有可用的 libmpv（只认已打包的 ABI）。 */
        fun isAvailable(): Boolean {
            availability?.let { return it }
            val result = runCatching {
                val abis = Build.SUPPORTED_ABIS
                if (abis.none { it == "arm64-v8a" || it == "armeabi-v7a" }) {
                    false
                } else {
                    // 触发 object 初始化，真正加载 so；缺库会抛 UnsatisfiedLinkError
                    MPVLib.toString()
                    true
                }
            }.getOrDefault(false)
            availability = result
            return result
        }
    }
}
