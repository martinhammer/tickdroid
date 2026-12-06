package com.martinhammer.tickdroid.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.martinhammer.tickdroid.data.auth.AuthProbeResult
import com.martinhammer.tickdroid.data.auth.AuthProber
import com.martinhammer.tickdroid.data.auth.AuthRepository
import com.martinhammer.tickdroid.data.auth.Credentials
import com.martinhammer.tickdroid.data.auth.LoginFlowV2Client
import com.martinhammer.tickdroid.data.auth.LoginFlowV2Error
import com.martinhammer.tickdroid.data.auth.LoginFlowV2Init
import com.martinhammer.tickdroid.data.auth.LoginFlowV2PollResult
import com.martinhammer.tickdroid.data.remote.ServerUrl
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Browser (Login Flow v2) login progress, non-null while a browser login is running. */
data class BrowserLoginUiState(
    /** Grant URL to open in the user's browser. */
    val grantUrl: String,
)

data class AuthUiState(
    val serverUrl: String = "",
    val login: String = "",
    val appPassword: String = "",
    val probing: Boolean = false,
    val error: String? = null,
    val browserLogin: BrowserLoginUiState? = null,
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val prober: AuthProber,
    private val loginFlowV2Client: LoginFlowV2Client,
) : ViewModel() {

    private val _ui = MutableStateFlow(AuthUiState())
    val ui: StateFlow<AuthUiState> = _ui.asStateFlow()

    private var pollJob: Job? = null

    fun onServerUrlChange(value: String) = _ui.update { it.copy(serverUrl = value, error = null) }
    fun onLoginChange(value: String) = _ui.update { it.copy(login = value, error = null) }
    fun onAppPasswordChange(value: String) = _ui.update { it.copy(appPassword = value, error = null) }

    fun signIn() {
        cancelBrowserLogin()
        val state = _ui.value
        val normalizedUrl = ServerUrl.normalize(state.serverUrl)
        if (normalizedUrl == null) {
            _ui.update { it.copy(error = "Enter a valid https:// URL") }
            return
        }
        if (state.login.isBlank() || state.appPassword.isBlank()) {
            _ui.update { it.copy(error = "Login and app password are required") }
            return
        }
        val credentials = Credentials(normalizedUrl, state.login.trim(), state.appPassword)
        _ui.update { it.copy(probing = true, error = null) }
        viewModelScope.launch {
            val message = probeAndSignIn(credentials)
            _ui.update { it.copy(probing = false, error = message) }
        }
    }

    /**
     * Login Flow v2: ask the server for a grant URL, open it in the user's browser
     * (where SSO/2FA happens), and poll until the grant delivers an app password.
     */
    fun startBrowserLogin() {
        cancelBrowserLogin()
        val normalizedUrl = ServerUrl.normalize(_ui.value.serverUrl)
        if (normalizedUrl == null) {
            _ui.update { it.copy(error = "Enter a valid https:// URL") }
            return
        }
        _ui.update { it.copy(probing = true, error = null) }
        pollJob = viewModelScope.launch {
            val init = loginFlowV2Client.initiate(normalizedUrl).fold(
                onSuccess = { it },
                onFailure = { error ->
                    _ui.update { it.copy(probing = false, error = flowErrorMessage(error)) }
                    return@launch
                },
            )
            showGrantUrl(init)

            // Poll until granted, failed, or cancelled. 404 = "not granted yet".
            // First attempt is immediate, then every POLL_INTERVAL_MS.
            var result: LoginFlowV2PollResult = loginFlowV2Client.pollOnce(init.poll.endpoint, init.poll.token)
            var attempts = 1
            while (isActive && result == LoginFlowV2PollResult.Pending && attempts < MAX_POLL_ATTEMPTS) {
                delay(POLL_INTERVAL_MS)
                attempts++
                result = loginFlowV2Client.pollOnce(init.poll.endpoint, init.poll.token)
            }
            when (val r = result) {
                is LoginFlowV2PollResult.Granted -> {
                    _ui.update { it.copy(browserLogin = null) }
                    val credentials = Credentials(
                        serverUrl = r.grant.server.trim().trimEnd('/'),
                        login = r.grant.loginName,
                        appPassword = r.grant.password,
                    )
                    val message = probeAndSignIn(credentials)
                    _ui.update { it.copy(probing = false, error = message) }
                }
                is LoginFlowV2PollResult.Failed -> {
                    _ui.update {
                        it.copy(probing = false, browserLogin = null, error = flowErrorMessage(r.error))
                    }
                }
                LoginFlowV2PollResult.Pending -> {
                    _ui.update {
                        it.copy(
                            probing = false,
                            browserLogin = null,
                            error = "Timed out waiting for authorization. Try again.",
                        )
                    }
                }
            }
        }
    }

    private fun showGrantUrl(init: LoginFlowV2Init) {
        _ui.update { it.copy(browserLogin = BrowserLoginUiState(grantUrl = init.login)) }
    }

    fun cancelBrowserLogin() {
        pollJob?.cancel()
        pollJob = null
        _ui.update { it.copy(probing = false, browserLogin = null) }
    }

    override fun onCleared() {
        pollJob?.cancel()
        super.onCleared()
    }

    /**
     * Verify credentials against the server (and Tickbuddy presence), sign in on success.
     * Returns an error message, or null on success.
     */
    private suspend fun probeAndSignIn(credentials: Credentials): String? {
        val result = prober.probe(credentials)
        return when (result) {
            AuthProbeResult.Success -> {
                authRepository.signIn(credentials)
                null
            }
            AuthProbeResult.InvalidUrl ->
                "Server URL is invalid. Make sure it includes the scheme (e.g. https://cloud.example.com)."
            is AuthProbeResult.Unreachable ->
                "Could not reach the server: ${result.message}. Check the URL, your network, and that the server is running."
            is AuthProbeResult.UntrustedCertificate ->
                "This server's certificate isn't trusted by your device. " +
                    "If you use a private or self-signed CA, install it in your device security settings." +
                    result.detail?.let { " ($it)" }.orEmpty()
            AuthProbeResult.NotNextcloud ->
                "That URL responded but doesn't look like a Nextcloud server. " +
                    "If Nextcloud is hosted under a subpath, include it (e.g. https://example.com/nextcloud)."
            AuthProbeResult.Unauthorized ->
                "Login or app password rejected. Generate a fresh app password under " +
                    "Settings → Security → Devices & sessions, and double-check the login name."
            AuthProbeResult.TickbuddyNotInstalled ->
                "Connected and signed in, but the Tickbuddy app isn't installed or enabled on this Nextcloud server. " +
                    "Ask an admin to enable it under Apps."
            is AuthProbeResult.UnexpectedStatus ->
                "Unexpected response from the server (HTTP ${result.code} during ${result.stage.name.lowercase()} check). Try again or check server logs."
        }
    }

    private fun flowErrorMessage(error: Throwable): String = when (error) {
        is LoginFlowV2Error -> when (error) {
            LoginFlowV2Error.InvalidUrl -> "Enter a valid https:// URL"
            LoginFlowV2Error.NotNextcloud ->
                "That URL responded but doesn't look like a Nextcloud server. " +
                    "If Nextcloud is hosted under a subpath, include it (e.g. https://example.com/nextcloud)."
            is LoginFlowV2Error.Unreachable ->
                "Could not reach the server: ${error.message}. Check the URL, your network, and that the server is running."
            is LoginFlowV2Error.UntrustedCertificate ->
                "This server's certificate isn't trusted by your device. " +
                    "If you use a private or self-signed CA, install it in your device security settings." +
                    error.detail?.let { " ($it)" }.orEmpty()
            is LoginFlowV2Error.UnexpectedStatus ->
                "Unexpected response from the server (HTTP ${error.code} while starting the login flow). Try again or check server logs."
            LoginFlowV2Error.MalformedGrant ->
                "The server's login response was malformed. Is this a Nextcloud server with the login flow enabled?"
        }
        else -> error.message ?: "Unexpected error"
    }

    companion object {
        private const val POLL_INTERVAL_MS = 3_000L
        private const val MAX_POLL_ATTEMPTS = 100 // ~5 minutes
    }
}
