package com.github.tvbox.osc.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.player.state.PlayerActions

/**
 * 顶栏那个「更多」里装的东西（照 Arcane 的排法）：
 * 投屏 / 字幕 / 弹幕 / 音轨 / 视频轨全部收进一个下拉菜单，顶栏只留一颗按钮，
 * 播放界面不再横着一排图标挡画面。
 */
@Composable
internal fun PlayerActionsDropdown(
    expanded: Boolean,
    actions: PlayerActions,
    onDismissRequest: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(playerDim(R.dimen.vs_15)),
        containerColor = Color.Black.copy(alpha = 0.92f),
    ) {
        PlayerActionsMenuRow(
            iconRes = R.drawable.ic_detail_cast,
            label = stringResource(R.string.common_cast),
            onDismissRequest = onDismissRequest,
            onClick = actions::onCastClicked,
        )
        PlayerActionsMenuRow(
            iconRes = R.drawable.player_ic_menu_subtitle,
            label = stringResource(R.string.player_menu_subtitle),
            onDismissRequest = onDismissRequest,
            onClick = actions::onSubtitleClicked,
        )
        PlayerActionsMenuRow(
            iconRes = R.drawable.player_ic_menu_danmu,
            label = stringResource(R.string.player_menu_danmu),
            onDismissRequest = onDismissRequest,
            onClick = actions::onDanmuSettingClicked,
        )
        PlayerActionsMenuRow(
            iconRes = R.drawable.player_ic_menu_audio,
            label = stringResource(R.string.player_menu_audio_track),
            onDismissRequest = onDismissRequest,
            onClick = actions::onAudioTrackClicked,
        )
        PlayerActionsMenuRow(
            iconRes = R.drawable.player_ic_menu_video,
            label = stringResource(R.string.player_menu_video_track),
            onDismissRequest = onDismissRequest,
            onClick = actions::onVideoTrackClicked,
        )
        PlayerActionsMenuRow(
            iconRes = R.drawable.ic_play_scale,
            label = "片头 / 片尾",
            onDismissRequest = onDismissRequest,
            onClick = actions::onIntroMarksClicked,
        )
    }
}

@Composable
private fun PlayerActionsMenuRow(
    @DrawableRes iconRes: Int,
    label: String,
    onDismissRequest: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                onDismissRequest()
                onClick()
            }
            .padding(
                horizontal = playerDim(R.dimen.vs_24),
                vertical = playerDim(R.dimen.vs_12),
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(playerDim(R.dimen.vs_40)),
        )
        Spacer(Modifier.width(playerDim(R.dimen.vs_15)))
        Text(
            text = label,
            color = Color.White,
            fontSize = playerTextSize(R.dimen.ts_24),
        )
        Spacer(Modifier.width(playerDim(R.dimen.vs_40)))
    }
}

