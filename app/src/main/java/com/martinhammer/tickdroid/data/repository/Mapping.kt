package com.martinhammer.tickdroid.data.repository

import com.martinhammer.tickdroid.data.local.GoalEntity
import com.martinhammer.tickdroid.data.local.GoalStatsEntity
import com.martinhammer.tickdroid.data.local.GoalVersionEntity
import com.martinhammer.tickdroid.data.local.GoalVersionOptionEntity
import com.martinhammer.tickdroid.data.local.TickEntity
import com.martinhammer.tickdroid.data.local.TrackEntity
import com.martinhammer.tickdroid.data.local.TrackOptionEntity
import com.martinhammer.tickdroid.domain.Aggregate
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalPeriod
import com.martinhammer.tickdroid.domain.GoalRun
import com.martinhammer.tickdroid.domain.GoalStanding
import com.martinhammer.tickdroid.domain.GoalState
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.PeriodRange
import com.martinhammer.tickdroid.domain.PeriodType
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Tick
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackType
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** [options] are a Choice track's labels in place order (from `track_options`). */
fun TrackEntity.toDomain(options: List<String> = emptyList()): Track = Track(
    localId = localId,
    serverId = serverId,
    name = name,
    type = TrackType.fromWire(type),
    sortOrder = sortOrder,
    private = private,
    archivedAt = archivedAt?.let(LocalDate::parse),
    unit = unit,
    decimalPlaces = decimalPlaces,
    allowNegative = allowNegative,
    options = options,
    orderedScale = orderedScale,
    awaitingSync = awaitingSync,
)

/** Labels by track local id, each in place order. */
internal fun List<TrackOptionEntity>.labelsByTrack(): Map<Long, List<String>> =
    groupBy { it.trackLocalId }.mapValues { (_, rows) -> rows.sortedBy { it.place }.map { it.label } }

fun TickEntity.toDomain(): Tick = Tick(
    trackLocalId = trackLocalId,
    date = LocalDate.parse(date),
    value = value,
)

/** [options] are this version's places, ascending (from `goal_version_options`). */
fun GoalVersionEntity.toDomain(options: List<Int> = emptyList()): GoalVersion {
    val type = PeriodType.fromWire(periodType)
    val unit = PeriodUnit.fromWire(periodUnit)
    val count = periodCount
    return GoalVersion(
        serverId = serverId,
        comparison = Comparison.fromWire(comparison),
        value = value,
        value2 = value2,
        aggregate = Aggregate.fromWire(aggregate),
        period = if (type != null && unit != null && count != null) GoalPeriod(type, unit, count) else null,
        options = options,
        since = since?.let(::parseDateOrNull),
        until = until?.let(::parseDateOrNull),
    )
}

/** Goals built from Room's three goal tables, each goal's versions oldest first by `since`. */
internal fun goalsFrom(
    goals: List<GoalEntity>,
    versions: List<GoalVersionEntity>,
    options: List<GoalVersionOptionEntity>,
): List<Goal> {
    val placesByVersion = options.groupBy { it.versionServerId }.mapValues { (_, rows) -> rows.map { it.place }.sorted() }
    val versionsByGoal = versions.groupBy { it.goalServerId }
    return goals.map { goal ->
        Goal(
            serverId = goal.serverId,
            trackLocalId = goal.trackLocalId,
            versions = versionsByGoal[goal.serverId].orEmpty()
                .map { it.toDomain(placesByVersion[it.serverId].orEmpty()) }
                .sortedWith(compareBy(nullsFirst()) { it.since }),
        )
    }
}

fun GoalStatsEntity.toDomain(): GoalStanding? {
    val asOfDate = parseDateOrNull(asOf) ?: return null
    val from = periodFrom?.let(::parseDateOrNull)
    val to = periodTo?.let(::parseDateOrNull)
    return GoalStanding(
        goalId = goalServerId,
        asOf = asOfDate,
        versionId = versionServerId,
        period = if (from != null && to != null) PeriodRange(from, to) else null,
        progress = progress,
        state = state?.let(GoalState::fromWire),
        remaining = remaining,
        daysLeft = daysLeft,
        run = if (runIsStreak != null && runLength != null) GoalRun(runIsStreak, runLength) else null,
        periodsMet = periodsMet,
        periodsEvaluated = periodsEvaluated,
        windowFrom = windowFrom?.let(::parseDateOrNull),
        base = base,
    )
}

/** An ISO date, or null when it isn't one (a field of a later server, read leniently). */
internal fun parseDateOrNull(text: String): LocalDate? = try {
    LocalDate.parse(text)
} catch (_: DateTimeParseException) {
    null
}
