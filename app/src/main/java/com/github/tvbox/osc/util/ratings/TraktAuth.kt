package com.github.tvbox.osc.util.ratings

import android.content.Context
import com.github.tvbox.osc.util.LOG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Trakt 账号绑定，照 Yumilo 的做法：App 里开授权 → 跳浏览器确认 → 回 App 自动完成，
 * 全程不用用户去填 Client ID，也不用复制粘贴 token。
 *
 * 和 Yumilo 的差别只有一处：那边用 authorization code + PKCE，靠它自己的回调域名
 * （trakt.996878.xyz）把结果送回 App；我们没法复用别人的回调域名，所以改成 Trakt
 * 官方的设备码流程（device code）——同样是「跳浏览器授权」，但不依赖回调白名单，
 * 也不会因为没装 Yumilo 就回不来。
 *
 * 用的是 Yumilo 内置的 Trakt 应用 ID，和它的授权是同一个应用。
 */
object TraktAuth {

    /** Yumilo 内置的 Trakt Client ID（设备码流程不需要 secret）。 */
    const val CLIENT_ID = "arLkszI8nN_jd0wTJ-5rrtNn6kwGY4BEUEs3hWl9ci8"

    private const val BASE = "https://api.trakt.tv"
    private const val PREF = "trakt_auth"
    private const val KEY_TOKEN = "access_token"
    private const val KEY_REFRESH = "refresh_token"
    private const val KEY_EXPIRES = "expires_at"
    private const val KEY_USER = "username"

    private val JSON = "application/json".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    data class DeviceCode(
        val deviceCode: String,
        val userCode: String,
        val verificationUrl: String,
        val expiresIn: Int,
        val interval: Int,
    )

    data class Account(val username: String, val expiresAt: Long) {
        val valid: Boolean get() = expiresAt > System.currentTimeMillis()
    }

    enum class Poll { TOKEN, PENDING, SLOW_DOWN, DENIED, EXPIRED, INVALID, FAILED }

    /** 开一次授权：拿设备码和用户码。 */
    suspend fun requestDeviceCode(): DeviceCode? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("client_id", CLIENT_ID).toString()
            val request = Request.Builder()
                .url("$BASE/oauth/device/code")
                .post(body.toRequestBody(JSON))
                .header("Content-Type", "application/json")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", CLIENT_ID)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    LOG.e("echo-trakt device-code ${response.code} $text")
                    return@runCatching null
                }
                val json = JSONObject(text)
                DeviceCode(
                    deviceCode = json.optString("device_code"),
                    userCode = json.optString("user_code"),
                    verificationUrl = json.optString("verification_url", "https://auth.trakt.tv/activate"),
                    expiresIn = json.optInt("expires_in", 600),
                    interval = json.optInt("interval", 6).coerceAtLeast(3),
                )
            }
        }.onFailure { LOG.e("echo-trakt device-code " + it.message) }.getOrNull()
    }

    /**
     * 轮询一次。Trakt 约定：200 拿到 token；400 还没确认；429 太快；404/409/410/418 各种失败。
     */
    suspend fun pollToken(context: Context, deviceCode: String): Pair<Poll, Account?> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("code", deviceCode).put("client_id", CLIENT_ID).toString()
            val request = Request.Builder()
                .url("$BASE/oauth/device/token")
                .post(body.toRequestBody(JSON))
                .header("Content-Type", "application/json")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", CLIENT_ID)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> {
                        val json = runCatching { JSONObject(text) }.getOrNull() ?: return@use Poll.FAILED to null
                        val access = json.optString("access_token")
                        if (access.isBlank()) return@use Poll.FAILED to null
                        val refresh = json.optString("refresh_token")
                        val expiresIn = json.optLong("expires_in", 7776000L)
                        val expiresAt = System.currentTimeMillis() + expiresIn * 1000L
                        putAccount(context, access, refresh, expiresAt, "")
                        Poll.TOKEN to Account("", expiresAt)
                    }
                    response.code == 400 -> Poll.PENDING to null
                    response.code == 429 -> Poll.SLOW_DOWN to null
                    response.code == 418 -> Poll.DENIED to null
                    response.code == 410 -> Poll.EXPIRED to null
                    response.code == 404 || response.code == 409 -> Poll.INVALID to null
                    else -> {
                        LOG.e("echo-trakt token ${response.code} $text")
                        Poll.FAILED to null
                    }
                }
            }
        }.onFailure { LOG.e("echo-trakt token " + it.message) }.getOrDefault(Poll.FAILED to null)
    }

    /** 授权成功后补一次用户名，设置页能显示「已连接 xxx」。 */
    suspend fun fetchUsername(context: Context, accessToken: String): String = withContext(Dispatchers.IO) {
        if (accessToken.isBlank()) return@withContext ""
        runCatching {
            val request = Request.Builder()
                .url("$BASE/users/me")
                .header("Authorization", "Bearer $accessToken")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", CLIENT_ID)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching ""
                val json = JSONObject(response.body?.string().orEmpty())
                val name = json.optString("username")
                if (name.isNotBlank()) {
                    context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                        .edit().putString(KEY_USER, name).apply()
                }
                name
            }
        }.getOrDefault("")
    }

    fun token(context: Context): String =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_TOKEN, "").orEmpty()

    fun account(context: Context): Account? {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_TOKEN, "").orEmpty()
        if (token.isBlank()) return null
        return Account(
            username = prefs.getString(KEY_USER, "").orEmpty(),
            expiresAt = prefs.getLong(KEY_EXPIRES, 0L),
        )
    }

    fun signOut(context: Context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun putAccount(context: Context, access: String, refresh: String, expiresAt: Long, user: String) {
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_TOKEN, access)
            .putString(KEY_REFRESH, refresh)
            .putLong(KEY_EXPIRES, expiresAt)
            .putString(KEY_USER, user)
            .apply()
    }
}
