package com.martinhammer.tickdroid.ui.today

import com.martinhammer.tickdroid.data.repository.TickKey
import com.martinhammer.tickdroid.domain.Aggregate
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalFields
import com.martinhammer.tickdroid.domain.GoalMeasure
import com.martinhammer.tickdroid.domain.GoalStanding
import com.martinhammer.tickdroid.domain.GoalState
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.Tick
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackType
import java.time.LocalDate

// What a Today row's goal ring shows (D1, D5, decisions 3 to 7). Pure and JVM-tested
// (GoalRingModelTest): the phone adds its own entries to the server's total and works out nothing
// else (no period, no state, no goal streak, not even "met": the ring depends only on the total
// and the lap, M7).

/** How the ring is drawn. */
enum class RingKind {
    /** One segment per time: Yes/No, Choice and Counter with a lap of 30 or less. */
    Count,

    /** One segment per day, sized by its share of the lap: sums, and counts above 30. */
    Proportional,

    /** The zone dial: a Number average, and a Number track that allows negative values. */
    Dial,
}

/** The most count segments; a larger lap is drawn proportionally. */
const val MAX_COUNT_SEGMENTS = 30

data class GoalRingModel(
    val version: GoalVersion,
    val fields: GoalFields,
    val standing: GoalStanding,
    val kind: RingKind,
    /** A full turn: the goal, the limit, or between's upper end, in tick units. */
    val lap: Long,
    /** This period's total as the ring shows it; null with no entries (an average). */
    val total: Long?,
    /** The goal can only be met with today's entry, as of today's stats (row 4), and today has none yet. */
    val neededToday: Boolean,
    /**
     * An untilMet goal past its expected last day, its total still below the goal (T2): whatever
     * day the stats were read on, as it stays overdue until it is reached.
     */
    val overdue: Boolean,
    /** The state's words no longer hold today ([stateIsStale]). */
    val staleState: Boolean,
    /** The part of the period before the phone's days (the paler arc); 0 when none. */
    val earlier: Long,
    /** Each of the phone's days' own contribution inside the period, oldest first (proportional ring). */
    val days: List<Long>,
) {
    /**
     * The ring's total differs from the server's last word (the phone has entries the server
     * hasn't counted): the tooltip and TalkBack then use [total] and leave out the state (row 5).
     */
    val differsFromServer: Boolean get() = total != standing.progress

    /** The words leave the state out: the phone's total differs (row 5), or the state is out of date. */
    val leavesOutState: Boolean get() = differsFromServer || staleState

    /**
     * The standing the words are built from: the server's as it is, or, while the phone's total
     * differs, with [total] as its progress and no state (row 5). The state must go too: the web's
     * words leave the progress out once the state is "met", which an offline untick makes untrue.
     */
    val shownStanding: GoalStanding get() = if (leavesOutState) standing.copy(progress = total, state = null) else standing
}

/**
 * The ring for [track] on Today, or null when the row shows none: no current version, a goal
 * Tickdroid can't read (row 7), no standing for the current version, or a stored period that has
 * ended (D5). An untilMet goal's ring isn't left out by date (T1): its period's `to` is only when
 * it is expected to be met, so the ring stays, full once reached, until the next stats read brings
 * the next period; the phone works out no closing day. [ticks] holds the phone's rows from
 * today − 30 to today (deleted rows left out).
 * Always the real [today]'s period, whatever day the page shows.
 */
fun goalRingModel(
    track: Track,
    goal: Goal?,
    standing: GoalStanding?,
    ticks: Map<TickKey, Tick>,
    today: LocalDate,
): GoalRingModel? {
    val version = goal?.currentVersion(today) ?: return null
    val fields = version.fields(track) ?: return null
    if (standing == null || standing.versionId != version.serverId) return null
    val period = standing.period ?: return null
    val untilMet = fields.period.isUntilMet
    if (today.isAfter(period.to) && !untilMet) return null

    val windowFrom = standing.windowFrom
    val inWindow = if (windowFrom == null) {
        emptyList()
    } else {
        // An untilMet period runs on past its expected last day
        val last = if (untilMet) today else minOf(today, period.to)
        ticks.values.filter { it.trackLocalId == track.localId && !it.date.isBefore(windowFrom) && !it.date.isAfter(last) }
    }
    val total: Long? = when {
        windowFrom == null -> standing.progress
        standing.base != null -> standing.base + (GoalMeasure.measure(track, version, inWindow) ?: 0)
        // A live average: the whole period is in the phone's days.
        else -> GoalMeasure.measure(track, version, inWindow)
    }

    val todayTick = ticks[TickKey(track.localId, today)]
    val hasToday = when (track.type) {
        TrackType.YesNo -> todayTick != null && todayTick.value > 0
        // Any option: the server's "E has an entry" (met when certain, 13 Dec), not only the goal's.
        TrackType.Choice -> todayTick != null
        TrackType.Counter -> todayTick != null && todayTick.value != 0
        TrackType.Number -> todayTick != null
        is TrackType.Unknown -> false
    }

    val lap = if (fields.comparison == Comparison.Between) fields.value2 ?: fields.value else fields.value
    val countType = track.type == TrackType.YesNo || track.type == TrackType.Choice || track.type == TrackType.Counter
    val kind = when {
        track.type == TrackType.Number && (fields.aggregate == Aggregate.Average || track.allowNegative == true) -> RingKind.Dial
        countType && lap <= MAX_COUNT_SEGMENTS -> RingKind.Count
        else -> RingKind.Proportional
    }
    val shown = total ?: 0
    val days = if (kind == RingKind.Proportional) GoalMeasure.segments(track, version, inWindow).map { it.second } else emptyList()
    val earlier = if (kind == RingKind.Proportional) {
        (if (windowFrom != null && standing.base != null) standing.base else shown - days.sum()).coerceAtLeast(0)
    } else {
        0
    }
    return GoalRingModel(
        version = version,
        fields = fields,
        standing = standing,
        kind = kind,
        lap = lap,
        total = total,
        neededToday = standing.state == GoalState.NeededToday && standing.asOf == today && !hasToday,
        overdue = standing.state == GoalState.Overdue && today.isAfter(period.to) && shown < fields.value,
        staleState = untilMet && stateIsStale(standing, period.to, today),
        earlier = earlier,
        days = days,
    )
}

/**
 * Whether an untilMet goal's state, read on an earlier day, no longer holds [today], as its ring
 * outlives both its closing day and its expected last day (T1): "Met today" and "Reached today …"
 * were said of that day, "Needed today" too, and "2 more by Sunday" is wrong past [expectedLast].
 * "Can't be met on time" and the days overdue stay true.
 */
private fun stateIsStale(standing: GoalStanding, expectedLast: LocalDate, today: LocalDate): Boolean =
    standing.asOf != today && when (standing.state) {
        GoalState.Met, GoalState.AtLimit, GoalState.OverLimit, GoalState.ReachedLate, GoalState.NeededToday -> true
        GoalState.OnTrack -> today.isAfter(expectedLast)
        else -> false
    }

/** Whether [track]'s goal is one this Tickdroid can't read (row 7: TalkBack says so, no ring). */
fun goalNeedsUpdate(track: Track, goal: Goal?, today: LocalDate): Boolean {
    val version = goal?.currentVersion(today) ?: return false
    return !version.isReadable(track)
}
