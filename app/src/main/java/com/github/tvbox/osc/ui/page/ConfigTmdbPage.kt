package com.github.tvbox.osc.ui.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.KV
import com.github.tvbox.osc.util.ratings.TraktAuth
import com.github.tvbox.osc.util.TmdbPosterQuality
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.github.tvbox.osc.ui.components.AVBoxAlertDialog
import com.github.tvbox.osc.ui.components.SettingsCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.github.tvbox.osc.ui.components.AVBoxAlertDialog
import com.github.tvbox.osc.ui.components.SettingsCardPosition
import com.github.tvbox.osc.ui.components.SettingsGroup
import com.github.tvbox.osc.ui.components.SettingsOptionMenuRow
import com.github.tvbox.osc.ui.components.SettingsRow
import com.github.tvbox.osc.ui.components.SettingsSwitchRow
import com.github.tvbox.osc.ui.components.SettingsTestButton
import com.github.tvbox.osc.ui.components.SettingsTextFieldRow

private val SectionSpacing = 28.dp

private val CardContentPadding = 20.dp

private val FieldVerticalPadding = 4.dp

private val TestButtonSpacing = 12.dp

@Composable
fun ConfigTmdbScreen(
    state: ConfigTmdbState,
    actions: ConfigTmdbActions,
    testing: TmdbTest,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 24.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(SectionSpacing),
    ) {
        SettingsGroup(title = null) {
            SettingsCard(SettingsCardPosition.FIRST) {
                SettingsSwitchRow(
                    title = stringResource(R.string.tmdb_enable),
                    leadingIconRes = if (state.enabled) {
                        R.drawable.ic_config_tmdb_on
                    } else {
                        R.drawable.ic_config_tmdb_off
                    },
                    checked = state.enabled,
                    onCheckedChange = actions.setEnabled,
                )
            }
            SettingsCard(SettingsCardPosition.MIDDLE) {
                SettingsOptionMenuRow(
                    title = stringResource(R.string.tmdb_poster_quality),
                    subtitle = stringResource(R.string.tmdb_poster_quality_subtitle),
                    leadingIconRes = R.drawable.ic_config_poster_style,
                    valueText = stringResource(state.posterQuality.labelRes()),
                    options = TmdbPosterQuality.entries.map { stringResource(it.labelRes()) },
                    selectedIndex = state.posterQuality.ordinal,
                    onSelect = { index -> actions.setPosterQuality(TmdbPosterQuality.of(index)) },
                )
            }
            SettingsCard(SettingsCardPosition.MIDDLE) {
                SettingsOptionMenuRow(
                    title = stringResource(R.string.tmdb_poster_style),
                    leadingIconRes = R.drawable.ic_config_poster_style,
                    valueText = stringResource(state.posterStyle.labelRes()),
                    options = TmdbPosterStyle.entries.map { stringResource(it.labelRes()) },
                    selectedIndex = state.posterStyle.ordinal,
                    onSelect = { index -> actions.setPosterStyle(TmdbPosterStyle.of(index)) },
                )
            }
            SettingsCard(SettingsCardPosition.LAST) {
                SettingsSwitchRow(
                    title = stringResource(R.string.tmdb_title_art),
                    subtitle = stringResource(R.string.tmdb_title_art_subtitle),
                    leadingIconRes = R.drawable.ic_config_tmdb,
                    checked = state.titleArt,
                    onCheckedChange = actions.setTitleArt,
                )
            }
        }
        SettingsGroup(title = null) {
            SettingsCard(SettingsCardPosition.FIRST) {
                TmdbTextField(
                    label = stringResource(R.string.tmdb_api_key),
                    value = state.apiKey,
                    onValueChange = actions.setApiKey,
                    masked = true,
                    clearable = true,
                )
            }
            SettingsCard(SettingsCardPosition.MIDDLE) {
                TmdbTextField(
                    label = stringResource(R.string.tmdb_api_base),
                    value = state.apiBase,
                    onValueChange = actions.setApiBase,
                    placeholder = stringResource(R.string.tmdb_field_optional),
                    errorText = if (state.apiBaseError) {
                        stringResource(R.string.tmdb_api_base_invalid)
                    } else {
                        null
                    },
                    onFocusLost = actions.commitApiBase,
                )
            }
            SettingsCard(SettingsCardPosition.MIDDLE) {
                TmdbTextField(
                    label = stringResource(R.string.tmdb_image_base),
                    value = state.imageBase,
                    onValueChange = actions.setImageBase,
                    placeholder = stringResource(R.string.tmdb_field_optional),
                    errorText = if (state.imageBaseError) {
                        stringResource(R.string.tmdb_api_base_invalid)
                    } else {
                        null
                    },
                    onFocusLost = actions.commitImageBase,
                )
            }
            SettingsCard(SettingsCardPosition.LAST) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CardContentPadding, vertical = TestButtonSpacing),
                    horizontalArrangement = Arrangement.spacedBy(TestButtonSpacing),
                ) {
                    SettingsTestButton(
                        text = stringResource(
                            if (testing == TmdbTest.Api) R.string.tmdb_test_running else R.string.tmdb_test_api,
                        ),
                        onClick = actions.testApi,
                        loading = testing == TmdbTest.Api,
                        modifier = Modifier.weight(1f),
                    )
                    SettingsTestButton(
                        text = stringResource(
                            if (testing == TmdbTest.Image) R.string.tmdb_test_running else R.string.tmdb_test_image,
                        ),
                        onClick = actions.testImage,
                        loading = testing == TmdbTest.Image,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        RatingSettingsGroup()
    }
}

