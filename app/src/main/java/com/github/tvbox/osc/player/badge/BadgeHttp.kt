package com.github.tvbox.osc.player.badge

import android.content.Context

import com.github.tvbox.osc.util.LOG

import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.dnsoverhttps.DnsOverHttps

/**
 * 媒体徽章的专用网络通道。
 *
 * 目标：**不挂代理也能把订阅和配图拉下来**（照 Arcane 的路子）。
 *
 *  - DNS 走 DoH（doh.pub，失败退回系统 DNS）：raw.githubusercontent.com 这类域名
 *    在国内经常被 DNS 污染，普通解析拿到的是错 IP，直连必然超时；自己解一遍就好了。
 *  - 跟随系统代理/VPN：上一版这里强制 Proxy.NO_PROXY，用户挂梯也完全用不上，
 *    图片只能拉文字徽章；现在改成跟随系统（没配代理就是直连，配了就走代理）。
 *  - GitHub 直连拉不动时按顺序换镜像：jsDelivr → ghfast → gh-proxy → gitmirror。
 *    第一次发现直连不通就直接把镜像提到前面，后面几百张图不至于每张都先等一次超时。
 */
object BadgeHttp {

    private const val CONNECT_TIMEOUT = 6L

    private const val READ_TIMEOUT = 12L

    private const val CALL_TIMEOUT = 25L

    private const val MAX_PACK_BYTES = 8 * 1024 * 1024

    private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024

    private const val DIR_REMOTE = "badge_remote"

    private const val PREFIX_GHFAST = "https://ghfast.top/"

    private const val PREFIX_GHPROXY = "https://gh-proxy.com/"

    private const val PREFIX_GHMIRROR = "https://raw.gitmirror.com/"
    private const val PREFIX_GHPROXY_NET = "https://ghproxy.net/"
    private const val PREFIX_GH_PROXY_NET = "https://gh-proxy.net/"
    private const val PREFIX_STATICALLY = "https://cdn.statically.io/gh/"

    private const val RAW_GITHUB = "https://raw.githubusercontent.com/"

    private const val GITHUB = "https://github.com/"

    @Volatile
    private var cachedClient: OkHttpClient? = null

    /** 直连 GitHub 失败过一次之后，后面优先走镜像，省掉每张图的一次超时。 */
    private val mirrorFirst = AtomicBoolean(false)

    // ------------------------------------------------------------------ 客户端

