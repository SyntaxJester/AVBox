package com.github.tvbox.osc.player.ui

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.event.RefreshEvent
import com.github.tvbox.osc.player.danmu.DanmakuEpisode
import com.github.tvbox.osc.player.danmu.DanmakuPrefs
import com.github.tvbox.osc.player.danmu.DanmakuProviders
import com.github.tvbox.osc.player.danmu.DanmakuSource
import com.github.tvbox.osc.player.state.DanmuSettingSheetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.greenrobot.eventbus.EventBus

private enum class DanmuPage { MAIN, FILTER, PROVIDERS, MATCH }

private fun applySettings(reload: Boolean) {
    EventBus.getDefault().post(RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, reload))
}

@Composable
fun DanmuSettingSheet(sheet: DanmuSettingSheetState, onDismiss: () -> Unit) {
    var page by remember { mutableStateOf(DanmuPage.MAIN) }
    PlayerDialog(onDismiss = onDismiss) {
        when (page) {
            DanmuPage.MAIN -> DanmuMainPage(
                sheet = sheet,
                onDismiss = onDismiss,
                onPage = { page = it },
            )
            DanmuPage.FILTER -> DanmuFilterPage(onBack = { page = DanmuPage.MAIN })
            DanmuPage.PROVIDERS -> DanmuProviderPage(onBack = { page = DanmuPage.MAIN })
            DanmuPage.MATCH -> DanmuMatchPage(sheet = sheet, onBack = { page = DanmuPage.MAIN })
        }
    }
}

