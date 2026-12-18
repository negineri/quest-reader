package io.github.negineri.questreader.opds

import io.github.negineri.questreader.data.Credentials
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 閲覧中のサーバーと同じオリジン (scheme + host + port) へのリクエストにだけ
 * Basic 認証ヘッダーを付ける。
 *
 * カタログ・表紙・本のダウンロードをすべて 1 つの OkHttpClient で扱い、
 * 他ホスト (外部リンクやリダイレクト先) に資格情報を送らないようにする。
 * shoka は認証失敗を IP 単位で数えるので、401 を待たずに最初から付ける。
 */
class AuthInterceptor : Interceptor {

    private data class Target(val origin: Origin, val header: String)

    @Volatile
    private var target: Target? = null

    fun setActive(serverUrl: HttpUrl?, credentials: Credentials?) {
        target = if (serverUrl != null && credentials != null) {
            Target(Origin.of(serverUrl), okhttp3.Credentials.basic(credentials.username, credentials.password, Charsets.UTF_8))
        } else {
            null
        }
    }

    fun clear() {
        target = null
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val t = target
        if (t == null || request.header("Authorization") != null || Origin.of(request.url) != t.origin) {
            return chain.proceed(request)
        }
        return chain.proceed(request.newBuilder().header("Authorization", t.header).build())
    }
}

data class Origin(val scheme: String, val host: String, val port: Int) {
    companion object {
        fun of(url: HttpUrl) = Origin(url.scheme, url.host, url.port)
    }
}
