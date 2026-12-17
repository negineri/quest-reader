package io.github.negineri.questreader.data

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 登録済みの OPDS サーバー。パスワードはここには持たず、[ServerRepository] が暗号化して別に保存する。
 */
@Serializable
data class Server(
    val id: String,
    val name: String,
    /** カタログのルート URL (例: https://shoka.example.com/opds)。クエリ付きでもよい。 */
    val url: String,
    val username: String,
) {
    val httpUrl: HttpUrl? get() = url.toHttpUrlOrNull()
}

/** Basic 認証に使う資格情報。 */
data class Credentials(val username: String, val password: String)
