package com.martinhammer.tickdroid.data.sync

import com.martinhammer.tickdroid.data.remote.TickbuddyApi
import com.martinhammer.tickdroid.data.remote.ocsErrorMessage
import com.martinhammer.tickdroid.data.time.Clock
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalFields
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackType
import com.martinhammer.tickdroid.domain.numberToWire
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException

/** Outcome of a goal change, free of Retrofit and IO types so ViewModels can map it to UI. */
sealed interface GoalChange {
    data object Done : GoalChange

    /** User-facing reason: the server's own message, or one of the decided fallbacks. */
    data class Failed(val message: String) : GoalChange

    /** 401: `BasicAuthInterceptor` has already signed out and the app is leaving. Show nothing. */
    data object SignedOut : GoalChange
}

/**
 * Goal changes against Tickbuddy (capability `goals`): each runs through
 * [SyncManager.changeGoals] (sync lock, then tracks, goals and stats re-read in one hold) and
 * becomes a [GoalChange]. Online only, never queued, as every track change. A goal write leaves
 * the sync status alone.
 *
 * [key]s are the `Idempotency-Key` of a create or a new version (decision 8): a new UUID per
 * opening of the form, reused when the same save is pressed again after a failure. Sent only when
 * the server has `idempotencyKey`.
 */
