package com.martinhammer.tickdroid.data.auth

import com.martinhammer.tickdroid.data.remote.OcsHeadersInterceptor
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LoginFlowV2ClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: LoginFlowV2Client

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        client = LoginFlowV2Client(OcsHeadersInterceptor())
    }

    @After fun tearDown() {
        server.shutdown()
    }

    private fun base(): String = "http://${server.hostName}:${server.port}"

    @Test fun `initiate posts to login v2 and parses payload`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "poll": {
                    "token": "abcdef123456",
                    "endpoint": "${base()}/login/v2/poll"
                  },
                  "login": "${base()}/login/v2/flow/abcdef123456"
                }
                """.trimIndent(),
            ),
        )

        val result = client.initiate(base())

        assertTrue(result.isSuccess)
        val init = result.getOrThrow()
        assertEquals("${base()}/login/v2/flow/abcdef123456", init.login)
        assertEquals("abcdef123456", init.poll.token)
        assertEquals("${base()}/login/v2/poll", init.poll.endpoint)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertTrue(recorded.path!!.endsWith("/index.php/login/v2"))
    }

    @Test fun `initiate maps non-200 to UnexpectedStatus`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        val result = client.initiate(base())
        assertEquals(LoginFlowV2Error.UnexpectedStatus(503), result.exceptionOrNull())
    }

    @Test fun `initiate maps garbage body to MalformedGrant`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>not json</html>"))
        val result = client.initiate(base())
        assertEquals(LoginFlowV2Error.MalformedGrant, result.exceptionOrNull())
    }

    @Test fun `initiate maps invalid url to InvalidUrl`() = runTest {
        val result = client.initiate("not a url")
        assertEquals(LoginFlowV2Error.InvalidUrl, result.exceptionOrNull())
    }

    @Test fun `pollOnce maps 404 to Pending`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        val result = client.pollOnce("${base()}/login/v2/poll", "tok")
        assertEquals(LoginFlowV2PollResult.Pending, result)
        assertEquals("token=tok", server.takeRequest().body.readUtf8())
    }

    @Test fun `pollOnce parses granted grant`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "server": "${base()}",
                  "loginName": "alice",
                  "appPassword": "app-password-value"
                }
                """.trimIndent(),
            ),
        )
        val result = client.pollOnce("${base()}/login/v2/poll", "tok")
        val granted = result as LoginFlowV2PollResult.Granted
        assertEquals("alice", granted.grant.loginName)
        assertEquals("app-password-value", granted.grant.password)
        assertEquals(base(), granted.grant.server)
    }

    @Test fun `pollOnce maps malformed grant to MalformedGrant`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"server":"x"}"""))
        val result = client.pollOnce("${base()}/login/v2/poll", "tok")
        assertEquals(LoginFlowV2Error.MalformedGrant, (result as LoginFlowV2PollResult.Failed).error)
    }

    @Test fun `pollOnce maps server error to UnexpectedStatus`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        val result = client.pollOnce("${base()}/login/v2/poll", "tok")
        assertEquals(
            LoginFlowV2Error.UnexpectedStatus(500),
            (result as LoginFlowV2PollResult.Failed).error,
        )
    }

    @Test fun `pollOnce maps invalid endpoint to InvalidUrl`() = runTest {
        val result = client.pollOnce("not a url", "tok")
        assertEquals(LoginFlowV2Error.InvalidUrl, (result as LoginFlowV2PollResult.Failed).error)
    }

    @Test fun `initiate preserves subpath base`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"poll":{"token":"t","endpoint":"${base()}/nc/login/v2/poll"},"login":"${base()}/nc/login/v2/flow/t"}""",
            ),
        )
        val result = client.initiate("${base()}/nc")
        assertTrue(result.isSuccess)
        assertTrue(server.takeRequest().path!!.endsWith("/nc/index.php/login/v2"))
    }
}
