package com.martinhammer.tickdroid.data.remote.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * A goal from `GET /api/goals` and the goal writes (capability `goals`): its id for life, the
 * track, and every version oldest first. Every version field is optional and the values are kept
 * raw, so one goal of a later kind can never fail the read (the API's forward-compatibility rule:
 * parse every period field as optional and ignore fields you don't know). Converted per track type
 * in `SyncManager.reconcileGoals`.
 */
@Serializable
data class GoalDto(
    val id: Long,
    val trackId: Long,
    val versions: List<GoalVersionDto> = emptyList(),
)

@Serializable
data class GoalVersionDto(
    val id: Long,
    val goalId: Long? = null,
    val comparison: String? = null,
    /** Days, a Counter value or a Number's decimal; for `between` the lower end. */
    val value: JsonElement? = null,
    /** `between`'s upper end; null otherwise. */
    val value2: JsonElement? = null,
    /** Number only: `sum` or `average`. */
    val aggregate: String? = null,
    val period: GoalPeriodDto? = null,
    /** Choice only: the chosen places, ascending. Raw, so a later shape can't fail the read. */
    val options: JsonElement? = null,
    /** YYYY-MM-DD. */
    val since: String? = null,
    /** YYYY-MM-DD, the first day the version no longer applies; null while current. */
    val until: String? = null,
)

/** `unit` and `count` may be missing when `type` is one this Tickdroid doesn't know. */
@Serializable
data class GoalPeriodDto(
    val type: String? = null,
    val unit: String? = null,
    val count: JsonElement? = null,
)

/**
 * One entry of a stats entry's `goals` (only the fields Tickdroid reads). With no version in
 * force (the goal ended) [versionId], [period], [progress], [state], [remaining], [daysLeft] and
 * [current] are null. [progress] and [remaining] are raw: they can pass 32 bits, and a Number's
 * is a decimal, so they are converted per track type in `SyncManager.refreshRuns`.
 */
@Serializable
data class GoalStatsDto(
    val goalId: Long,
    val versionId: Long? = null,
    val period: PeriodRangeDto? = null,
    val progress: JsonElement? = null,
    val state: String? = null,
    val remaining: JsonElement? = null,
    val daysLeft: Int? = null,
    val current: GoalRunDto? = null,
    val periodsMet: Int = 0,
    val periodsEvaluated: Int = 0,
    val versions: List<GoalVersionCountDto> = emptyList(),
)

@Serializable
data class PeriodRangeDto(
    val from: String? = null,
    val to: String? = null,
)

/** A goal streak or break; [length] in periods. */
@Serializable
data class GoalRunDto(
    val isStreak: Boolean,
    val length: Int,
)

@Serializable
data class GoalVersionCountDto(
    val id: Long,
    val periodsMet: Int = 0,
    val periodsEvaluated: Int = 0,
)

/**
 * `GET /api/preferences`, only `firstDayOfWeek` (0 Sunday to 6 Saturday, with `goals`): the
 * user's week start as Nextcloud has it. The web's toolbar choices are ignored.
 */
@Serializable
data class PreferencesDto(
    val firstDayOfWeek: Int? = null,
)
