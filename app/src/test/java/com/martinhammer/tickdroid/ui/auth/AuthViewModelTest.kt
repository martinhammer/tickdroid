package com.martinhammer.tickdroid.ui.auth

import app.cash.turbine.test
import com.martinhammer.tickdroid.data.auth.AuthProbeResult
import com.martinhammer.tickdroid.data.auth.AuthProber
import com.martinhammer.tickdroid.data.auth.AuthRepository
import com.martinhammer.tickdroid.data.auth.CredentialStore
import com.martinhammer.tickdroid.data.auth.Credentials
import com.martinhammer.tickdroid.data.auth.LoginFlowV2Client
import com.martinhammer.tickdroid.data.auth.LoginFlowV2Error
import com.martinhammer.tickdroid.data.auth.LoginFlowV2Init
import com.martinhammer.tickdroid.data.auth.LoginFlowV2PollResult
import com.martinhammer.tickdroid.data.auth.LoginFlowV2Result
import com.martinhammer.tickdroid.data.remote.ServerUrl
import com.martinhammer.tickdroid.ui.auth.AuthViewModel
import com.martinhammer.tickdroid.ui.auth.BrowserLoginUiState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var authRepository: AuthRepository
    private lateinit var viewModel: AuthViewModel

    private val prober: AuthProber = mockk()
    private val client: LoginFlowV2Client = mockk()
    private val store: CredentialStore = mockk()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        // MockWebServer is http-only; relax ServerUrl's https-only rule for these tests
        // (the https rule itself is covered by ServerUrl's own tests).
        mockkObject(ServerUrl)
        every { ServerUrl.normalize(any()) } answers {
            val t = firstArg<String>().trim().trimEnd('/')
            t.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        }
        server = MockWebServer().apply { start() }
        givenStoreBacked()
        authRepository = AuthRepository(store)
        viewModel = AuthViewModel(authRepository, prober, client)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkObject(ServerUrl)
        server.shutdown()
    }

    private var savedCredentials: Credentials? = null

    private fun givenStoreBacked() {
        every { store.load() } answers { savedCredentials }
        every { store.save(any()) } answers { savedCredentials = firstArg() }
        every { store.clear() } answers { savedCredentials = null }
    }

    private val grant by lazy {
        Credentials(
            serverUrl = "http://${server.hostName}:${server.port}",
            login = "alice",
            appPassword = "app-pw",
        )
    }

    @Test
    fun `browser login happy path signs in`() = runTest {
        viewModel.onServerUrlChange(grant.serverUrl)
        coEvery { client.initiate(grant.serverUrl) } returns Result.success(
            LoginFlowV2Init(
                login = "https://mock/flow",
                poll = LoginFlowV2Init.Poll(token = "tok", endpoint = "https://mock/poll"),
            ),
        )
        coEvery { client.pollOnce("https://mock/poll", "tok") } returns
            LoginFlowV2PollResult.Granted(
                LoginFlowV2Result(grant.serverUrl, grant.login, grant.appPassword),
            )
        coEvery { prober.probe(grant) } returns AuthProbeResult.Success

        viewModel.startBrowserLogin()

        assertEquals(grant, authRepository.currentCredentials())
        viewModel.ui.test {
            val state = awaitItem()
            assertNull(state.error)
            assertNull(state.browserLogin)
        }
    }

    @Test
    fun `browser login surfaces poll failure`() = runTest {
        viewModel.onServerUrlChange(grant.serverUrl)
        coEvery { client.initiate(grant.serverUrl) } returns Result.success(
            LoginFlowV2Init(
                login = "https://mock/flow",
                poll = LoginFlowV2Init.Poll(token = "tok", endpoint = "https://mock/poll"),
            ),
        )
        coEvery { client.pollOnce("https://mock/poll", "tok") } returns
            LoginFlowV2PollResult.Failed(LoginFlowV2Error.UnexpectedStatus(500))

        viewModel.startBrowserLogin()

        viewModel.ui.test {
            val state = awaitItem()
            assertTrue(state.error!!.contains("HTTP 500"))
            assertNull(authRepository.currentCredentials())
        }
    }

    @Test
    fun `browser login invalid url shows error`() = runTest {
        viewModel.onServerUrlChange("not a url")
        viewModel.startBrowserLogin()
        viewModel.ui.test {
            assertEquals("Enter a valid https:// URL", awaitItem().error)
        }
    }

    @Test
    fun `cancel browser login clears state`() = runTest {
        viewModel.onServerUrlChange(grant.serverUrl)
        coEvery { client.initiate(grant.serverUrl) } returns Result.success(
            LoginFlowV2Init(
                login = "https://mock/flow",
                poll = LoginFlowV2Init.Poll(token = "tok", endpoint = "https://mock/poll"),
            ),
        )
        // never granted: poll keeps returning Pending, and the test scheduler
        // doesn't advance virtual time beyond the max attempts
        coEvery { client.pollOnce(any(), any()) } returns LoginFlowV2PollResult.Pending

        viewModel.startBrowserLogin()
        viewModel.cancelBrowserLogin()

        viewModel.ui.test {
            val state = awaitItem()
            assertNull(state.browserLogin)
            assertNull(state.error)
        }
        assertNull(authRepository.currentCredentials())
    }

    @Test
    fun `manual sign-in still works as fallback`() = runTest {
        viewModel.onServerUrlChange(grant.serverUrl)
        viewModel.onLoginChange(grant.login)
        viewModel.onAppPasswordChange(grant.appPassword)
        coEvery { prober.probe(grant) } returns AuthProbeResult.Success

        viewModel.signIn()

        assertEquals(grant, authRepository.currentCredentials())
    }
}