@Composable
private fun DanmuMainPage(
    sheet: DanmuSettingSheetState,
    onDismiss: () -> Unit,
    onPage: (DanmuPage) -> Unit,
) {
    val dismissThen = LocalPlayerSheetDismissThen.current
    SheetPanel(width = playerDim(R.dimen.vs_640)) {
        var enabled by remember { mutableStateOf(DanmakuPrefs.isEnabled()) }
        var gradient by remember { mutableStateOf(DanmakuPrefs.look().gradient) }
        var fancy by remember { mutableStateOf(DanmakuPrefs.look().fancy) }
        var gradientPercent by remember { mutableStateOf(DanmakuPrefs.look().gradientPercent.toFloat()) }
        var fancyPercent by remember { mutableStateOf(DanmakuPrefs.look().fancyPercent.toFloat()) }
        var area by remember { mutableStateOf(DanmakuPrefs.look().area * 100f) }
        var opacity by remember { mutableStateOf(DanmakuPrefs.look().opacity * 100f) }
        var size by remember { mutableStateOf(DanmakuPrefs.look().size) }
        var weight by remember { mutableStateOf(DanmakuPrefs.look().fontWeight.toFloat()) }
        var speed by remember { mutableStateOf(DanmakuPrefs.look().speed * 100f) }
        var density by remember { mutableStateOf(DanmakuPrefs.filter().density.toFloat()) }
        var whitePercent by remember { mutableStateOf(DanmakuPrefs.look().whiteColorPercent.toFloat()) }
        var offset by remember { mutableStateOf(DanmakuPrefs.offsetMs()) }

        Spacer(Modifier.height(playerDim(R.dimen.vs_20)))
        SheetHeaderRow(title = stringResource(R.string.danmu_settings)) {
            SheetTextAction(
                text = stringResource(R.string.theme_reset),
                padding = 0.dp,
                fontSizeRes = R.dimen.ts_22,
                onClick = {
                    sheet.onReset()
                    val look = DanmakuPrefs.look()
                    enabled = DanmakuPrefs.isEnabled()
                    gradient = look.gradient
                    fancy = look.fancy
                    gradientPercent = look.gradientPercent.toFloat()
                    fancyPercent = look.fancyPercent.toFloat()
                    area = look.area * 100f
                    opacity = look.opacity * 100f
                    size = look.size
                    weight = look.fontWeight.toFloat()
                    speed = look.speed * 100f
                    density = DanmakuPrefs.filter().density.toFloat()
                    whitePercent = look.whiteColorPercent.toFloat()
                    offset = DanmakuPrefs.offsetMs()
                },
            )
        }
        Spacer(Modifier.height(playerDim(R.dimen.vs_8)))

        Column(
            Modifier
                .height(playerDim(R.dimen.vs_640))
                .verticalScroll(rememberScrollState()),
        ) {
            DanmuSwitchRow(stringResource(R.string.danmu_show), enabled) { checked ->
                enabled = checked
                DanmakuPrefs.setEnabled(checked)
                applySettings(false)
            }

            DanmuSwitchRow(stringResource(R.string.danmu_gradient), gradient, enabled) { checked ->
                gradient = checked
                DanmakuPrefs.setGradient(checked)
                applySettings(true)
            }
            DanmuSlider(
                label = stringResource(R.string.danmu_gradient_percent),
                value = gradientPercent,
                range = 0f..100f,
                valueText = "${gradientPercent.toInt()}%",
                enabled = enabled && gradient,
            ) {
                gradientPercent = it
                DanmakuPrefs.setGradientPercent(it.toInt())
                applySettings(true)
            }

            DanmuSwitchRow(stringResource(R.string.danmu_fancy), fancy, enabled) { checked ->
                fancy = checked
                DanmakuPrefs.setFancy(checked)
                applySettings(true)
            }
            DanmuSlider(
                label = stringResource(R.string.danmu_fancy_percent),
                value = fancyPercent,
                range = 0f..60f,
                valueText = "${fancyPercent.toInt()}%",
                enabled = enabled && fancy,
            ) {
                fancyPercent = it
                DanmakuPrefs.setFancyPercent(it.toInt())
                applySettings(true)
            }

            DanmuSlider(
                label = stringResource(R.string.danmu_area),
                value = area,
                range = 0f..100f,
                valueText = "${area.toInt()}%",
                enabled = enabled,
            ) {
                area = it
                DanmakuPrefs.setArea(it / 100f)
                applySettings(false)
            }

            DanmuSlider(
                label = stringResource(R.string.danmu_alpha),
                value = opacity,
                range = 0f..100f,
                valueText = "${opacity.toInt()}%",
                enabled = enabled,
            ) {
                opacity = it
                DanmakuPrefs.setOpacity(it / 100f)
                applySettings(false)
            }

            DanmuSlider(
                label = stringResource(R.string.danmu_size),
                value = size,
                range = 0f..36f,
                valueText = "${size.toInt()}",
                enabled = enabled,
            ) {
                size = it
                DanmakuPrefs.setSize(it)
                applySettings(false)
            }

            DanmuSlider(
                label = stringResource(R.string.danmu_font_weight),
                value = weight,
                range = 0f..100f,
                valueText = "${weight.toInt()}",
                enabled = enabled,
            ) {
                weight = it
                DanmakuPrefs.setFontWeight(it.toInt())
                applySettings(false)
            }

            DanmuSlider(
                label = stringResource(R.string.danmu_speed),
                value = speed,
                range = 0f..150f,
                valueText = String.format(java.util.Locale.US, "%.1fx", speed / 100f),
                enabled = enabled,
            ) {
                speed = it
                DanmakuPrefs.setSpeed(it / 100f)
                applySettings(false)
            }

            DanmuSlider(
                label = stringResource(R.string.danmu_density),
                value = density,
                range = 0f..100f,
                valueText = "${density.toInt()}",
                enabled = enabled,
            ) {
                density = it
                DanmakuPrefs.setDensity(it.toInt())
                applySettings(true)
            }

            DanmuSlider(
                label = stringResource(R.string.danmu_white_color),
                value = whitePercent,
                range = 0f..100f,
                valueText = "${whitePercent.toInt()}%",
                enabled = enabled,
            ) {
                whitePercent = it
                DanmakuPrefs.setWhiteColorPercent(it.toInt())
                applySettings(true)
            }

            Spacer(Modifier.height(playerDim(R.dimen.vs_10)))

            SheetLabelRow(stringResource(R.string.danmu_section_more)) {
                SheetButton(
                    text = stringResource(R.string.danmu_type_block),
                    onClick = { onPage(DanmuPage.FILTER) },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(playerDim(R.dimen.vs_10)))
                SheetButton(
                    text = stringResource(R.string.danmu_provider),
                    onClick = { onPage(DanmuPage.PROVIDERS) },
                    modifier = Modifier.weight(1f),
                )
            }

            SheetLabelRow(stringResource(R.string.danmu_match)) {
                SheetButton(
                    text = stringResource(R.string.danmu_match_button),
                    onClick = { onPage(DanmuPage.MATCH) },
                    modifier = Modifier.weight(1f),
                )
            }

            SheetLabelRow(stringResource(R.string.danmu_offset)) {
                val text = if (offset == 0L) {
                    stringResource(R.string.danmu_offset_none)
                } else {
                    String.format(java.util.Locale.US, "%+.1fs", offset / 1000f)
                }
                SheetStepper(
                    valueText = text,
                    onMinus = {
                        offset = (offset - 500L).coerceAtLeast(-30_000L)
                        DanmakuPrefs.setOffsetMs(offset)
                        applySettings(true)
                    },
                    onPlus = {
                        offset = (offset + 500L).coerceAtMost(30_000L)
                        DanmakuPrefs.setOffsetMs(offset)
                        applySettings(true)
                    },
                )
            }

            Spacer(Modifier.height(playerDim(R.dimen.vs_10)))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = playerDim(R.dimen.vs_30)),
            ) {
                SheetButton(
                    text = stringResource(R.string.common_close),
                    onClick = { dismissThen { onDismiss() } },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(playerDim(R.dimen.vs_20)))
    }
}

