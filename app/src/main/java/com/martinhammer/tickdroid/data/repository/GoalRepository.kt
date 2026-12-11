package com.martinhammer.tickdroid.data.repository

import android.util.Log
import com.martinhammer.tickdroid.data.local.GoalDao
import com.martinhammer.tickdroid.data.local.GoalStatsDao
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalStanding
import com.martinhammer.tickdroid.domain.GoalVersionResult
import com.martinhammer.tickdroid.domain.trackGoal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Goals as `GET /api/goals` last answered, and how they stand as stats last said (both written
 * only by the sync layer). The UI checks `ServerFeatures.goals` before showing any of it.
 */
@Singleton
class GoalRepository @Inject constructor(
    private val goalDao: GoalDao,
    private val goalStatsDao: GoalStatsDao,
) {
    /**
     * Each track's goal by track local id: the goal with the lowest id. Any other goal of the
     * same track (a later server may allow several) is ignored in this release, never shown as if
     * it were the track's only one.
     */
    fun observeGoals(): Flow<Map<Long, Goal>> =
        combine(goalDao.observeGoals(), goalDao.observeVersions(), goalDao.observeOptions()) { goals, versions, options ->
            goalsFrom(goals, versions, options).groupBy { it.trackLocalId }.mapValues { (trackLocalId, list) ->
                if (list.size > 1) Log.w(TAG, "Track $trackLocalId has ${list.size} goals; showing the first only")
                trackGoal(list)!!
            }
        }.distinctUntilChanged()

    /**
     * How each track's goal stands, by track local id: the entry for that track's goal (the one
     * [observeGoals] gives). The caller still checks that its version is the current one.
     */
    fun observeStandings(): Flow<Map<Long, GoalStanding>> =
        combine(observeGoals(), goalStatsDao.observeStats()) { goals, stats ->
            val byGoal = stats.associateBy { it.goalServerId }
            goals.mapNotNull { (trackLocalId, goal) ->
                byGoal[goal.serverId]?.toDomain()?.let { trackLocalId to it }
            }.toMap()
        }.distinctUntilChanged()

    /** Each version's own counts, by version id, for Earlier goals. */
    fun observeVersionResults(goalServerId: Long): Flow<Map<Long, GoalVersionResult>> =
        goalStatsDao.observeVersionStats(goalServerId).map { rows ->
            rows.associate { it.versionServerId to GoalVersionResult(it.periodsMet, it.periodsEvaluated) }
        }.distinctUntilChanged()

    private companion object {
        const val TAG = "GoalRepository"
    }
}
