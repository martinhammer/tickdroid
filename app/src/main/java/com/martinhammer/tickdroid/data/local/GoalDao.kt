package com.martinhammer.tickdroid.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** `goals`, `goal_versions` and `goal_version_options`, written only by `SyncManager.reconcileGoals`. */
@Dao
interface GoalDao {

    @Query("SELECT * FROM goals")
    fun observeGoals(): Flow<List<GoalEntity>>

    @Query("SELECT * FROM goal_versions")
    fun observeVersions(): Flow<List<GoalVersionEntity>>

    @Query("SELECT * FROM goal_version_options ORDER BY versionServerId, place")
    fun observeOptions(): Flow<List<GoalVersionOptionEntity>>

    @Query("SELECT * FROM goals")
    suspend fun getGoals(): List<GoalEntity>

    @Query("SELECT * FROM goal_versions")
    suspend fun getVersions(): List<GoalVersionEntity>

    @Query("SELECT * FROM goal_version_options ORDER BY versionServerId, place")
    suspend fun getOptions(): List<GoalVersionOptionEntity>

    /** Every goal goes, and with it (cascade) every version and option, then the answer goes in. */
    @Transaction
    suspend fun replaceAll(
        goals: List<GoalEntity>,
        versions: List<GoalVersionEntity>,
        options: List<GoalVersionOptionEntity>,
    ) {
        deleteAllGoals()
        insertGoals(goals)
        insertVersions(versions)
        insertOptions(options)
    }

    @Query("DELETE FROM goals")
    suspend fun deleteAllGoals()

    @Insert
    suspend fun insertGoals(rows: List<GoalEntity>)

    @Insert
    suspend fun insertVersions(rows: List<GoalVersionEntity>)

    @Insert
    suspend fun insertOptions(rows: List<GoalVersionOptionEntity>)
}

/** `goal_stats` and `goal_version_stats`, replaced wholesale with `track_runs` on every stats read. */
@Dao
interface GoalStatsDao {

    @Query("SELECT * FROM goal_stats")
    fun observeStats(): Flow<List<GoalStatsEntity>>

    @Query("SELECT * FROM goal_stats")
    suspend fun getStats(): List<GoalStatsEntity>

    @Query("SELECT * FROM goal_version_stats WHERE goalServerId = :goalServerId")
    fun observeVersionStats(goalServerId: Long): Flow<List<GoalVersionStatsEntity>>

    @Query("SELECT * FROM goal_version_stats")
    suspend fun getVersionStats(): List<GoalVersionStatsEntity>

    @Transaction
    suspend fun replaceAll(stats: List<GoalStatsEntity>, versionStats: List<GoalVersionStatsEntity>) {
        deleteAllStats()
        deleteAllVersionStats()
        insertStats(stats)
        insertVersionStats(versionStats)
    }

    @Query("DELETE FROM goal_stats")
    suspend fun deleteAllStats()

    @Query("DELETE FROM goal_version_stats")
    suspend fun deleteAllVersionStats()

    @Insert
    suspend fun insertStats(rows: List<GoalStatsEntity>)

    @Insert
    suspend fun insertVersionStats(rows: List<GoalVersionStatsEntity>)
}
