package com.github.tvbox.osc.player.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.github.tvbox.osc.player.state.PlayerUiState
import kotlinx.coroutines.delay

/** 画面进场：起播后由黑淡出，长度照 Arcane 的观感取 320ms。 */
internal const val PLAYER_VIDEO_ENTER_MS = 320

/** 画面出场：离开播放前由画面淡到黑，短一些，不拖沓。 */
internal const val PLAYER_VIDEO_EXIT_MS = 220

/**
 * 播放画面进出场动画。
 *
 * 视频是原生渲染层（SurfaceView / TextureView），直接对 View 做 alpha/scale 在有 Surface 的
 * 机型上会失效，所以照 Arcane 的做法改用一层黑幕：起播时黑幕快速淡出（画面从黑里浮出来），
 * 控制条本身另有滑入淡入，两者叠起来就是进场的层次感。黑幕不拦截触摸。
 */
@Composable
internal fun PlayerVideoCurtain(state: PlayerUiState) {
    var curtainAlpha by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        // 留一点点缓冲，避免首帧还没贴上来黑幕就已经走完了
        delay(80)
        animate(
            initialValue = 1f,
            targetValue = 0f,
            animationSpec = tween(PLAYER_VIDEO_ENTER_MS, easing = LinearEasing),
        ) { value, _ ->
            curtainAlpha = value
        }
    }
    // 进小窗 / 预览时不盖黑幕，播放器已经由宿主接管
    if (state.previewMode) return
    if (curtainAlpha <= 0.001f) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = curtainAlpha }
            .background(Color.Black),
    )
}