    private fun buildDohDns(): Dns? = runCatching {
        val bootstrap = OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT, TimeUnit.SECONDS)
            .build()
        val doh = DnsOverHttps.Builder()
            .client(bootstrap)
            .url("https://doh.pub/dns-query".toHttpUrl())
            .includeIPv6(false)
            .build()
        object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = try {
                doh.lookup(hostname).ifEmpty { Dns.SYSTEM.lookup(hostname) }
            } catch (e: Exception) {
                Dns.SYSTEM.lookup(hostname)
            }
        }
    }.onFailure { LOG.e("echo-badge doh-init " + it.message) }.getOrNull()

    fun client(): OkHttpClient {
        cachedClient?.let { return it }
        synchronized(this) {
            cachedClient?.let { return it }
            val builder = OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT, TimeUnit.SECONDS)
                .callTimeout(CALL_TIMEOUT, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
            buildDohDns()?.let { builder.dns(it) }
            val built = builder.build()
            cachedClient = built
            return built
        }
    }

    // ------------------------------------------------------------------ 镜像

    /** 同一个资源的所有可用地址，第一个是首选。 */
    fun candidates(url: String): List<String> {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return listOf(clean)
        val mirrors = mirrorsOf(clean)
        if (mirrors.isEmpty()) return listOf(clean)
        val out = LinkedHashSet<String>()
        if (mirrorFirst.get()) {
            out.addAll(mirrors)
            out.add(clean)
        } else {
            out.add(clean)
            out.addAll(mirrors)
        }
        return out.toList()
    }

    private fun mirrorsOf(url: String): List<String> {
        val out = ArrayList<String>(4)
        if (url.startsWith(RAW_GITHUB)) {
            val rest = url.removePrefix(RAW_GITHUB)
            val parts = rest.split("/", limit = 4)
            if (parts.size >= 4 && parts[3].isNotBlank()) {
                // jsDelivr 的 gh 通道：owner/repo@branch/path，国内能直连
                out.add("https://cdn.jsdelivr.net/gh/" + parts[0] + "/" + parts[1] + "@" + parts[2] + "/" + parts[3])
            }
            out.add(PREFIX_GHPROXY_NET + url)
            out.add(PREFIX_GH_PROXY_NET + url)
            out.add(PREFIX_GHFAST + url)
            out.add(PREFIX_GHPROXY + url)
            out.add(PREFIX_STATICALLY + parts[0] + "/" + parts[1] + "/" + parts[2] + "/" + parts[3])
            out.add(PREFIX_GHMIRROR + rest)
        } else if (url.startsWith(GITHUB) && (url.contains("/raw/") || url.contains("/releases/download/"))) {
            out.add(PREFIX_GHFAST + url)
            out.add(PREFIX_GHPROXY + url)
        }
        return out
    }

    // ------------------------------------------------------------------ 请求

    private fun get(url: String, maxBytes: Int, binary: Boolean): ByteArray? {
        val chain = candidates(url)
        for ((index, target) in chain.withIndex()) {
            val bytes = runCatching {
                val request = Request.Builder()
                    .url(target)
                    .header("Accept", if (binary) "image/*,*/*" else "application/json,text/plain,*/*")
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AVBox")
                    .header("Referer", originOf(target))
                    .build()
                client().newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP " + response.code)
                    val body = response.body.bytes()
                    if (body.isEmpty()) throw IOException("empty body")
                    if (body.size > maxBytes) throw IOException("body too large")
                    body
                }
            }.onFailure {
                LOG.e("echo-badge http-fail " + it.message + " " + target)
            }.getOrNull()
            if (bytes != null) {
                // 直连（第 0 个候选）趴了，说明这条路不通，后面直接先试镜像
                if (index == 0 && chain.size > 1 && isGithub(url)) mirrorFirst.set(true)
                return bytes
            }
        }
        return null
    }

    /** 有些图床检查 Referer，补上同源地址，避免 403。 */
    private fun originOf(url: String): String = runCatching {
        val parsed = url.toHttpUrl()
        parsed.scheme + "://" + parsed.host + "/"
    }.getOrDefault("")

    private fun isGithub(url: String): Boolean = url.startsWith(RAW_GITHUB) || url.startsWith(GITHUB)

    fun fetchText(url: String): String? =
        get(url, MAX_PACK_BYTES, binary = false)?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }

    fun fetchBytes(url: String, maxBytes: Int = MAX_IMAGE_BYTES): ByteArray? = get(url, maxBytes, binary = true)

    // ------------------------------------------------------------------ 图片缓存

    private fun cacheDir(context: Context): File {
        val dir = File(context.cacheDir, DIR_REMOTE)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun fileName(url: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(url.trim().toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(48)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString() + extensionOf(url)
    }

    private fun extensionOf(url: String): String {
        val path = runCatching { url.substringBefore('?').substringBefore('#') }.getOrDefault(url)
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "svg", "png", "webp", "jpg", "jpeg", "gif" -> "." + ext
            else -> if (url.contains("svg")) ".svg" else ".img"
        }
    }

    /**
     * 远程徽章图：先看本地缓存，没有就下下来落盘。返回本地文件，拿不到返回 null。
     * 这样播放时用的是 File，跟挂不挂代理、当时网通不通都没关系。
     */
    fun image(context: Context, url: String): File? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val dir = cacheDir(context)
        val file = File(dir, fileName(url))
        if (file.isFile && file.length() > 0L) return file
        val bytes = fetchBytes(url) ?: return null
        return runCatching {
            val tmp = File(dir, file.name + ".tmp")
            tmp.writeBytes(bytes)
            if (file.exists()) file.delete()
            if (tmp.renameTo(file)) file else {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
                file
            }
        }.onFailure { LOG.e("echo-badge image-cache " + it.message) }.getOrNull()
    }

    private val HEX = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f')
}
