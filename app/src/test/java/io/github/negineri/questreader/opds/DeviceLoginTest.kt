package io.github.negineri.questreader.opds

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.junit4.MockWebServerRule
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test

class DeviceLoginTest {

    @get:Rule val serverRule = MockWebServerRule()
    private val server get() = serverRule.server
    private val login = DeviceLogin(OkHttpClient())

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    @Test
    fun baseUrlNormalizesInput() {
        assertEquals("https://shoka.example.com/", DeviceLogin.baseUrl("shoka.example.com/opds?x=1").toString())
        assertEquals("https://shoka.example.com/", DeviceLogin.baseUrl("https:/shoka.example.com/opds").toString())
        assertEquals("http://192.168.1.2:8080/", DeviceLogin.baseUrl("http://192.168.1.2:8080").toString())
        assertNull(DeviceLogin.baseUrl("  "))
    }

    @Test
    fun startAndApprove() = runTest {
        server.enqueue(
            json(
                """{"device_code":"dc","user_code":"BCDF-GHJK","verification_uri":"https://s/device",
                   "verification_uri_complete":"https://s/device?code=BCDF-GHJK","expires_in":600,"interval":1,
                   "opds_url":"https://s/opds"}""",
            ),
        )
        server.enqueue(json("""{"error":"authorization_pending"}""", 400))
        server.enqueue(json("""{"opds_url":"https://s/opds","username":"alice","password":"pw"}"""))

        val base = server.url("/")
        val code = login.start(base, "Quest Reader")
        assertEquals("BCDF-GHJK", code.userCode)
        val req = server.takeRequest()
        assertEquals("/api/device/code", req.url.encodedPath)
        assertEquals("client_name=Quest+Reader", req.body?.utf8())

        val granted = login.awaitApproval(base, code)
        assertEquals(DeviceLogin.Granted("https://s/opds", "alice", "pw"), granted)
        assertEquals("device_code=dc", server.takeRequest().body?.utf8())
    }

    @Test
    fun deniedFails() = runTest {
        server.enqueue(json("""{"error":"access_denied"}""", 400))
        val code = DeviceLogin.Code("dc", "X", "u", null, 600, 1)
        try {
            login.awaitApproval(server.url("/"), code)
            fail("expected failure")
        } catch (e: DeviceLogin.Failed) {
            assertTrue(e.message!!.contains("拒否"))
        }
    }

    @Test
    fun unsupportedServer() = runTest {
        server.enqueue(MockResponse.Builder().code(404).body("not found").build())
        try {
            login.start(server.url("/"), "x")
            fail("expected failure")
        } catch (e: DeviceLogin.Failed) {
            assertTrue(e.message!!.contains("対応していません"))
        }
    }
}
