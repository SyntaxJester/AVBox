package com.github.tvbox.osc.data

import com.github.tvbox.osc.util.KV

/**
 * WebDAV 同步与备份的配置（照 Arcane 的那套设置项：地址 / 账号 / 密码 / 自动同步）。
 * 存在本地 KV 里，不上传任何别的地方。
 */
object WebDavSettings {

    private const val K_ENDPOINT = "webdav_endpoint"
    private const val K_USER = "webdav_username"
    private const val K_PASSWORD = "webdav_password"
    private const val K_AUTO = "webdav_auto_sync"
    private const val K_LAST_SYNC = "webdav_last_sync"
    private const val K_LAST_STATUS = "webdav_last_status"

    /** 自动同步的最小间隔：同一台设备不会反复往云端推。 */
    const val AUTO_SYNC_INTERVAL_MS = 12 * 60 * 60 * 1000L

    data class Config(
        val endpoint: String = "",
        val username: String = "",
        val password: String = "",
        val auto: Boolean = false,
        val lastSyncAt: Long = 0L,
        val lastStatus: String = "",
    ) {
        val configured: Boolean get() = endpoint.isNotBlank()

        fun client(): WebDavClient = WebDavClient(endpoint, username, password)
    }

    fun load(): Config = Config(
        endpoint = KV.get<String>(K_ENDPOINT) ?: "",
        username = KV.get<String>(K_USER) ?: "",
        password = KV.get<String>(K_PASSWORD) ?: "",
        auto = KV.get<Boolean>(K_AUTO) ?: false,
        lastSyncAt = KV.get<Long>(K_LAST_SYNC) ?: 0L,
        lastStatus = KV.get<String>(K_LAST_STATUS) ?: "",
    )

    fun save(config: Config) {
        KV.put(K_ENDPOINT, config.endpoint)
        KV.put(K_USER, config.username)
        KV.put(K_PASSWORD, config.password)
        KV.put(K_AUTO, config.auto)
        KV.put(K_LAST_SYNC, config.lastSyncAt)
        KV.put(K_LAST_STATUS, config.lastStatus)
    }

    fun markSynced(status: String) {
        KV.put(K_LAST_SYNC, System.currentTimeMillis())
        KV.put(K_LAST_STATUS, status)
    }

    fun markStatus(status: String) {
        KV.put(K_LAST_STATUS, status)
    }
}
