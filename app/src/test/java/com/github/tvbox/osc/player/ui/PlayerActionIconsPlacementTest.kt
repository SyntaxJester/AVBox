package com.github.tvbox.osc.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.avbox.osc.ComposeTestActivity
import com.github.tvbox.osc.R
import com.github.tvbox.osc.player.state.PlayerActions
import com.github.tvbox.osc.player.state.PlayerUiState
import com.github.tvbox.osc.testing.TestApplication
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.math.abs

private class NoopPlacementActions : PlayerActions {
    override fun toggleControls() = Unit
    override fun keepControlsAlive() = Unit
    override fun onNextClicked() = Unit
    override fun onPreClicked() = Unit
    override fun onPlayPauseClicked() = Unit
    override fun onScaleClicked() = Unit
    override fun onScaleLongClicked() = Unit
    override fun onSpeedClicked() = Unit
    override fun onSpeedLongClicked() = Unit
    override fun onPlayerClicked() = Unit
    override fun onPlayerLongClicked() = Unit
    override fun onTimeStartClicked() = Unit
    override fun onTimeStartLongClicked() = Unit
    override fun onTimeEndClicked() = Unit
    override fun onTimeEndLongClicked() = Unit
    override fun onTimeResetClicked() = Unit
    override fun onEpisodeClicked() = Unit
    override fun onCastClicked() = Unit
    override fun onSubtitleClicked() = Unit
    override fun onSubtitleLongClicked() = Unit
    override fun onAudioTrackClicked() = Unit
    override fun onVideoTrackClicked() = Unit
    override fun onDanmuSettingClicked() = Unit
    override fun onDanmuSettingLongClicked() = Unit
    override fun onDanmuSearchClicked() = Unit
    override fun onDanmuSearchLongClicked() = Unit
    override fun onRotateClicked() = Unit
    override fun onParamsClicked() = Unit
    override fun onInfoOsdClicked() = Unit
    override fun onBackClicked() = Unit
    override fun onPipClicked() = Unit
    override fun onLockClicked() = Unit
    override fun onParseSelected(position: Int) = Unit
    override fun onSeekStarted() = Unit
    override fun onSeekPreview(progress: Int) = Unit
    override fun onSeekFinished(progress: Int) = Unit
    override fun onSeekCancelled() = Unit
    override fun onSeekStep(dir: Int) = Unit
    override fun onSeekRelative(deltaMs: Long) = Unit
    override fun refreshSystemInfo() = Unit
    override fun hideSeekHint() = Unit
    override fun hideSlideHint() = Unit
}

private fun visibleChromeState(): PlayerUiState = PlayerUiState().apply {
    topLeftVisible = true
    topRightVisible = true
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = TestApplication::class)
class PlayerActionIconsPlacementTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComposeTestActivity>()

    @Test
    @Config(qualifiers = "w840dp-h1280dp-port-xxhdpi")
    fun portraitLargeScreenKeepsBottomBarFreeOfActionIcons() {
        rule.setContent {
            Box(
                Modifier
                    .fillMaxSize()
                    .testTag("root"),
            ) {
                PlayerBottomBar(visibleChromeState(), NoopPlacementActions())
            }
        }
        rule.mainClock.advanceTimeBy(2000)
        rule.waitForIdle()
        // 功能按钮已上移：底栏不该再有投屏、视频轨这类动作图标
        rule.onNodeWithContentDescription(castLabel(), useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithContentDescription(videoLabel(), useUnmergedTree = true).assertDoesNotExist()
        // 底栏也不再保留快进/后退 10 秒：播放控制行只剩上一集 / 播放暂停 / 下一集
        rule.onNodeWithTag(TRANSPORT_PLAY_PAUSE_TAG, useUnmergedTree = true).assertExists()
        assertTrue(
            "播放暂停按钮必须落在上一集与下一集之间",
            playPauseCenterBetweenSiblings(),
        )
    }

    @Test
    @Config(qualifiers = "w840dp-h1280dp-port-xxhdpi")
    fun portraitLargeScreenCollapsesActionsIntoMoreMenu() {
        rule.setContent {
            Box(
                Modifier
                    .fillMaxSize()
                    .testTag("root"),
            ) {
                PlayerTopBar(visibleChromeState(), NoopPlacementActions())
            }
        }
        rule.mainClock.advanceTimeBy(2000)
        rule.waitForIdle()
        // 顶栏只留一颗「更多」：投屏/字幕/弹幕/音轨/视轨不再平铺在播放界面上
        rule.onNodeWithContentDescription(moreLabel(), useUnmergedTree = true).assertExists()
        rule.onNodeWithContentDescription(castLabel(), useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithContentDescription(subtitleLabel(), useUnmergedTree = true).assertDoesNotExist()
    }

    private fun playPauseCenterBetweenSiblings(): Boolean {
        val playPause = rule
            .onNodeWithTag(TRANSPORT_PLAY_PAUSE_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.center.x
        val prev = rule
            .onNodeWithContentDescription(prevLabel(), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.center.x
        val next = rule
            .onNodeWithContentDescription(nextLabel(), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.center.x
        return playPause > prev && playPause < next
    }

    @Test
    @Config(qualifiers = "w1280dp-h840dp-land-xxhdpi")
    fun landscapeLargeScreenCollapsesActionsIntoMoreMenu() {
        rule.setContent {
            Box(
                Modifier
                    .fillMaxSize()
                    .testTag("root"),
            ) {
                PlayerTopBar(visibleChromeState(), NoopPlacementActions())
            }
        }
        rule.mainClock.advanceTimeBy(2000)
        rule.waitForIdle()
        rule.onNodeWithContentDescription(moreLabel(), useUnmergedTree = true).assertExists()
        rule.onNodeWithContentDescription(castLabel(), useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithContentDescription(videoLabel(), useUnmergedTree = true).assertDoesNotExist()
    }

    private fun castLabel(): String = rule.activity.getString(R.string.common_cast)

    private fun videoLabel(): String = rule.activity.getString(R.string.player_menu_video_track)

    private fun subtitleLabel(): String = rule.activity.getString(R.string.player_menu_subtitle)

    private fun moreLabel(): String = rule.activity.getString(R.string.player_menu_more)

    private fun prevLabel(): String = rule.activity.getString(R.string.player_prev_episode)

    private fun nextLabel(): String = rule.activity.getString(R.string.player_next_episode)
}
