package com.github.tvbox.osc.ui.activity

import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import com.github.tvbox.osc.ui.theme.enableTransparentEdgeToEdge
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.github.tvbox.osc.R
import com.github.tvbox.osc.data.WebDavBackup
import com.github.tvbox.osc.base.BaseActivity
import com.github.tvbox.osc.player.PlaybackService
import com.github.tvbox.osc.ui.page.MainScreen
import com.github.tvbox.osc.ui.theme.AVBoxTheme
import com.github.tvbox.osc.ui.theme.AppThemeState
import com.github.tvbox.osc.util.HomeTabRequest
import com.github.tvbox.osc.util.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val PREWARM_ON_RESUME_DELAY_MS = 2000L

class MainActivity : BaseActivity() {

    companion object {
        const val EXTRA_GO_HOME = "go_home"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_GO_HOME, false)) HomeTabRequest.request()
    }

    override fun shouldRefreshAutoSize(): Boolean = true

    override fun hideSysBar() {
    }

    private fun applyStatusBarAppearance() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val light = !AppThemeState.isDark(night)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    override fun onResume() {
        super.onResume()
        applyStatusBarAppearance()
        PlaybackService.prewarm(this, PREWARM_ON_RESUME_DELAY_MS)
        // WebDAV 自动备份：有开关、有间隔，没配就直接返回，不打扰使用
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { WebDavBackup.autoSyncIfDue() }
        }
    }

    override fun init() {
        if (intent?.getBooleanExtra(EXTRA_GO_HOME, false) == true) HomeTabRequest.request()
        enableTransparentEdgeToEdge()
        applyStatusBarAppearance()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && !PermissionHelper.isStorageGranted(this)) {
            PermissionHelper.requestStorage(this) { _, _ -> }
        }
        PermissionHelper.requestNotificationIfNeeded(this)
        findViewById<ComposeView>(R.id.compose_view).setContent {
            AVBoxTheme {
                MainScreen()
            }
        }
    }
}
