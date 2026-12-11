package com.martinhammer.tickdroid.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// Goals (capability `goals`), as `GET /api/goals` last answered: replaced wholesale on every read
// (`SyncManager.reconcileGoals`). Goal ids never change. Each goal goes with its track
// (`ON DELETE CASCADE`), each version with its goal, each option with its version.

/** A track's goal; its versions are in `goal_versions`. */
@Entity(
    tableName = "goals",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["localId"],
            childColumns = ["trackLocalId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["trackLocalId"])],
)
data class GoalEntity(
    @PrimaryKey val serverId: Long,
    val trackLocalId: Long,
)

/**
 * One version of a goal, the server's fields as columns. Every goal column is nullable: a field
 * the phone couldn't read is stored as null and makes the version read-only (`GoalVersion
 * .isReadable`). [comparison], [aggregate], [periodType] and [periodUnit] hold the wire values as
 * sent (an unknown one stays unknown). [value] and [value2] are in tick units: days or a Counter
 * value as they are, a Number in thousandths.
 */
@Entity(
    tableName = "goal_versions",
    foreignKeys = [
        ForeignKey(
            entity = GoalEntity::class,
            parentColumns = ["serverId"],
            childColumns = ["goalServerId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["goalServerId"])],
)
data class GoalVersionEntity(
    @PrimaryKey val serverId: Long,
    val goalServerId: Long,
    val comparison: String?,
    val value: Long?,
    val value2: Long?,
    val aggregate: String?,
    val periodType: String?,
    val periodUnit: String?,
    val periodCount: Int?,
    /** ISO YYYY-MM-DD. */
    val since: String?,
    /** ISO YYYY-MM-DD; null while current. */
    val until: String?,
)

/** One of a Choice goal's options, by place; one row each, as `track_options`. */
@Entity(
    tableName = "goal_version_options",
    primaryKeys = ["versionServerId", "place"],
    foreignKeys = [
        ForeignKey(
            entity = GoalVersionEntity::class,
            parentColumns = ["serverId"],
            childColumns = ["versionServerId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class GoalVersionOptionEntity(
    val versionServerId: Long,
    val place: Int,
)

/**
 * How a goal stands, from `goals` in `GET /api/stats` as of [asOf]; replaced wholesale with
 * `track_runs` on every stats read. No foreign key to `goals` (stats may name a goal the goals
 * read missed), only to its track. [progress], [remaining] and [base] are in tick units (a Number
 * in thousandths) and 64-bit. [windowFrom] and [base] are the phone's snapshot (decision 3).
 */
@Entity(
    tableName = "goal_stats",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["localId"],
            childColumns = ["trackLocalId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["trackLocalId"])],
)
data class GoalStatsEntity(
    @PrimaryKey val goalServerId: Long,
    val trackLocalId: Long,
    /** The phone's today the stats were asked for, ISO YYYY-MM-DD. */
    val asOf: String,
    val versionServerId: Long?,
    val periodFrom: String?,
    val periodTo: String?,
    val progress: Long?,
    val state: String?,
    val remaining: Long?,
    val daysLeft: Int?,
    val runIsStreak: Boolean?,
    val runLength: Int?,
    val periodsMet: Int,
    val periodsEvaluated: Int,
    val windowFrom: String?,
    val base: Long?,
)

/** A version's own counts ("7 of 8 weeks met"), replaced with `goal_stats`. */
@Entity(tableName = "goal_version_stats")
data class GoalVersionStatsEntity(
    @PrimaryKey val versionServerId: Long,
    val goalServerId: Long,
    val periodsMet: Int,
    val periodsEvaluated: Int,
)
