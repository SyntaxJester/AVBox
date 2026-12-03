package com.github.tvbox.osc.player.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.player.pip.PipLauncher
import com.github.tvbox.osc.player.state.PlayerActions
import com.github.tvbox.osc.player.state.PlayerUiState

private val TopBarLineHeight = 36.dp

private val PreviewTopPadding = 4.dp

private val FullscreenTopPadding = 12.dp

// 照 Arcane 的观感：顶栏动作键做成小号无底透明键，只留图标本身，贴在最右上角
internal val TopBarActionSize = 32.dp

internal val TopBarActionIconSize = 21.dp

private val TopBarActionGap = 4.dp

/**
 * 顶栏动作区（照 Arcane）：整排功能收进一个「更多」下拉，只留画中画 + 更多两颗按钮。
 * 竖屏横屏都是这样，播放界面不再被一排图标压住。
 */
@Composable
private fun PlayerActionsCluster(actions: PlayerActions, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val pipSupported = remember(context) { PipLauncher.isSupported(context) }
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(TopBarActionGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pipSupported) {
            Box(Modifier.size(TopBarActionSize), contentAlignment = Alignment.Center) {
                Image(
                    painter = painterResource(R.drawable.player_ic_pip),
                    contentDescription = stringResource(R.string.player_menu_pip),
                    modifier = Modifier
                        .size(TopBarActionIconSize)
                        .playerPressEffect(onTap = actions::onPipClicked),
                )
            }
        }
        Box(Modifier.size(TopBarActionSize), contentAlignment = Alignment.Center) {
            Image(
                painter = painterResource(R.drawable.ic_more_vert),
                contentDescription = stringResource(R.string.player_menu_more),
                modifier = Modifier
                    .size(TopBarActionIconSize)
                    .playerPressEffect(onTap = { expanded = true }),
            )
            PlayerActionsDropdown(
                expanded = expanded,
                actions = actions,
                onDismissRequest = { expanded = false },
            )
        }
    }
}

internal const val TOP_BAR_ROOT_TAG = "playerTopBarRoot"

internal const val TOP_BAR_BACK_TAG = "playerTopBarBack"

@Composable
fun PlayerTopBar(state: PlayerUiState, actions: PlayerActions) {
    // 全屏播放时投屏/字幕/弹幕/音轨/视轨统一收进顶栏的「更多」（Arcane 同款），
    // 竖屏横屏都不再铺一排图标。
    val inlineActions = !state.previewMode
    val edge = playerEdgePadding()
    val topPad = if (state.previewMode) PreviewTopPadding else FullscreenTopPadding
    val density = LocalDensity.current
    val topInset = if (LocalConfiguration.current.screenWidthDp >= 600) {
        WindowInsets.displayCutout
    } else {
        WindowInsets.safeDrawing
    }
    val topInsetPx = topInset.getTop(density)
    var barTopPx by remember { mutableStateOf(Float.NaN) }
    val extraTop = if (barTopPx.isNaN()) {
        0.dp
    } else {
        with(density) { (topInsetPx - barTopPx).coerceIn(0f, topInsetPx.toFloat()).toDp() }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .testTag(TOP_BAR_ROOT_TAG)
            .onGloballyPositioned {
                barTopPx = it.positionInWindow().y
            }
    ) {
        Box {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(playerDim(R.dimen.vs_140))
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.65f),
                            0.45f to Color.Black.copy(alpha = 0.28f),
                            1f to Color.Transparent,
                        )
                    )
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = edge,
                        end = edge,
                        top = topPad + extraTop,
                        bottom = playerDim(R.dimen.vs_5),
                    ),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    if (state.topLeftVisible) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(TopBarLineHeight)
                                    .playerPressEffect(onTap = { actions.onBackClicked() }),
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.player_ic_close),
                                    contentDescription = stringResource(R.string.common_back),
                                    modifier = Modifier
                                        .size(30.dp)
                                        .testTag(TOP_BAR_BACK_TAG),
                                )
                            }
                            Column(
                                modifier = Modifier.padding(start = playerDim(R.dimen.vs_10)),
                            ) {
                                Text(
                                    text = state.title,
                                    color = Color.White,
                                    fontSize = playerTextSize(R.dimen.ts_26),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sizeLine = if (state.videoQuality.isBlank()) {
                                    state.videoSize
                                } else {
                                    state.videoSize + " · " + state.videoQuality
                                }
                                if (sizeLine.isNotBlank()) {
                                    Text(
                                        text = sizeLine,
                                        color = Color.White.copy(alpha = 0.72f),
                                        fontSize = playerTextSize(R.dimen.ts_18),
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    // 动作区（画中画 / 更多）贴到最右上角，跟 Arcane 一样只占右上角一小块
                    if (inlineActions) {
                        PlayerActionsCluster(
                            actions = actions,
                            modifier = Modifier.padding(start = playerDim(R.dimen.vs_8)),
                        )
                    }
                }
            }
        }
    }
}

