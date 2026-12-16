package com.martinhammer.tickdroid.domain

import java.time.LocalDate

// Goals (Tickbuddy 3.3.0, capability `goals`): a track's goal, its versions and how it stands.
// Pure and JVM-tested (GoalTest). Progress, states and goal streaks come from the server
// (`goals` in `GET /api/stats`); the phone only adds its own entries to the server's total
// (GoalMeasure) and words the rest.

enum class Comparison(val wire: String) {
    AtLeast("atLeast"),
    AtMost("atMost"),
    Exactly("exactly"),
    Between("between");

    companion object {
        /** Null for a comparison this Tickdroid doesn't know: the version is then read-only. */
        fun fromWire(value: String?): Comparison? = entries.firstOrNull { it.wire == value }
    }
}

/** A Number goal's aggregate: "in total" or "on average" (over the days with an entry). */
enum class Aggregate(val wire: String) {
    Sum("sum"),
    Average("average");

    companion object {
        fun fromWire(value: String?): Aggregate? = entries.firstOrNull { it.wire == value }
    }
}

enum class PeriodType(val wire: String) {
    Calendar("calendar"),
    Fixed("fixed"),

    /**
     * Each period ends on the day the goal is met and the next starts the day after (capability
     * `goalsUntilMet`); unit and count only say when that is expected.
     */
    UntilMet("untilMet");

    companion object {
        fun fromWire(value: String?): PeriodType? = entries.firstOrNull { it.wire == value }
    }
}

enum class PeriodUnit(val wire: String) {
    Day("day"),
    Week("week"),
    Month("month");

    companion object {
        fun fromWire(value: String?): PeriodUnit? = entries.firstOrNull { it.wire == value }
    }
}

/** The most periods of one unit a goal can count (the server's `GoalFields::MAX_PERIOD_COUNT`). */
const val MAX_PERIOD_COUNT = 99

data class GoalPeriod(val type: PeriodType, val unit: PeriodUnit, val count: Int) {
    /** Whether each period ends on the day the goal is met ([PeriodType.UntilMet]). */
    val isUntilMet: Boolean get() = type == PeriodType.UntilMet

    /**
     * A 1-day goal may be saved as calendar or fixed and both mean the same, so it reads as
     * calendar (the API's forward-compatibility rule: compare after reading a 1-day `fixed` as
     * `calendar`). A 1-day `untilMet` goal stays its own: an overdue day carries on.
     */
    fun normalised(): GoalPeriod =
        if (unit == PeriodUnit.Day && count == 1 && !isUntilMet) copy(type = PeriodType.Calendar) else this

    /** One of this release's pairs: calendar week, month or 1 day; fixed days; untilMet any unit; count 1 to 99. */
    val isKnown: Boolean
        get() = count in 1..MAX_PERIOD_COUNT && when (type) {
            PeriodType.Calendar -> unit != PeriodUnit.Day || count == 1
            PeriodType.Fixed -> unit == PeriodUnit.Day
            PeriodType.UntilMet -> true
        }

    companion object {
        /**
         * The period a write means when it leaves `period[type]` out, as the server reads it:
         * fixed for 2 or more days, calendar otherwise.
         */
        fun of(unit: PeriodUnit, count: Int): GoalPeriod =
            GoalPeriod(if (unit == PeriodUnit.Day && count >= 2) PeriodType.Fixed else PeriodType.Calendar, unit, count)
    }
}

/** Same type, unit and count, a 1-day goal alike whether calendar or fixed (the web's `samePeriod`). */
fun samePeriod(a: GoalPeriod, b: GoalPeriod): Boolean = a.normalised() == b.normalised()

/**
 * What a goal says, as the phone writes it: the fields of `POST /api/goals` and of a fix.
 * [value] and [value2] are in tick units: days or a Counter value as they are, a Number in
 * thousandths. [value2] only with [Comparison.Between]; [aggregate] only on a Number; [options]
 * (places, ascending) only on a Choice. The period's type is sent only to a server with
 * `goalsUntilMet`.
 */
data class GoalFields(
    val comparison: Comparison,
    val value: Long,
    val value2: Long?,
    val aggregate: Aggregate?,
    val period: GoalPeriod,
    val options: List<Int> = emptyList(),
)

/**
 * One version of a goal: what it said from [since] up to the day before [until] (null while
 * current). Every field may be null when the phone couldn't read it, which makes the version
 * read-only ([isReadable]); [options] is empty then too.
 */
