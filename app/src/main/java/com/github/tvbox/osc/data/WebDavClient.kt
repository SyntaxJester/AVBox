package com.github.tvbox.osc.data

import android.util.Xml
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.StringReader
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 极简 WebDAV 客户端（照 Arcane 的 WebDAV 同步走同一套语义）：
 * MKCOL 建目录、PROPFIND 列目录、PUT 上传、GET 下载、DELETE 删除。
 *
 * 只用 OkHttp + XmlPullParser，不引第三方 WebDAV 库，免得往包里塞一堆依赖。
 */
class WebDavClient(
    endpoint: String,
    private val username: String,
    private val password: String,
) {

    class RemoteFile(
        val name: String,
        val isDir: Boolean,
        val size: Long,
        val lastModified: String,
    )

    val baseUrl: String = normalize(endpoint)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private fun auth(): String = Credentials.basic(username, password, Charsets.UTF_8)

    private fun urlOf(path: String): String = baseUrl + path.trimStart('/')

    fun ensureDirectory(path: String = ""): Boolean {
        val url = urlOf(path)
        val request = Request.Builder()
            .url(url)
            .method("MKCOL", ByteArray(0).toRequestBody(null))
            .header("Authorization", auth())
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    in 200..299 -> true
                    405, 301 -> true // 已存在
                    else -> false
                }
            }
        } catch (_: IOException) {
            false
        }
    }

    /** 列目录，返回目录下的文件（不含自身）。 */
    fun list(path: String = ""): List<RemoteFile> {
        val body = """<?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop>
                <d:displayname/>
                <d:getcontentlength/>
                <d:getlastmodified/>
                <d:resourcetype/>
              </d:prop>
            </d:propfind>""".trimIndent()
        val request = Request.Builder()
            .url(urlOf(path))
            .method("PROPFIND", body.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Authorization", auth())
            .header("Depth", "1")
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP " + response.code)
                }
                val text = response.body.string()
                parsePropfind(text, path)
            }
        } catch (e: IOException) {
            throw e
        }
    }

    fun put(path: String, bytes: ByteArray): Boolean {
        val request = Request.Builder()
            .url(urlOf(path))
            .put(bytes.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Authorization", auth())
            .build()
        return client.newCall(request).execute().use { response ->
            response.code in 200..299 || response.code == 204
        }
    }

    fun get(path: String): ByteArray {
        val request = Request.Builder()
            .url(urlOf(path))
            .get()
            .header("Authorization", auth())
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP " + response.code)
            return response.body.bytes()
        }
    }

    fun delete(path: String): Boolean {
        val request = Request.Builder()
            .url(urlOf(path))
            .delete()
            .header("Authorization", auth())
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                response.code in 200..299 || response.code == 404
            }
        } catch (_: IOException) {
            false
        }
    }

    /** 连通性 / 凭据自检：列一次根目录，成功即视为配置可用。 */
    fun check(): Boolean = try {
        list("")
        true
    } catch (_: Throwable) {
        false
    }

    private fun parsePropfind(xml: String, requestPath: String): List<RemoteFile> {
        val result = ArrayList<RemoteFile>()
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var event = parser.eventType
        var name: String? = null
        var size = 0L
        var modified = ""
        var isDir = false
        var href = ""
        var insideResponse = false
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name.lowercase(Locale.ROOT)) {
                    "response" -> {
                        insideResponse = true
                        name = null
                        size = 0L
                        modified = ""
                        isDir = false
                        href = ""
                    }
                    "href" -> if (insideResponse) href = parser.nextText().orEmpty()
                    "displayname" -> if (insideResponse) name = parser.nextText().orEmpty()
                    "getcontentlength" -> if (insideResponse) {
                        size = parser.nextText().orEmpty().trim().toLongOrNull() ?: 0L
                    }
                    "getlastmodified" -> if (insideResponse) modified = parser.nextText().orEmpty()
                    "collection" -> if (insideResponse) isDir = true
                }
                XmlPullParser.END_TAG -> if (parser.name.equals("response", true)) {
                    insideResponse = false
                    val fileName = resolveName(href, name)
                    if (fileName.isNotEmpty()) {
                        result.add(RemoteFile(fileName, isDir, size, modified))
                    }
                }
            }
            event = parser.next()
        }
        // 去掉列表里的目录自身
        return result.filterNot { it.name.equals(requestPath.trim('/'), true) }
    }

    private fun resolveName(href: String, displayName: String?): String {
        val fromHref = href.trimEnd('/').substringAfterLast('/')
        val decoded = runCatching { java.net.URLDecoder.decode(fromHref, "UTF-8") }.getOrDefault(fromHref)
        if (decoded.isNotEmpty()) return decoded
        return displayName?.trim().orEmpty()
    }

    companion object {
        fun normalize(endpoint: String): String {
            var value = endpoint.trim()
            if (value.isEmpty()) return value
            if (!value.startsWith("http://", true) && !value.startsWith("https://", true)) {
                value = "https://$value"
            }
            if (!value.endsWith("/")) value += "/"
            return value
        }
    }
}
