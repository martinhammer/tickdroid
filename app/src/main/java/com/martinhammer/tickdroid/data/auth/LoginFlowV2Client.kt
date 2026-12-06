package com.martinhammer.tickdroid.data.auth

import com.martinhammer.tickdroid.data.remote.OcsHeadersInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException

/** Payload of `POST {server}/index.php/login/v2`. */
@Serializable
data class LoginFlowV2Init(
    /** Absolute URL the user must open in a browser to grant access. */
    val login: String,
    val poll: Poll,
) {
    @Serializable
    data class Poll(
        val token: String,
        val endpoint: String,
    )
}

/** Payload of `POST {poll.endpoint}` once access has been granted. */
@Serializable
data class LoginFlowV2Result(
    val server: String,
    @SerialName("loginName") val loginName: String,
    @SerialName("appPassword") val password: String,
)

sealed class LoginFlowV2Error : Exception() {
    /** Server URL couldn't be parsed as an https URL. */
    data object InvalidUrl : LoginFlowV2Error()

    /** The server did not respond like a Nextcloud instance running the login flow. */
    data object NotNextcloud : LoginFlowV2Error()

    /** Network-level failure while talking to the server. */
    data class Unreachable(val detail: String) : LoginFlowV2Error() {
        override val message: String? get() = detail
    }

    /** TLS handshake failure against the server. */
    data class UntrustedCertificate(val detail: String?) : LoginFlowV2Error()

    /** Catch-all for unexpected HTTP statuses. */
    data class UnexpectedStatus(val code: Int) : LoginFlowV2Error()

    /** The grant response didn't contain server/loginName/appPassword. */
    data object MalformedGrant : LoginFlowV2Error()
}

/**
 * Nextcloud Login Flow v2 client: mints a request token, gets a browser grant URL the user
 * completes (SSO/2FA friendly — no password ever enters the app), then polls for the
 * resulting app password.
 *
 * Uses its own [OkHttpClient] with no auth interceptor — the flow must stay unauthenticated.
 */
@Singleton
class LoginFlowV2Client @Inject constructor(
    ocsHeaders: OcsHeadersInterceptor,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    /** Anonymous client; the OCS header interceptor is harmless on login/v2 endpoints. */
    private val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(ocsHeaders)
        .build()

    /** Initiate the flow: POST {base}/index.php/login/v2 → [LoginFlowV2Init]. */
    suspend fun initiate(base: String): Result<LoginFlowV2Init> = withContext(Dispatchers.IO) {
        val httpBase = base.toHttpUrlOrNull()
            ?: return@withContext Result.failure(LoginFlowV2Error.InvalidUrl)

        val url = httpBase.newBuilder().addPathSegments("index.php/login/v2").build()
        val request = Request.Builder()
            .url(url)
            .post(FormBody.Builder().build())
            .build()
        execute(request) { body ->
            runCatching { json.decodeFromString<LoginFlowV2Init>(body) }
                .getOrElse { return@withContext Result.failure(LoginFlowV2Error.MalformedGrant) }
        }
    }

    /** Single poll attempt: POST token to the server-provided endpoint. */
    suspend fun pollOnce(endpoint: String, token: String): LoginFlowV2PollResult =
        withContext(Dispatchers.IO) {
            val httpUrl = endpoint.toHttpUrlOrNull()
                ?: return@withContext LoginFlowV2PollResult.Failed(LoginFlowV2Error.InvalidUrl)

            val body = FormBody.Builder().add("token", token).build()
            val request = Request.Builder()
                .url(httpUrl)
                .post(body)
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    when {
                        response.code == 404 -> LoginFlowV2PollResult.Pending
                        response.isSuccessful -> parseGrant(response.body?.string().orEmpty())
                        else -> LoginFlowV2PollResult.Failed(LoginFlowV2Error.UnexpectedStatus(response.code))
                    }
                }
            } catch (e: SSLException) {
                LoginFlowV2PollResult.Failed(LoginFlowV2Error.UntrustedCertificate(e.message))
            } catch (e: IOException) {
                LoginFlowV2PollResult.Failed(LoginFlowV2Error.Unreachable(e.message ?: "Network error while polling"))
            }
        }

    private fun parseGrant(body: String): LoginFlowV2PollResult {
        val grant = runCatching { json.decodeFromString<LoginFlowV2Result>(body) }
            .getOrNull()
            ?: return LoginFlowV2PollResult.Failed(LoginFlowV2Error.MalformedGrant)
        return if (grant.server.isBlank() || grant.loginName.isBlank() || grant.password.isBlank()) {
            LoginFlowV2PollResult.Failed(LoginFlowV2Error.MalformedGrant)
        } else {
            LoginFlowV2PollResult.Granted(grant)
        }
    }

    private inline fun execute(
        request: Request,
        parse: (String) -> LoginFlowV2Init,
    ): Result<LoginFlowV2Init> = try {
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Result.failure(LoginFlowV2Error.UnexpectedStatus(response.code))
            } else {
                val init = parse(response.body?.string().orEmpty())
                Result.success(init)
            }
        }
    } catch (e: SSLException) {
        Result.failure(LoginFlowV2Error.UntrustedCertificate(e.message))
    } catch (e: IOException) {
        Result.failure(LoginFlowV2Error.Unreachable(e.message ?: "Could not reach server"))
    }
}