@Composable
private fun DanmuFilterPage(onBack: () -> Unit) {
    val filter = remember { DanmakuPrefs.filter() }
    var rolling by remember { mutableStateOf(filter.rolling) }
    var top by remember { mutableStateOf(filter.top) }
    var bottom by remember { mutableStateOf(filter.bottom) }
    var color by remember { mutableStateOf(filter.color) }
    var deduplicate by remember { mutableStateOf(filter.deduplicate) }
    var avoidSubtitles by remember { mutableStateOf(filter.avoidSubtitles) }
    var words by remember { mutableStateOf(filter.blockedWords.joinToString("\n")) }

    SheetPanel(width = playerDim(R.dimen.vs_640)) {
        Spacer(Modifier.height(playerDim(R.dimen.vs_20)))
        SheetHeaderRow(title = stringResource(R.string.danmu_type_block)) {
            SheetTextAction(
                text = stringResource(R.string.common_back),
                padding = 0.dp,
                fontSizeRes = R.dimen.ts_22,
                onClick = onBack,
            )
        }
        Spacer(Modifier.height(playerDim(R.dimen.vs_8)))
        Column(
            Modifier
                .height(playerDim(R.dimen.vs_520))
                .verticalScroll(rememberScrollState()),
        ) {
            DanmuSwitchRow(stringResource(R.string.danmu_type_rolling), rolling) {
                rolling = it
                DanmakuPrefs.setType(DanmakuPrefs.KEY_ROLLING, it)
                applySettings(true)
            }
            DanmuSwitchRow(stringResource(R.string.danmu_type_top), top) {
                top = it
                DanmakuPrefs.setType(DanmakuPrefs.KEY_TOP, it)
                applySettings(true)
            }
            DanmuSwitchRow(stringResource(R.string.danmu_type_bottom), bottom) {
                bottom = it
                DanmakuPrefs.setType(DanmakuPrefs.KEY_BOTTOM, it)
                applySettings(true)
            }
            DanmuSwitchRow(stringResource(R.string.danmu_type_color), color) {
                color = it
                DanmakuPrefs.setType(DanmakuPrefs.KEY_COLOR, it)
                applySettings(true)
            }
            DanmuSwitchRow(stringResource(R.string.danmu_type_dedup), deduplicate) {
                deduplicate = it
                DanmakuPrefs.setType(DanmakuPrefs.KEY_DEDUPLICATE, it)
                applySettings(true)
            }
            DanmuSwitchRow(stringResource(R.string.danmu_type_avoid), avoidSubtitles) {
                avoidSubtitles = it
                DanmakuPrefs.setType(DanmakuPrefs.KEY_AVOID_SUBTITLES, it)
                applySettings(false)
            }

            Spacer(Modifier.height(playerDim(R.dimen.vs_10)))
            Text(
                text = stringResource(R.string.danmu_blocked_words, DanmakuPrefs.blockedWords().size),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = playerTextSize(R.dimen.ts_20),
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = playerDim(R.dimen.vs_30)),
            )
            Spacer(Modifier.height(playerDim(R.dimen.vs_5)))
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = playerDim(R.dimen.vs_30))
                    .height(playerDim(R.dimen.vs_160))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, androidx.compose.foundation.shape.RoundedCornerShape(playerDim(R.dimen.vs_15)))
                    .padding(playerDim(R.dimen.vs_15)),
            ) {
                BasicTextField(
                    value = words,
                    onValueChange = {
                        words = it
                        DanmakuPrefs.setBlockedWords(it)
                        applySettings(true)
                    },
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = playerTextSize(R.dimen.ts_18),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (words.isEmpty()) {
                    Text(
                        text = stringResource(R.string.danmu_blocked_hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = playerTextSize(R.dimen.ts_18),
                    )
                }
            }
            Spacer(Modifier.height(playerDim(R.dimen.vs_10)))
            Row(Modifier.padding(horizontal = playerDim(R.dimen.vs_30))) {
                SheetButton(
                    text = stringResource(R.string.common_back),
                    onClick = onBack,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(playerDim(R.dimen.vs_20)))
    }
}

@Composable
private fun DanmuProviderPage(onBack: () -> Unit) {
    val context = LocalContext.current
    var providers by remember { mutableStateOf(DanmakuProviders.all()) }
    var current by remember { mutableStateOf(DanmakuProviders.current().id) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var appId by remember { mutableStateOf("") }
    var appSecret by remember { mutableStateOf("") }

    SheetPanel(width = playerDim(R.dimen.vs_640)) {
        Spacer(Modifier.height(playerDim(R.dimen.vs_20)))
        SheetHeaderRow(title = stringResource(R.string.danmu_provider)) {
            SheetTextAction(
                text = stringResource(R.string.common_back),
                padding = 0.dp,
                fontSizeRes = R.dimen.ts_22,
                onClick = onBack,
            )
        }
        Spacer(Modifier.height(playerDim(R.dimen.vs_8)))
        Column(
            Modifier
                .height(playerDim(R.dimen.vs_640))
                .verticalScroll(rememberScrollState()),
        ) {
            for (p in providers) {
                SheetLabelRow(p.name) {
                    SheetButton(
                        text = if (p.id == current) stringResource(R.string.danmu_provider_current) else stringResource(R.string.danmu_provider_use),
                        selected = p.id == current,
                        onClick = {
                            current = p.id
                            DanmakuProviders.select(p.id)
                            Toast.makeText(context, context.getString(R.string.danmu_provider_switched, p.name), Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (!p.builtIn) {
                        Spacer(Modifier.width(playerDim(R.dimen.vs_10)))
                        SheetButton(
                            text = stringResource(R.string.common_delete),
                            onClick = {
                                DanmakuProviders.removeCustom(p.id)
                                providers = DanmakuProviders.all()
                                current = DanmakuProviders.current().id
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(playerDim(R.dimen.vs_10)))
            Text(
                text = stringResource(R.string.danmu_provider_add),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = playerTextSize(R.dimen.ts_20),
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = playerDim(R.dimen.vs_30)),
            )
            Spacer(Modifier.height(playerDim(R.dimen.vs_5)))
            Column(Modifier.padding(horizontal = playerDim(R.dimen.vs_30))) {
                SheetInput(value = name, onValueChange = { name = it }, hint = stringResource(R.string.danmu_provider_name), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(playerDim(R.dimen.vs_8)))
                SheetInput(value = url, onValueChange = { url = it }, hint = stringResource(R.string.danmu_provider_url), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(playerDim(R.dimen.vs_8)))
                SheetInput(value = appId, onValueChange = { appId = it }, hint = stringResource(R.string.danmu_provider_appid), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(playerDim(R.dimen.vs_8)))
                SheetInput(value = appSecret, onValueChange = { appSecret = it }, hint = stringResource(R.string.danmu_provider_secret), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(playerDim(R.dimen.vs_10)))
                SheetButton(
                    text = stringResource(R.string.danmu_provider_save),
                    onClick = {
                        val created = DanmakuProviders.addCustom(name, url, appId, appSecret)
                        if (created == null) {
                            Toast.makeText(context, context.getString(R.string.danmu_provider_invalid), Toast.LENGTH_SHORT).show()
                        } else {
                            name = ""
                            url = ""
                            appId = ""
                            appSecret = ""
                            providers = DanmakuProviders.all()
                            Toast.makeText(context, context.getString(R.string.danmu_provider_saved), Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(playerDim(R.dimen.vs_10)))
            Text(
                text = stringResource(R.string.danmu_provider_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = playerTextSize(R.dimen.ts_18),
                modifier = Modifier.padding(horizontal = playerDim(R.dimen.vs_30)),
            )
        }
        Spacer(Modifier.height(playerDim(R.dimen.vs_20)))
    }
}

@Composable
private fun DanmuMatchPage(sheet: DanmuSettingSheetState, onBack: () -> Unit) {
    val context = LocalContext.current
    val dismissThen = LocalPlayerSheetDismissThen.current
    val handler = remember { Handler(Looper.getMainLooper()) }
    var name by remember { mutableStateOf(sheet.vodName) }
    var episode by remember { mutableStateOf(sheet.episode) }
    var results by remember { mutableStateOf(emptyList<DanmakuEpisode>()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    val search: (String, String) -> Unit = { n, ep ->
        if (n.trim().length < 2) {
            Toast.makeText(context, context.getString(R.string.danmu_match_need_name), Toast.LENGTH_SHORT).show()
        } else {
            loading = true
            status = ""
            results = emptyList()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                val list = runCatching { DanmakuSource.search(n, ep) }.getOrDefault(emptyList())
                withContext(Dispatchers.Main.immediate) {
                    loading = false
                    results = list
                    status = if (list.isEmpty()) context.getString(R.string.danmu_match_empty) else ""
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (sheet.vodName.isNotBlank()) search(sheet.vodName, sheet.episode)
    }

    SheetPanel(width = playerDim(R.dimen.vs_960)) {
        Spacer(Modifier.height(playerDim(R.dimen.vs_20)))
        SheetHeaderRow(title = stringResource(R.string.danmu_match)) {
            SheetTextAction(
                text = stringResource(R.string.common_back),
                padding = 0.dp,
                fontSizeRes = R.dimen.ts_22,
                onClick = onBack,
            )
        }
        Spacer(Modifier.height(playerDim(R.dimen.vs_8)))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = playerDim(R.dimen.vs_30)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SheetInput(
                value = name,
                onValueChange = { name = it },
                hint = stringResource(R.string.danmu_match_name),
                modifier = Modifier.weight(2f),
            )
            Spacer(Modifier.width(playerDim(R.dimen.vs_10)))
            SheetInput(
                value = episode,
                onValueChange = { episode = it },
                hint = stringResource(R.string.danmu_match_episode),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(playerDim(R.dimen.vs_10)))
            SheetButton(
                text = stringResource(R.string.common_search),
                onClick = { search(name, episode) },
            )
        }
        Spacer(Modifier.height(playerDim(R.dimen.vs_10)))
        Box(
            Modifier
                .height(playerDim(R.dimen.vs_480))
                .padding(horizontal = playerDim(R.dimen.vs_30)),
        ) {
            when {
                loading -> SheetLoading(size = playerDim(R.dimen.vs_50))
                results.isEmpty() -> Text(
                    text = status.ifEmpty { stringResource(R.string.danmu_match_hint) },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = playerTextSize(R.dimen.ts_18),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(playerDim(R.dimen.vs_5))) {
                    itemsIndexed(results) { _, item ->
                        SheetButton(
                            text = item.label,
                            onClick = {
                                loading = true
                                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                                    val xml = runCatching { DanmakuSource.load(item.episodeId) }.getOrNull()
                                    withContext(Dispatchers.Main.immediate) {
                                        loading = false
                                        if (xml.isNullOrEmpty()) {
                                            Toast.makeText(context, context.getString(R.string.danmu_match_failed), Toast.LENGTH_SHORT).show()
                                        } else {
                                            sheet.onLoad(xml)
                                            dismissThen { onBack() }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(playerDim(R.dimen.vs_20)))
    }
}

@Composable
private fun DanmuSwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    SheetLabelRow(label) {
        SheetButton(
            text = stringResource(if (checked) R.string.danmu_on else R.string.danmu_off),
            selected = checked,
            onClick = { if (enabled) onChange(!checked) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DanmuSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = playerDim(R.dimen.vs_30)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = playerTextSize(R.dimen.ts_20),
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(playerDim(R.dimen.vs_120)),
        )
        Slider(
            value = value,
            onValueChange = { if (enabled) onChange(it) },
            valueRange = range,
            enabled = enabled,
            modifier = Modifier
                .weight(1f)
                .padding(start = playerDim(R.dimen.vs_20)),
        )
        Text(
            text = valueText,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = playerTextSize(R.dimen.ts_18),
            modifier = Modifier.width(playerDim(R.dimen.vs_70)),
        )
    }
}
