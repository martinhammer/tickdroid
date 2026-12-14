package com.martinhammer.tickdroid.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrackEntity::class,
        TickEntity::class,
        TrackPrefsEntity::class,
        NoteEntity::class,
        TrackRunEntity::class,
        TrackOptionEntity::class,
        GoalEntity::class,
        GoalVersionEntity::class,
        GoalVersionOptionEntity::class,
        GoalStatsEntity::class,
        GoalVersionStatsEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
abstract class TickdroidDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun tickDao(): TickDao
    abstract fun trackPrefsDao(): TrackPrefsDao
    abstract fun noteDao(): NoteDao
    abstract fun trackRunDao(): TrackRunDao
    abstract fun trackOptionDao(): TrackOptionDao
    abstract fun goalDao(): GoalDao
    abstract fun goalStatsDao(): GoalStatsDao

    companion object {
        const val NAME = "tickdroid.db"
    }
}
