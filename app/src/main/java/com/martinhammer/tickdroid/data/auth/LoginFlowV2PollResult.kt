package com.martinhammer.tickdroid.data.auth

/**
 * Result of a single Login Flow v2 poll attempt.
 */
sealed interface LoginFlowV2PollResult {
    /** 404 — the user hasn't granted access yet; keep polling. */
    data object Pending : LoginFlowV2PollResult

    /** 200 — access granted, credentials delivered. */
    data class Granted(val grant: LoginFlowV2Result) : LoginFlowV2PollResult

    /** Terminal failure — stop polling. */
    data class Failed(val error: LoginFlowV2Error) : LoginFlowV2PollResult
}
