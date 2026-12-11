package com.martinhammer.tickdroid.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Replays the exported schemas and runs the real migrations against them. */
class MigrationTest {

    private val dbName = "migration-test"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        TickdroidDatabase::class.java,
    )

    @Test fun migrate2To3_addsArchivedAt_keepsEverything() {
        helper.createDatabase(dbName, 2).use { db ->
            db.execSQL(
                "INSERT INTO tracks (localId, serverId, name, type, sortOrder, private, dirty, deleted, updatedAtLocal) " +
                    "VALUES (1, 10, 'Meditate', 'boolean', 0, 0, 0, 0, 0)",
            )
            db.execSQL(
                "INSERT INTO ticks (localId, serverId, trackLocalId, date, value, dirty, deleted, updatedAtLocal) " +
                    "VALUES (1, NULL, 1, '2026-04-30', 1, 1, 0, 0)",
            )
            db.execSQL("INSERT INTO track_prefs (serverId, colorKey, emoji) VALUES (10, 'blue', '🧘')")
        }

        // Validates the result against 3.json.
        helper.runMigrationsAndValidate(dbName, 3, true, MIGRATION_2_3).use { db ->
            db.query("SELECT serverId, name, archivedAt FROM tracks").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(10L, c.getLong(0))
                assertEquals("Meditate", c.getString(1))
                assertTrue(c.isNull(2))
            }
            db.query("SELECT trackLocalId, date, value, dirty FROM ticks").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1L, c.getLong(0))
                assertEquals("2026-04-30", c.getString(1))
                assertEquals(1, c.getInt(2))
                assertEquals(1, c.getInt(3))
            }
            db.query("SELECT serverId, colorKey, emoji FROM track_prefs").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(10L, c.getLong(0))
                assertEquals("blue", c.getString(1))
                assertEquals("🧘", c.getString(2))
            }
            db.query("SELECT COUNT(*) FROM tracks WHERE archivedAt IS NOT NULL").use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
        }
    }

    @Test fun migrate3To4_addsPendingDelta_keepsEverything() {
        helper.createDatabase(dbName, 3).use { db ->
            db.execSQL(
                "INSERT INTO tracks (localId, serverId, name, type, sortOrder, private, archivedAt, dirty, deleted, updatedAtLocal) " +
                    "VALUES (1, 10, 'Meditate', 'boolean', 0, 0, NULL, 0, 0, 0), (2, 11, 'Coffee', 'counter', 1, 0, NULL, 0, 0, 0)",
            )
            db.execSQL(
                "INSERT INTO ticks (localId, serverId, trackLocalId, date, value, dirty, deleted, updatedAtLocal) VALUES " +
                    "(1, 100, 1, '2026-04-30', 1, 0, 0, 0), " + // yes/no
                    "(2, 101, 2, '2026-04-29', 3, 0, 0, 0), " + // clean counter
                    "(3, 102, 2, '2026-04-30', 5, 1, 0, 0)", // dirty counter, queued by v3
            )
            db.execSQL("INSERT INTO track_prefs (serverId, colorKey, emoji) VALUES (11, 'brown', '☕')")
        }

        // Validates the result against 4.json.
        helper.runMigrationsAndValidate(dbName, 4, true, MIGRATION_3_4).use { db ->
            db.query("SELECT localId, serverId, trackLocalId, date, value, dirty, deleted, pendingDelta, sentDelta, sentKey FROM ticks ORDER BY localId").use { c ->
                val expected = listOf(
                    listOf(1L, 100L, 1L, "2026-04-30", 1, 0, 0),
                    listOf(2L, 101L, 2L, "2026-04-29", 3, 0, 0),
                    listOf(3L, 102L, 2L, "2026-04-30", 5, 1, 0),
                )
                for (row in expected) {
                    assertTrue(c.moveToNext())
                    assertEquals(row, listOf(c.getLong(0), c.getLong(1), c.getLong(2), c.getString(3), c.getInt(4), c.getInt(5), c.getInt(6)))
                    assertTrue("pendingDelta", c.isNull(7))
                    assertTrue("sentDelta", c.isNull(8))
                    assertTrue("sentKey", c.isNull(9))
                }
                assertFalse(c.moveToNext())
            }
            db.query("SELECT COUNT(*) FROM tracks").use { c ->
                c.moveToFirst()
                assertEquals(2, c.getInt(0))
            }
            db.query("SELECT serverId, colorKey, emoji FROM track_prefs").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(11L, c.getLong(0))
                assertEquals("brown", c.getString(1))
                assertEquals("☕", c.getString(2))
            }
        }
    }

    @Test fun migrate4To5_addsNotesAndRuns_keepsEverything() {
        helper.createDatabase(dbName, 4).use { db ->
            db.execSQL(
                "INSERT INTO tracks (localId, serverId, name, type, sortOrder, private, archivedAt, dirty, deleted, updatedAtLocal) " +
                    "VALUES (1, 11, 'Coffee', 'counter', 0, 0, NULL, 0, 0, 0)",
            )
            db.execSQL(
                "INSERT INTO ticks (localId, serverId, trackLocalId, date, value, dirty, deleted, updatedAtLocal, pendingDelta, sentDelta, sentKey) " +
                    "VALUES (1, 102, 1, '2026-10-28', 5, 1, 0, 0, 2, NULL, NULL)",
            )
            db.execSQL("INSERT INTO track_prefs (serverId, colorKey, emoji) VALUES (11, 'brown', '☕')")
        }

        // Validates the result against 5.json.
        helper.runMigrationsAndValidate(dbName, 5, true, MIGRATION_4_5).use { db ->
            db.query("SELECT value, dirty, pendingDelta FROM ticks").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(listOf(5, 1, 2), listOf(c.getInt(0), c.getInt(1), c.getInt(2)))
            }
            db.query("SELECT serverId, colorKey, emoji FROM track_prefs").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("☕", c.getString(2))
            }
            for (table in listOf("notes", "track_runs")) {
                db.query("SELECT COUNT(*) FROM $table").use { c ->
                    c.moveToFirst()
                    assertEquals(table, 0, c.getInt(0))
                }
            }

            // Both are children of tracks: a track's deletion takes its note and run with it.
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("INSERT INTO notes (trackLocalId, date, text, dirty, baseText) VALUES (1, '2026-10-28', 'n', 0, NULL)")
            db.execSQL("INSERT INTO track_runs (trackLocalId, asOf, isStreak, length, upToYesterday, maxValue) VALUES (1, '2026-10-28', 1, 3, 0, 5)")
            db.execSQL("DELETE FROM tracks WHERE localId = 1")
            for (table in listOf("notes", "track_runs", "ticks")) {
                db.query("SELECT COUNT(*) FROM $table").use { c ->
                    c.moveToFirst()
                    assertEquals("$table cascaded", 0, c.getInt(0))
                }
            }
        }
    }

    @Test fun migrate5To6_deletesNumberAndChoiceMarkers_locksThoseTracks_keepsTheRest() {
        helper.createDatabase(dbName, 5).use { db ->
            listOf(
                "(1, 11, 'Gym', 'boolean')",
                "(2, 12, 'Coffee', 'counter')",
                "(3, 13, 'Run', 'number')",
                "(4, 14, 'Mood', 'choice')",
            ).forEach {
                db.execSQL(
                    "INSERT INTO tracks (localId, serverId, name, type, sortOrder, private, archivedAt, dirty, deleted, updatedAtLocal) " +
                        "VALUES ${it.dropLast(1)}, 0, 0, NULL, 0, 0, 0)",
                )
            }
            (1..4).forEach { track ->
                db.execSQL(
                    "INSERT INTO ticks (serverId, trackLocalId, date, value, dirty, deleted, updatedAtLocal, pendingDelta, sentDelta, sentKey) " +
                        "VALUES (${100 + track}, $track, '2026-11-17', ${if (track == 2) 4 else 1}, 0, 0, 0, NULL, NULL, NULL)",
                )
            }
            db.execSQL("INSERT INTO notes (trackLocalId, date, text, dirty, baseText) VALUES (3, '2026-11-17', '5k', 0, NULL)")
            db.execSQL("INSERT INTO track_prefs (serverId, colorKey, emoji) VALUES (13, 'blue', NULL)")
            db.execSQL("INSERT INTO track_runs (trackLocalId, asOf, isStreak, length, upToYesterday, maxValue) VALUES (3, '2026-11-17', 1, 2, 0, 1)")
        }

        // Validates the result against 6.json.
        helper.runMigrationsAndValidate(dbName, 6, true, MIGRATION_5_6).use { db ->
            db.query("SELECT trackLocalId, value FROM ticks ORDER BY trackLocalId").use { c ->
                val rows = buildList { while (c.moveToNext()) add(c.getLong(0) to c.getInt(1)) }
                assertEquals(listOf(1L to 1, 2L to 4), rows)
            }
            db.query("SELECT localId FROM tracks WHERE awaitingSync = 1 ORDER BY localId").use { c ->
                val locked = buildList { while (c.moveToNext()) add(c.getLong(0)) }
                assertEquals(listOf(3L, 4L), locked)
            }
            db.query("SELECT unit, decimalPlaces, allowNegative, orderedScale FROM tracks WHERE localId = 3").use { c ->
                assertTrue(c.moveToFirst())
                (0..3).forEach { assertTrue(c.isNull(it)) }
            }
            db.query("SELECT text FROM notes").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("5k", c.getString(0))
            }
            db.query("SELECT colorKey, cellLabel FROM track_prefs").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("blue", c.getString(0))
                assertTrue(c.isNull(1))
            }
            db.query("SELECT minValue FROM track_runs").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.isNull(0))
            }
            // track_options exists and goes with its track.
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("INSERT INTO track_options (trackLocalId, place, label) VALUES (4, 1, 'Happy')")
            db.execSQL("DELETE FROM tracks WHERE localId = 4")
            db.query("SELECT COUNT(*) FROM track_options").use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
        }
    }

    @Test fun migrate6To7_addsTheGoalTables_keepsEverything() {
        helper.createDatabase(dbName, 6).use { db ->
            db.execSQL(
                "INSERT INTO tracks (localId, serverId, name, type, sortOrder, private, archivedAt, unit, decimalPlaces, " +
                    "allowNegative, orderedScale, awaitingSync, dirty, deleted, updatedAtLocal) VALUES " +
                    "(1, 11, 'Gym', 'boolean', 0, 0, NULL, NULL, NULL, NULL, NULL, 0, 0, 0, 0), " +
                    "(2, 12, 'Mood', 'choice', 1, 0, NULL, NULL, NULL, NULL, 1, 0, 0, 0, 0)",
            )
            db.execSQL("INSERT INTO track_options (trackLocalId, place, label) VALUES (2, 1, 'Happy'), (2, 2, 'Sad')")
            db.execSQL(
                "INSERT INTO ticks (serverId, trackLocalId, date, value, dirty, deleted, updatedAtLocal, pendingDelta, sentDelta, sentKey) " +
                    "VALUES (101, 1, '2026-12-01', 1, 1, 0, 0, NULL, NULL, NULL)",
            )
            db.execSQL("INSERT INTO track_runs (trackLocalId, asOf, isStreak, length, upToYesterday, maxValue, minValue) VALUES (1, '2026-12-01', 1, 4, 0, 1, NULL)")
        }

        // Validates the result against 7.json.
        helper.runMigrationsAndValidate(dbName, 7, true, MIGRATION_6_7).use { db ->
            db.query("SELECT COUNT(*) FROM tracks").use { c -> c.moveToFirst(); assertEquals(2, c.getInt(0)) }
            db.query("SELECT label FROM track_options ORDER BY place").use { c ->
                assertTrue(c.moveToFirst()); assertEquals("Happy", c.getString(0))
            }
            db.query("SELECT value, dirty FROM ticks").use { c ->
                assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0)); assertEquals(1, c.getInt(1))
            }
            db.query("SELECT length FROM track_runs").use { c -> assertTrue(c.moveToFirst()); assertEquals(4, c.getInt(0)) }
            listOf("goals", "goal_versions", "goal_version_options", "goal_stats", "goal_version_stats").forEach { table ->
                db.query("SELECT COUNT(*) FROM $table").use { c -> c.moveToFirst(); assertEquals(table, 0, c.getInt(0)) }
            }
            // The cascade from tracks reaches a goal's versions and options.
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("INSERT INTO goals (serverId, trackLocalId) VALUES (5, 2)")
            db.execSQL(
                "INSERT INTO goal_versions (serverId, goalServerId, comparison, value, value2, aggregate, periodType, " +
                    "periodUnit, periodCount, since, until) VALUES (7, 5, 'atLeast', 3, NULL, NULL, 'calendar', 'week', 1, '2026-12-01', NULL)",
            )
            db.execSQL("INSERT INTO goal_version_options (versionServerId, place) VALUES (7, 1)")
            db.execSQL("DELETE FROM tracks WHERE localId = 2")
            db.query("SELECT COUNT(*) FROM goal_version_options").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        }
    }
}
