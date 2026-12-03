package com.github.tvbox.osc.util.ratings

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 评分缓存，照 Yumilo 的 NirGSf 搬：
 *  - 内存里一份 LRU（32 条），按访问顺序淘汰
 *  - 磁盘用 JSON 存 `{"media":..,"time":..,"ratings":[{"source":..,"value":..}]}`，
 *    文件名是 media key 的 SHA-256，写在 noBackupFilesDir，读不到了再回落到 cacheDir
 *  - 空结果也记，但只在短时间内复用；有分数的一直复用
 *  - 单个文件超过 32KB 直接不认，避免脏文件拖慢加载
 */
class RatingsStore(context: Context) {

    private val context = context.applicationContext

    private val permanentDir: File
        get() = File(context.noBackupFilesDir, DIR_NAME)

    private val tempDir: File
        get() = File(context.cacheDir, DIR_NAME)

    private class Record(val time: Long, val ratings: List<RatingsApi.Rating>)

    private val memory = object : LinkedHashMap<String, Record>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Record>?): Boolean = size > MAX_MEMORY
    }

    /** 取缓存。内存命中直接给；没有再读磁盘。 */
    fun get(media: RatingsApi.MediaId): List<RatingsApi.Rating>? = getByKey(media.key)

    fun put(media: RatingsApi.MediaId, ratings: List<RatingsApi.Rating>) = putByKey(media.key, ratings)

    /**
     * 按任意键存取。评分入口现在可能拿不到 tmdb/imdb 编号（片名直搜），
     * 那种情况用「片名|年份」当键，同样能落盘。
     */
    fun getByKey(key: String): List<RatingsApi.Rating>? {
        synchronized(memory) {
            memory[key]?.let { return it.ratings }
        }
        val record = readDisk(key) ?: return null
        synchronized(memory) { memory[key] = record }
        return record.ratings
    }

    fun putByKey(key: String, ratings: List<RatingsApi.Rating>) {
        val record = Record(System.currentTimeMillis(), ratings)
        synchronized(memory) { memory[key] = record }
        writeDisk(key, record)
    }

    private fun readDisk(key: String): Record? {
        for (dir in arrayOf(permanentDir, tempDir)) {
            val file = fileOf(key, dir)
            if (!file.isFile) continue
            if (file.length() > MAX_FILE_BYTES) continue
            val record = runCatching { parseRecord(file.readText(), key) }.getOrNull()
            if (record != null) return record
        }
        return null
    }

    private fun parseRecord(text: String, key: String): Record? {
        val root = JSONObject(text)
        if (root.optString("media") != key) return null
        val time = root.optLong("time", 0L)
        val array = root.optJSONArray("ratings") ?: JSONArray()
        val ratings = ArrayList<RatingsApi.Rating>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val source = item.optString("source")
            val platform = RatingsApi.Platform.values().firstOrNull { it.source == source } ?: continue
            val value = item.optString("value")
            if (value.isBlank()) continue
            ratings.add(RatingsApi.Rating(platform, value))
        }
        // 空结果只在一个短窗口内复用，过期了重新问接口
        if (ratings.isEmpty()) {
            val age = System.currentTimeMillis() - time
            if (age < 0 || age > EMPTY_TTL_MS) return null
        }
        return Record(time, ratings)
    }

    private fun writeDisk(key: String, record: Record) {
        val dir = permanentDir
        if (!dir.isDirectory && !dir.mkdirs()) return
        val array = JSONArray()
        for (rating in record.ratings) {
            array.put(JSONObject().put("source", rating.platform.source).put("value", rating.value))
        }
        val payload = JSONObject()
            .put("media", key)
            .put("time", record.time)
            .put("ratings", array)
            .toString()
        val target = fileOf(key, dir)
        val temp = File(dir, target.name + ".tmp")
        runCatching {
            temp.writeText(payload)
            if (!temp.renameTo(target)) {
                temp.delete()
            }
        }
    }

    /** 清掉某个条目的缓存（现在没用到，留给以后手动刷新）。 */
    fun remove(media: RatingsApi.MediaId) = removeKey(media.key)

    fun removeKey(key: String) {
        synchronized(memory) { memory.remove(key) }
        runCatching { fileOf(key, permanentDir).delete() }
        runCatching { fileOf(key, tempDir).delete() }
    }

    private fun fileOf(key: String, dir: File): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(dir, "$name.json")
    }

    companion object {
        private const val DIR_NAME = "mdblist-ratings-v1"
        private const val MAX_MEMORY = 32
        private const val MAX_FILE_BYTES = 32 * 1024L
        private const val EMPTY_TTL_MS = 10 * 60 * 1000L

        @Volatile
        private var instance: RatingsStore? = null

        fun get(context: Context): RatingsStore {
            return instance ?: synchronized(this) {
                instance ?: RatingsStore(context).also { instance = it }
            }
        }
    }
}