/** 评分来源：MDBList（六家聚合）+ Trakt（公开接口，可绑账号）。 */
@Composable
private fun RatingSettingsGroup() {
    var mdblistEnabled by remember { mutableStateOf(KV.get(HawkConfig.RATING_MDBLIST_ENABLED, false)) }
    var mdblistKey by remember { mutableStateOf(KV.get(HawkConfig.RATING_MDBLIST_KEY, "")) }
    var traktEnabled by remember { mutableStateOf(KV.get(HawkConfig.RATING_TRAKT_ENABLED, true)) }
    val context = LocalContext.current
    var account by remember { mutableStateOf(TraktAuth.account(context)) }
    var showDevice by remember { mutableStateOf(false) }

    SettingsGroup(title = stringResource(R.string.rating_group)) {
        SettingsCard(SettingsCardPosition.FIRST) {
            SettingsSwitchRow(
                title = stringResource(R.string.rating_mdblist_enable),
                leadingIconRes = R.drawable.ic_config_tmdb_on,
                checked = mdblistEnabled,
                onCheckedChange = {
                    mdblistEnabled = it
                    KV.put(HawkConfig.RATING_MDBLIST_ENABLED, it)
                },
            )
        }
        SettingsCard(SettingsCardPosition.MIDDLE) {
            TmdbTextField(
                label = stringResource(R.string.rating_mdblist_key),
                value = mdblistKey,
                onValueChange = {
                    mdblistKey = it
                    KV.put(HawkConfig.RATING_MDBLIST_KEY, it.trim())
                },
                placeholder = stringResource(R.string.rating_mdblist_key_hint),
                enabled = mdblistEnabled,
                masked = true,
                clearable = true,
            )
        }
        SettingsCard(SettingsCardPosition.MIDDLE) {
            SettingsSwitchRow(
                title = stringResource(R.string.rating_trakt_enable),
                subtitle = stringResource(R.string.rating_trakt_public_tip),
                checked = traktEnabled,
                onCheckedChange = {
                    traktEnabled = it
                    KV.put(HawkConfig.RATING_TRAKT_ENABLED, it)
                },
            )
        }
        SettingsCard(SettingsCardPosition.MIDDLE) {
            val signedIn = account != null
            SettingsRow(
                title = stringResource(R.string.rating_trakt_account_title),
                subtitle = if (account == null) {
                    stringResource(R.string.rating_trakt_not_connected)
                } else {
                    stringResource(R.string.rating_trakt_connected, account?.username?.ifBlank { "Trakt" } ?: "Trakt")
                },
                valueText = if (signedIn) null else stringResource(R.string.rating_trakt_connect),
                enabled = traktEnabled,
                onClick = { if (!signedIn) showDevice = true },
            )
        }
        SettingsCard(SettingsCardPosition.LAST) {
            SettingsRow(
                title = stringResource(R.string.rating_trakt_signout),
                enabled = traktEnabled && account != null,
                onClick = {
                    TraktAuth.signOut(context)
                    account = null
                },
            )
        }
    }

    if (showDevice) {
        TraktDeviceDialog(
            onDismiss = { showDevice = false },
            onConnected = { account = TraktAuth.account(context) },
        )
    }
}