data class GoalVersion(
    val serverId: Long,
    val comparison: Comparison?,
    val value: Long?,
    val value2: Long?,
    val aggregate: Aggregate?,
    val period: GoalPeriod?,
    val options: List<Int>,
    val since: LocalDate?,
    val until: LocalDate?,
) {
    /**
     * Whether this Tickdroid can show and change the version (the API's forward-compatibility
     * rule, in one place). Anything else is shown as "Goal: Tickdroid update required" and never
     * written to.
     */
    fun isReadable(track: Track): Boolean {
        val period = period ?: return false
        val knownType = when (track.type) {
            TrackType.YesNo, TrackType.Counter, TrackType.Number, TrackType.Choice -> true
            is TrackType.Unknown -> false
        }
        return knownType &&
            comparison != null &&
            (track.type != TrackType.Number || aggregate != null) &&
            period.isKnown &&
            (!period.isUntilMet || isUntilMetShape(track)) &&
            value != null &&
            (value2 != null) == (comparison == Comparison.Between) &&
            (track.type != TrackType.Choice || options.isNotEmpty()) &&
            since != null
    }

    /** What an `untilMet` goal can be: at least or exactly, a Number only in total. */
    private fun isUntilMetShape(track: Track): Boolean =
        (comparison == Comparison.AtLeast || comparison == Comparison.Exactly) &&
            (track.type != TrackType.Number || aggregate == Aggregate.Sum)

    /** The version's fields, for a fix or a comparison; null when it isn't [isReadable]. */
    fun fields(track: Track): GoalFields? {
        if (!isReadable(track)) return null
        return GoalFields(
            comparison = comparison!!,
            value = value!!,
            value2 = value2,
            aggregate = if (track.type == TrackType.Number) aggregate else null,
            period = period!!,
            options = if (track.type == TrackType.Choice) options else emptyList(),
        )
    }
}

/** A track's goal: its id is kept for life, each change is a version. */
data class Goal(
    val serverId: Long,
    val trackLocalId: Long,
    /** Oldest first by `since`. */
    val versions: List<GoalVersion>,
) {
    /**
     * The version in force today: `until` null and `since` not after today. Never "the last one"
     * or "the one with `until` null" alone (a version's `since` may be after today).
     */
    fun currentVersion(today: LocalDate): GoalVersion? =
        versions.firstOrNull { it.until == null && it.since != null && !it.since.isAfter(today) }

    /** The goal has versions but none is current: "No active goal". */
    fun hasEnded(today: LocalDate): Boolean = versions.isNotEmpty() && currentVersion(today) == null

    /** The versions other than the current one, oldest first: the Goal screen's Earlier goals. */
    fun earlierVersions(today: LocalDate): List<GoalVersion> {
        val current = currentVersion(today)
        return versions.filter { it.serverId != current?.serverId }
    }
}

/**
 * A track's goal among [goals] of that track: the one with the lowest id. A later server may allow
 * several goals per track; this release shows the first and ignores the rest (never as if it were
 * the track's only one). The caller logs when there are more.
 */
fun trackGoal(goals: List<Goal>): Goal? = goals.minByOrNull { it.serverId }

/** A goal's state in the open period, as the server worked it out. */
sealed interface GoalState {
    data object OnTrack : GoalState
    data object NeededToday : GoalState
    data object Met : GoalState
    data object CantBeMet : GoalState
    data object AtLimit : GoalState
    data object OverLimit : GoalState
    data object NoEntries : GoalState
    data object InProgress : GoalState

    /** `untilMet` only: past the expected last day and not met yet. */
    data object Overdue : GoalState

    /** `untilMet` only: reached today, after the expected last day. */
    data object ReachedLate : GoalState

    /** A state this Tickdroid doesn't know: the goal shows its sentence and progress, no state text. */
    data class Unknown(val wire: String?) : GoalState

    companion object {
        fun fromWire(value: String?): GoalState = when (value) {
            "onTrack" -> OnTrack
            "neededToday" -> NeededToday
            "met" -> Met
            "cantBeMet" -> CantBeMet
            "atLimit" -> AtLimit
            "overLimit" -> OverLimit
            "noEntries" -> NoEntries
            "inProgress" -> InProgress
            "overdue" -> Overdue
            "reachedLate" -> ReachedLate
            else -> Unknown(value)
        }
    }
}

/** A goal streak (or break), [length] in periods. */
data class GoalRun(val isStreak: Boolean, val length: Int)

/** A period's first and last day, both included. */
data class PeriodRange(val from: LocalDate, val to: LocalDate)

/**
 * How a goal stands, from `goals` in `GET /api/stats` as of [asOf] (the phone's today when it was
 * read), plus the phone's snapshot ([windowFrom], [base]) taken in the same lock. Use it only when
 * [versionId] is the track's current version's id (match by id, never by position).
 */
data class GoalStanding(
    val goalId: Long,
    val asOf: LocalDate,
    /** Null when the goal has no version in force (it ended): then the open-period fields are null. */
    val versionId: Long?,
    /** On an `untilMet` goal `to` is the expected last day, before today while overdue. */
    val period: PeriodRange?,
    /** In tick units (a Number in thousandths); null with no entries. */
    val progress: Long?,
    /** Null with no version in force; [GoalState.Unknown] for a state this Tickdroid doesn't know. */
    val state: GoalState?,
    val remaining: Long?,
    val daysLeft: Int?,
    val run: GoalRun?,
    val periodsMet: Int,
    val periodsEvaluated: Int,
    /**
     * The first of the phone's days inside the open period (`max(period.from, today − 30)`), over
     * which [base] was taken; null when the ring follows the server's progress as last read.
     */
    val windowFrom: LocalDate?,
    /**
     * `progress − the phone's measure over windowFrom..today` at the stats read (decision 3), for
     * counts and sums. Null with [windowFrom] set: a Number average whose whole period is in the
     * phone's days, which the ring works out live from the phone's entries.
     */
    val base: Long?,
)

/** A version's own counts, for Earlier goals' "7 of 8 weeks met". */
data class GoalVersionResult(val periodsMet: Int, val periodsEvaluated: Int)
