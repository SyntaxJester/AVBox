@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.github.tvbox.osc.ui.page

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.data.WebDavBackup
import com.github.tvbox.osc.data.WebDavClient
import com.github.tvbox.osc.data.WebDavSettings
import com.github.tvbox.osc.ui.components.AVBoxAlertDialog
import com.github.tvbox.osc.ui.components.AppTopBarScaffold
import com.github.tvbox.osc.ui.components.SettingsCard
import com.github.tvbox.osc.ui.components.SettingsCardPosition
import com.github.tvbox.osc.ui.components.SettingsGroup
import com.github.tvbox.osc.ui.components.SettingsRow
import com.github.tvbox.osc.ui.components.SettingsSwitchRow
import com.github.tvbox.osc.ui.components.TopBarActionBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatTime(millis: Long): String =
    if (millis <= 0L) "-" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

private fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> "-"
    bytes < 1024 -> bytes.toString() + " B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

/**
 * WebDAV 同步与备份（照 Arcane 的设置结构）：
 * 填服务器 → 测试连接 → 立即备份 / 从快照恢复，另有自动同步开关。
 */
@Composable
fun WebDavSettingsScreen(onNavigateBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val saved = remember { WebDavSettings.load() }
    var endpoint by remember { mutableStateOf(saved.endpoint) }
    var username by remember { mutableStateOf(saved.username) }
    var password by remember { mutableStateOf(saved.password) }
    var autoSync by remember { mutableStateOf(saved.auto) }
    var status by remember { mutableStateOf(saved.lastStatus) }
    var lastSyncAt by remember { mutableStateOf(saved.lastSyncAt) }
    var busy by remember { mutableStateOf(false) }
    var snapshots by remember { mutableStateOf<List<WebDavBackup.Snapshot>>(emptyList()) }
    var pendingRestore by remember { mutableStateOf<WebDavBackup.Snapshot?>(null) }
    var pendingDelete by remember { mutableStateOf<WebDavBackup.Snapshot?>(null) }

    fun persist() {
        WebDavSettings.save(
            WebDavSettings.Config(
                endpoint = endpoint.trim(),
                username = username.trim(),
                password = password,
                auto = autoSync,
                lastSyncAt = lastSyncAt,
                lastStatus = status,
            ),
        )
    }

    fun refreshList() {
        val config = WebDavSettings.Config(endpoint, username, password, autoSync)
        if (!config.configured) {
            status = "先填服务器地址"
            return
        }
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { WebDavBackup.list(config.client()) }
            }
            busy = false
            result.onSuccess {
                snapshots = it
                status = if (it.isEmpty()) "云端还没有备份" else "云端 " + it.size + " 份备份"
            }.onFailure {
                status = "列目录失败，检查地址和账号"
            }
        }
    }

    LaunchedEffect(Unit) { refreshList() }

    AppTopBarScaffold(
        titleContent = {
            Text(
                text = "WebDAV 同步与备份",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        navigationIcon = {
            TopBarActionBox(R.drawable.ic_arrow_left, "返回", onClick = onNavigateBack)
        },
    ) { topPad, _ ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Spacer(Modifier.height(topPad + 8.dp))

            SettingsGroup(title = "服务器") {
                SettingsCard(position = SettingsCardPosition.SINGLE) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        OutlinedTextField(
                            value = endpoint,
                            onValueChange = { endpoint = it },
                            label = { Text("服务器地址") },
                            placeholder = { Text("https://dav.example.com/remote.php/dav/files/账号/") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                        )
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("账号") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("密码 / 应用密码") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                        )
                        SettingsRow(
                            title = "测试连接并保存",
                            subtitle = "只连一次服务器，不改动任何文件",
                            enabled = !busy,
                            onClick = {
                                persist()
                                val config = WebDavSettings.Config(endpoint, username, password, autoSync)
                                if (!config.configured) {
                                    status = "先填服务器地址"
                                    return@SettingsRow
                                }
                                busy = true
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        runCatching { config.client().check() }.getOrDefault(false)
                                    }
                                    busy = false
                                    if (ok) {
                                        status = "连接成功"
                                        refreshList()
                                    } else {
                                        status = "连接失败，检查地址 / 账号 / 密码"
                                    }
                                }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            SettingsGroup(title = "同步") {
                SettingsCard(position = SettingsCardPosition.SINGLE) {
                    SettingsSwitchRow(
                        title = "自动备份",
                        subtitle = "开启后每天最多自动备份一次",
                        checked = autoSync,
                        onCheckedChange = {
                            autoSync = it
                            persist()
                        },
                    )
                    SettingsRow(
                        title = "立即备份到云端",
                        subtitle = "收藏、观看历史、追更一起打包",
                        enabled = !busy && endpoint.isNotBlank(),
                        onClick = {
                            persist()
                            busy = true
                            status = "正在备份…"
                            scope.launch {
                                val config = WebDavSettings.Config(endpoint, username, password, autoSync)
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { WebDavBackup.backup(config.client()) }
                                }
                                busy = false
                                result.onSuccess { name ->
                                    lastSyncAt = System.currentTimeMillis()
                                    status = "备份完成：" + name
                                    WebDavSettings.markSynced(status)
                                    refreshList()
                                }.onFailure {
                                    status = "备份失败，检查网络或权限"
                                }
                            }
                        },
                    )
                    SettingsRow(
                        title = "上次同步",
                        subtitle = status.ifBlank { "还没同步过" },
                        valueText = formatTime(lastSyncAt),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            SettingsGroup(title = "云端快照") {
                SettingsCard(position = SettingsCardPosition.SINGLE) {
                    SettingsRow(
                        title = "刷新列表",
                        subtitle = if (busy) "处理中…" else "从云端重新读一遍",
                        enabled = !busy,
                        onClick = { refreshList() },
                    )
                    if (snapshots.isEmpty()) {
                        SettingsRow(
                            title = "暂无备份",
                            subtitle = "点上面的「立即备份到云端」生成第一份",
                        )
                    } else {
                        snapshots.forEach { snapshot ->
                            SettingsRow(
                                title = snapshot.name,
                                subtitle = formatSize(snapshot.size) + " · " + snapshot.modified,
                                enabled = !busy,
                                onClick = { pendingRestore = snapshot },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "恢复只做合并：云端有、本机没有的会补进来，本机已有的不会被删掉。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }

    pendingRestore?.let { snapshot ->
        AVBoxAlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("从这份快照恢复？") },
            text = { Text(snapshot.name + "\n云端内容会合并进本机，不会清空现有数据。") },
            confirmButton = {
                TextButton(onClick = {
                    val target = snapshot
                    pendingRestore = null
                    val config = WebDavSettings.Config(endpoint, username, password, autoSync)
                    busy = true
                    status = "正在恢复…"
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { WebDavBackup.restore(config.client(), target) }
                        }
                        busy = false
                        result.onSuccess { payload ->
                            status = "恢复完成：" + payload.countText()
                        }.onFailure {
                            status = "恢复失败，检查网络或权限"
                        }
                    }
                }) { Text("恢复") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingDelete = snapshot
                    pendingRestore = null
                }) { Text("删除这份") }
            },
        )
    }

    pendingDelete?.let { snapshot ->
        AVBoxAlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这份云端备份？") },
            text = { Text(snapshot.name + "\n删掉之后云端就找不回来了。") },
            confirmButton = {
                TextButton(onClick = {
                    val target = snapshot
                    pendingDelete = null
                    val config = WebDavSettings.Config(endpoint, username, password, autoSync)
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { WebDavBackup.delete(config.client(), target) }
                        }
                        refreshList()
                    }
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
}