/**
 * Trakt 授权弹窗：先拿设备码，自动拉起浏览器，App 在后台轮询，
 * 用户在浏览器里确认后这里直接变成「已连接」。
 */
@Composable
private fun TraktDeviceDialog(onDismiss: () -> Unit, onConnected: () -> Unit) {
    val context = LocalContext.current
    var code by remember { mutableStateOf<TraktAuth.DeviceCode?>(null) }
    var status by remember { mutableStateOf("") }
    val waiting = stringResource(R.string.rating_trakt_waiting)
    val failed = stringResource(R.string.rating_trakt_failed)
    val denied = stringResource(R.string.rating_trakt_denied)
    val expired = stringResource(R.string.rating_trakt_expired)
    val success = stringResource(R.string.rating_trakt_success)

    LaunchedEffect(Unit) {
        val device = TraktAuth.requestDeviceCode()
        if (device == null) {
            status = failed
            return@LaunchedEffect
        }
        code = device
        status = waiting
        runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(device.verificationUrl)))
        }
        val deadline = System.currentTimeMillis() + device.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(device.interval * 1000L)
            val (state, _) = TraktAuth.pollToken(context, device.deviceCode)
            when (state) {
                TraktAuth.Poll.TOKEN -> {
                    TraktAuth.fetchUsername(context, TraktAuth.token(context))
                    status = success
                    onConnected()
                    return@LaunchedEffect
                }
                TraktAuth.Poll.PENDING -> status = waiting
                TraktAuth.Poll.SLOW_DOWN -> delay(2000)
                TraktAuth.Poll.DENIED -> {
                    status = denied
                    return@LaunchedEffect
                }
                TraktAuth.Poll.EXPIRED, TraktAuth.Poll.INVALID -> {
                    status = expired
                    return@LaunchedEffect
                }
                else -> {
                    status = failed
                    return@LaunchedEffect
                }
            }
        }
        status = expired
    }

    AVBoxAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        },
        title = { Text(stringResource(R.string.rating_trakt_device_title)) },
        text = {
            Column {
                Text(stringResource(R.string.rating_trakt_device_tip))
                Text(
                    text = code?.userCode ?: "…",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 4.sp,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                code?.let { device ->
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(device.verificationUrl)))
                            }
                        },
                    ) { Text(stringResource(R.string.rating_trakt_open_browser)) }
                }
                if (status.isNotBlank()) {
                    Text(status, fontSize = 13.sp)
                }
            }
        },
    )
}

@Composable
private fun TmdbTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String? = null,
    errorText: String? = null,
    masked: Boolean = false,
    clearable: Boolean = false,
    enabled: Boolean = true,
    onFocusLost: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    SettingsTextFieldRow(
        label = label,
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .padding(horizontal = CardContentPadding, vertical = FieldVerticalPadding)
            .onFocusChanged { focusState ->
                if (focused && !focusState.isFocused) onFocusLost()
                focused = focusState.isFocused
            },
        placeholder = placeholder,
        enabled = enabled,
        masked = masked,
        clearable = clearable,
        errorText = errorText,
    )
}
