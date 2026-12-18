package io.github.negineri.questreader.opds

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * shoka の「コードで接続」(RFC 8628 と同じ流れ) のクライアント。
 *
 * 1. [start] でコードを受け取り、画面に出す。
 * 2. 利用者が PC やスマホで承認するまで [awaitApproval] で待つ。
 */
class DeviceLogin(private val http: OkHttpClient) {

    @Serializable
    data class Code(
        @SerialName("device_code") val deviceCode: String,
        @SerialName("user_code") val userCode: String,
        @SerialName("verification_uri") val verificationUri: String,
        @SerialName("verification_uri_complete") val verificationUriComplete: String? = null,
        @SerialName("expires_in") val expiresIn: Int,
        val interval: Int = 5,
    )

    @Serializable
    data class Granted(
        @SerialName("opds_url") val opdsUrl: String,
        val username: String,
        val password: String,
    )

    @Serializable
    private data class ErrorBody(val error: String)

    class Failed(message: String) : Exception(message)

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun start(base: HttpUrl, clientName: String): Code = withContext(Dispatchers.IO) {
        val body = FormBody.Builder().add("client_name", clientName).build()
        val url = base.resolve("/api/device/code") ?: throw Failed("URL が正しくありません")
        try {
            http.newCall(Request.Builder().url(url).post(body).build()).execute().use { res ->
                val text = res.body.string()
                when {
                    res.isSuccessful -> json.decodeFromString<Code>(text)
                    res.code == 404 || res.code == 405 ->
                        throw Failed("このサーバーはコードでの接続に対応していません。ユーザー名とアプリパスワードで登録してください")
                    res.code == 429 -> throw Failed("しばらく時間をおいてから試してください")
                    else -> throw Failed("サーバーがエラーを返しました (HTTP ${res.code})")
                }
            }
        } catch (e: IOException) {
            throw Failed("サーバーに接続できません: ${e.message}")
        } catch (e: kotlinx.serialization.SerializationException) {
            throw Failed("このサーバーはコードでの接続に対応していません")
        }
    }

    /** 承認されるまで待つ。拒否・期限切れなら [Failed]。 */
    suspend fun awaitApproval(base: HttpUrl, code: Code): Granted {
        val url = base.resolve("/api/device/token") ?: throw Failed("URL が正しくありません")
        var intervalSec = code.interval.coerceAtLeast(1)
        val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(intervalSec * 1000L)
            val result = withContext(Dispatchers.IO) {
                try {
                    val body = FormBody.Builder().add("device_code", code.deviceCode).build()
                    http.newCall(Request.Builder().url(url).post(body).build()).execute().use { res ->
                        val text = res.body.string()
                        if (res.isSuccessful) {
                            json.decodeFromString<Granted>(text)
                        } else {
                            runCatching { json.decodeFromString<ErrorBody>(text).error }.getOrDefault("http_${res.code}")
                        }
                    }
                } catch (e: IOException) {
                    // 一時的な通信エラーは待ち続ける
                    "network"
                }
            }
            when (result) {
                is Granted -> return result
                "authorization_pending", "network" -> Unit
                "slow_down" -> intervalSec += 5
                "access_denied" -> throw Failed("接続が拒否されました")
                "expired_token" -> throw Failed("コードの期限が切れました。もう一度やり直してください")
                else -> throw Failed("サーバーがエラーを返しました ($result)")
            }
        }
        throw Failed("コードの期限が切れました。もう一度やり直してください")
    }

    companion object {
        /**
         * 入力されたサーバーのアドレスからサーバーの起点 URL を作る。
         * スキームがなければ https を補い、パスは捨てる (例: "shoka.example.com/opds" → https://shoka.example.com/)。
         */
        fun baseUrl(input: String): HttpUrl? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:/").containsMatchIn(trimmed)) {
                trimmed.replaceFirst(Regex("^([a-zA-Z]+):/+"), "$1://")
            } else {
                "https://$trimmed"
            }
            val url = withScheme.toHttpUrlOrNull() ?: return null
            return url.newBuilder().encodedPath("/").query(null).fragment(null).build()
        }
    }
}
