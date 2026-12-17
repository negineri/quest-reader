package io.github.negineri.questreader.opds

import io.github.negineri.questreader.data.Credentials
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.junit4.MockWebServerRule
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class AuthInterceptorTest {

    @get:Rule val serverRule = MockWebServerRule()
    @get:Rule val otherRule = MockWebServerRule()
    private val server: MockWebServer get() = serverRule.server
    private val other: MockWebServer get() = otherRule.server

    private val auth = AuthInterceptor()
    private val client = OkHttpClient.Builder().addInterceptor(auth).build()

    private fun get(url: okhttp3.HttpUrl) = client.newCall(Request.Builder().url(url).build()).execute().close()

    @Test
    fun addsBasicAuthToSameOrigin() {
        auth.setActive(server.url("/opds"), Credentials("alice", "pässword"))
        server.enqueue(MockResponse(code = 200))
        get(server.url("/opds/books/1/file"))
        assertEquals("Basic YWxpY2U6cMOkc3N3b3Jk", server.takeRequest().headers["Authorization"])
    }

    @Test
    fun doesNotSendCredentialsToOtherOrigin() {
        auth.setActive(server.url("/opds"), Credentials("alice", "secret"))
        other.enqueue(MockResponse(code = 200))
        get(other.url("/cover.jpg"))
        assertNull(other.takeRequest().headers["Authorization"])
    }

    @Test
    fun clearStopsSending() {
        auth.setActive(server.url("/opds"), Credentials("alice", "secret"))
        auth.clear()
        server.enqueue(MockResponse(code = 200))
        get(server.url("/opds"))
        assertNull(server.takeRequest().headers["Authorization"])
    }
}
