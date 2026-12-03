package com.github.tvbox.osc.data

import android.os.Build
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.util.LOG
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * WebDAV 同步与备份（照 Arcane 的 WebDavHistorySync 语义）：
 * 把收藏 / 观看历史 / 追更一起打成一个 JSON 快照推到 WebDAV，换机或重装后拉回来。
 *
 * 目录结构：<你填的 WebDAV 目录>/AVBox/avbox-backup-yyyyMMdd-HHmmss.json
 */
object WebDavBackup {

    private const val DIR = "AVBox"

    private const val FILE_PREFIX = "avbox-backup-"

    private const val FILE_SUFFIX = ".json"

    private const val PAYLOAD_VERSION = 1

    private val gson = Gson()

    data class CollectItem(
        val vodId: String? = null,
        val sourceKey: String? = null,
        val name: String? = null,
        val pic: String? = null,
        val updateTime: Long = 0L,
    )

    data class HistoryItem(
        val vodId: String? = null,
        val sourceKey: String? = null,
        val name: String? = null,
        val pic: String? = null,
        val playFlag: String? = null,
        val playIndex: Int = 0,
        val playNote: String = "",
        val updateTime: Long = 0L,
    )

    data class FollowItem(
        val vodId: String? = null,
        val sourceKey: String? = null,
        val name: String? = null,
        val pic: String? = null,
        val addedTime: Long = 0L,
        val updateDays: String = "",
        val updateHour: Int = 21,
    )

    data class Payload(
        val version: Int = PAYLOAD_VERSION,
        val createdAt: Long = 0L,
        val device: String = "",
        val collects: List<CollectItem>? = null,
        val history: List<HistoryItem>? = null,
        val follows: List<FollowItem>? = null,
    ) {
        fun countText(): String =
            "收藏 " + (collects?.size ?: 0) + " · 历史 " + (history?.size ?: 0) +
                " · 追更 " + (follows?.size ?: 0)
    }

    data class Snapshot(
        val name: String,
        val size: Long,
        val modified: String,
    )

    /** 打一份快照推到云端，返回文件名。 */
    suspend fun backup(client: WebDavClient): String = withContext(Dispatchers.IO) {
        val payload = buildPayload()
        val json = gson.toJson(payload)
        if (!client.ensureDirectory(DIR)) {
            // 有些服务端不允许 MKCOL，直接往根下写也能用
            LOG.i("echo-webdav mkcol-failed, fallback root")
        }
        val name = FILE_PREFIX + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + FILE_SUFFIX
        val target = DIR + "/" + name
        val ok = client.put(target, json.toByteArray(Charsets.UTF_8))
        if (!ok) {
            val rootOk = client.put(name, json.toByteArray(Charsets.UTF_8))
            if (!rootOk) throw IllegalStateException("上传失败")
            return@withContext name
        }
        name
    }

    suspend fun list(client: WebDavClient): List<Snapshot> = withContext(Dispatchers.IO) {
        val files = runCatching { client.list(DIR) }.getOrElse { client.list("") }
        files.filter { !it.isDir && it.name.startsWith(FILE_PREFIX) }
            .sortedByDescending { it.name }
            .map { Snapshot(it.name, it.size, it.lastModified) }
    }

    suspend fun restore(client: WebDavClient, snapshot: Snapshot): Payload = withContext(Dispatchers.IO) {
        val bytes = runCatching { client.get(DIR + "/" + snapshot.name) }
            .getOrElse { client.get(snapshot.name) }
        val payload = gson.fromJson(String(bytes, Charsets.UTF_8), Payload::class.java)
            ?: throw IllegalStateException("快照内容无法解析")
        applyPayload(payload)
        payload
    }

    suspend fun delete(client: WebDavClient, snapshot: Snapshot): Boolean = withContext(Dispatchers.IO) {
        val first = client.delete(DIR + "/" + snapshot.name)
        if (first) true else client.delete(snapshot.name)
    }