@Singleton
class GoalEditor @Inject constructor(
    private val syncManager: SyncManager,
    private val api: TickbuddyApi,
    private val serverFeatures: ServerFeatures,
    private val json: Json,
    private val clock: Clock,
) {
    /**
     * A goal from [since] on: `POST /api/goals` on a track that never had one ([goal] null), else a
     * new version of the ended [goal] (`POST /api/goals/{id}/versions`; a goal can't be created
     * twice, even after it ended).
     */
    suspend fun create(track: Track, goal: Goal?, fields: GoalFields, since: LocalDate, key: String?): GoalChange {
        val trackId = track.serverId ?: return GoalChange.Failed(SAVE_FAILED)
        val wire = WireFields.of(track, fields, serverFeatures.goalsUntilMet.value)
        return run(SAVE_FAILED) {
            if (goal == null) {
                it.createGoal(
                    trackId, wire.comparison, wire.value, wire.value2, wire.aggregate,
                    wire.periodType, wire.periodUnit, wire.periodCount, wire.options, since.toString(), header(key),
                )
            } else {
                it.addGoalVersion(
                    goal.serverId, wire.comparison, wire.value, wire.value2, wire.aggregate,
                    wire.periodType, wire.periodUnit, wire.periodCount, wire.options, since.toString(), header(key),
                )
            }
        }
    }

    /** Fixes [version] in place with every field: its dates stay, its periods are evaluated again. */
    suspend fun fix(track: Track, goal: Goal, version: GoalVersion, fields: GoalFields): GoalChange {
        val wire = WireFields.of(track, fields, serverFeatures.goalsUntilMet.value)
        return run(SAVE_FAILED) {
            it.fixGoalVersion(
                goal.serverId, version.serverId, wire.comparison, wire.value, wire.value2, wire.aggregate,
                wire.periodType, wire.periodUnit, wire.periodCount, wire.options,
            )
        }
    }

    /** A new version from today: the current one ends today. */
    suspend fun newFromToday(track: Track, goal: Goal, fields: GoalFields, key: String?): GoalChange {
        val wire = WireFields.of(track, fields, serverFeatures.goalsUntilMet.value)
        return run(SAVE_FAILED) {
            it.addGoalVersion(
                goal.serverId, wire.comparison, wire.value, wire.value2, wire.aggregate,
                wire.periodType, wire.periodUnit, wire.periodCount, wire.options, clock.today().toString(), header(key),
            )
        }
    }

    /**
     * Ends [version] today. A version that started today is deleted instead (the server refuses
     * `until` = `since`), as the web and Tickcli do; if it was the only one the goal goes too.
     */
    suspend fun end(goal: Goal, version: GoalVersion): GoalChange {
        val today = clock.today()
        return run(END_FAILED) {
            if (version.since == today) {
                it.deleteGoalVersion(goal.serverId, version.serverId).orThrow()
            } else {
                it.endGoalVersion(goal.serverId, version.serverId, today.toString())
            }
        }
    }

    /** Deletes the goal, every version and its results. 204 also when already gone. */
    suspend fun delete(goal: Goal): GoalChange = run(DELETE_FAILED) {
        it.deleteGoal(goal.serverId).orThrow()
    }

    /** Deletes one (earlier) version; its days become a gap. 204 also when already gone. */
    suspend fun deleteVersion(goal: Goal, version: GoalVersion): GoalChange = run(DELETE_FAILED) {
        it.deleteGoalVersion(goal.serverId, version.serverId).orThrow()
    }

    /**
     * The user's week start (0 Sunday to 6 Saturday) from `GET /api/preferences`, stored with the
     * server flags. When the read fails, the value last read, else null (the caller then uses the
     * phone locale's first day, decision 10b). Not under the sync lock: it writes nothing to Room.
     */
    suspend fun weekStart(): Int? {
        try {
            val day = api.getPreferences().ocs.data.firstDayOfWeek
            if (day != null && day in 0..6) {
                serverFeatures.storeFirstDayOfWeek(day)
                return day
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        return serverFeatures.firstDayOfWeek.value
    }

    private fun header(key: String?): String? =
        if (key != null && serverFeatures.idempotencyKey.value) "\"$key\"" else null

    /**
     * Order as in [TrackEditor]: [SSLException] before [IOException], by type. A refusal shows the
     * server's message (`ocs.data.message`), else [fallback] (decision 9: toasts on failure only).
     */
    private suspend fun run(fallback: String, change: suspend (TickbuddyApi) -> Any?): GoalChange = try {
        syncManager.changeGoals(change)
        GoalChange.Done
    } catch (e: CancellationException) {
        throw e
    } catch (_: SSLException) {
        GoalChange.Failed("$fallback. The server's certificate isn't trusted.")
    } catch (_: IOException) {
        GoalChange.Failed("$fallback. Check your connection and try again.")
    } catch (e: HttpException) {
        val body = e.response()?.errorBody()?.string() // can only be read once
        if (e.code() == 401) GoalChange.SignedOut else GoalChange.Failed(ocsErrorMessage(body, json) ?: fallback)
    } catch (_: Exception) {
        // A 2xx reply we couldn't parse: not expected from any Tickbuddy version.
        GoalChange.Failed(fallback)
    }

    companion object {
        // G8: the fallbacks when the server sends no message.
        const val SAVE_FAILED = "Could not save the goal"
        const val END_FAILED = "Could not end the goal"
        const val DELETE_FAILED = "Could not delete the goal"
    }
}

/** A 204 `DELETE` answer that isn't successful becomes the exception the mapping reads. */
private fun Response<Unit>.orThrow() {
    if (!isSuccessful) throw HttpException(this)
}

/**
 * [GoalFields] as the form sends them: a Number's values through [numberToWire], others as whole
 * numbers; `value2` only with `between`, `aggregate` only on a Number, `options[]` only on a
 * Choice; the period's type only when asked for ([of]'s `sendType`, capability `goalsUntilMet`).
 */
internal data class WireFields(
    val comparison: String,
    val value: String,
    val value2: String?,
    val aggregate: String?,
    /** Null on a server without `goalsUntilMet`, which then gets the requests it always got. */
    val periodType: String?,
    val periodUnit: String,
    val periodCount: Int,
    val options: List<Int>?,
) {
    companion object {
        fun of(track: Track, fields: GoalFields, sendType: Boolean): WireFields {
            val number = track.type == TrackType.Number
            fun wire(v: Long): String = if (number) numberToWire(v.toInt()) else v.toString()
            return WireFields(
                comparison = fields.comparison.wire,
                value = wire(fields.value),
                value2 = if (fields.comparison == Comparison.Between) fields.value2?.let(::wire) else null,
                aggregate = if (number) fields.aggregate?.wire else null,
                periodType = if (sendType) fields.period.type.wire else null,
                periodUnit = fields.period.unit.wire,
                periodCount = fields.period.count,
                options = if (track.type == TrackType.Choice) fields.options.distinct().sorted() else null,
            )
        }
    }
}