    /** 读一份快照但不落库，用于恢复前给用户看内容。 */
    suspend fun preview(client: WebDavClient, snapshot: Snapshot): Payload = withContext(Dispatchers.IO) {
        val bytes = runCatching { client.get(DIR + "/" + snapshot.name) }
            .getOrElse { client.get(snapshot.name) }
        gson.fromJson(String(bytes, Charsets.UTF_8), Payload::class.java)
            ?: throw IllegalStateException("快照内容无法解析")
    }

    private suspend fun buildPayload(): Payload {
        val collects = AppGraph.collectRepository.getAllVodCollect().map {
            CollectItem(it.vodId, it.sourceKey, it.name, it.pic, it.updateTime)
        }
        val history = runCatching {
            AppGraph.historyRepository
                .observeVodRecords(AppGraph.collectRepository.currentCid())
                .first()
        }.getOrDefault(emptyList()).map {
            HistoryItem(
                vodId = it.id,
                sourceKey = it.sourceKey,
                name = it.name,
                pic = it.pic,
                playFlag = it.playFlag,
                playIndex = it.playIndex,
                playNote = it.playNote,
                updateTime = it.updateTime,
            )
        }
        val follows = runCatching { AppGraph.followRepository.getAll() }.getOrDefault(emptyList()).map {
            FollowItem(it.vodId, it.sourceKey, it.name, it.pic, it.addedTime, it.updateDays, it.updateHour)
        }
        return Payload(
            createdAt = System.currentTimeMillis(),
            device = (Build.MANUFACTURER ?: "") + " " + (Build.MODEL ?: ""),
            collects = collects,
            history = history,
            follows = follows,
        )
    }

    private suspend fun applyPayload(payload: Payload) {
        payload.collects?.forEach { item ->
            if (item.vodId.isNullOrEmpty()) return@forEach
            val info = VodInfo()
            info.id = item.vodId
            info.sourceKey = item.sourceKey
            info.name = item.name
            info.pic = item.pic
            runCatching { AppGraph.collectRepository.insertVodCollect(item.sourceKey, info) }
        }
        payload.history?.forEach { item ->
            if (item.vodId.isNullOrEmpty() || item.sourceKey.isNullOrEmpty()) return@forEach
            val info = VodInfo()
            info.id = item.vodId
            info.sourceKey = item.sourceKey
            info.name = item.name
            info.pic = item.pic
            info.playFlag = item.playFlag
            info.playIndex = item.playIndex
            info.playNote = item.playNote
            info.updateTime = item.updateTime
            runCatching { AppGraph.historyRepository.insertVodRecord(item.sourceKey, info) }
        }
        payload.follows?.forEach { item ->
            if (item.vodId.isNullOrEmpty()) return@forEach
            val info = VodInfo()
            info.id = item.vodId
            info.sourceKey = item.sourceKey
            info.name = item.name
            info.pic = item.pic
            val days = item.updateDays.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
            runCatching { AppGraph.followRepository.upsert(item.sourceKey, info, days, item.updateHour) }
        }
    }

    /** 到点自动同步（照 Arcane 的自动同步：有开关 + 有最小间隔，不重复推）。 */
    suspend fun autoSyncIfDue(): Boolean = withContext(Dispatchers.IO) {
        val config = WebDavSettings.load()
        if (!config.auto || !config.configured) return@withContext false
        val now = System.currentTimeMillis()
        if (now - config.lastSyncAt < WebDavSettings.AUTO_SYNC_INTERVAL_MS) return@withContext false
        runCatching {
            backup(config.client())
            WebDavSettings.markSynced("自动备份成功")
            true
        }.getOrElse {
            LOG.e("WebDav", "auto sync failed", it)
            WebDavSettings.markStatus("自动备份失败")
            false
        }
    }

    fun typeOfPayload(): TypeToken<Payload> = object : TypeToken<Payload>() {}
}
