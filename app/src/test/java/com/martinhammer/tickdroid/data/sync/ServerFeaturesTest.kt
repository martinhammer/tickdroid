package com.martinhammer.tickdroid.data.sync

import com.martinhammer.tickdroid.data.remote.dto.TickbuddyCapability
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerFeaturesTest {

    @Test fun `archivedTracks true only when the flag is true`() {
        assertTrue(archivedTracksFlag(TickbuddyCapability(features = mapOf("archivedTracks" to true))))
    }

    @Test fun `a missing capability, a missing flag or false mean false`() {
        assertFalse(archivedTracksFlag(null))
        assertFalse(archivedTracksFlag(TickbuddyCapability(version = "1.2.0")))
        assertFalse(archivedTracksFlag(TickbuddyCapability(features = mapOf("other" to true))))
        assertFalse(archivedTracksFlag(TickbuddyCapability(features = mapOf("archivedTracks" to false))))
    }

    private val tickFlags = mapOf<String, (TickbuddyCapability?) -> Boolean>(
        "booleanSet" to ::booleanSetFlag,
        "counterIncrement" to ::counterIncrementFlag,
        "idempotencyKey" to ::idempotencyKeyFlag,
    )

    @Test fun `the tick-write flags are true only when the flag is true`() {
        tickFlags.forEach { (name, flag) ->
            assertTrue(name, flag(TickbuddyCapability(features = mapOf(name to true))))
            assertFalse(name, flag(null))
            assertFalse(name, flag(TickbuddyCapability(version = "2.2.0")))
            assertFalse(name, flag(TickbuddyCapability(features = mapOf("archivedTracks" to true))))
            assertFalse(name, flag(TickbuddyCapability(features = mapOf(name to false))))
        }
    }

    private val noteAndStatsFlags = mapOf<String, (TickbuddyCapability?) -> Boolean>(
        "notes" to ::notesFlag,
        "notesAppend" to ::notesAppendFlag,
        "stats" to ::statsFlag,
    )

    @Test fun `the notes and stats flags are true only when the flag is true`() {
        noteAndStatsFlags.forEach { (name, flag) ->
            assertTrue(name, flag(TickbuddyCapability(features = mapOf(name to true))))
            assertFalse(name, flag(null))
            assertFalse(name, flag(TickbuddyCapability(version = "2.3.0")))
            assertFalse(name, flag(TickbuddyCapability(features = mapOf("archivedTracks" to true))))
            assertFalse(name, flag(TickbuddyCapability(features = mapOf(name to false))))
        }
    }

    @Test fun `the Number and Choice flags are true only when the flag is true`() {
        assertTrue(numberTracksFlag(TickbuddyCapability(features = mapOf("numberTracks" to true))))
        assertTrue(choiceTracksFlag(TickbuddyCapability(features = mapOf("choiceTracks" to true))))
        assertFalse(numberTracksFlag(TickbuddyCapability(features = mapOf("choiceTracks" to true))))
        assertFalse(choiceTracksFlag(null))
        assertFalse(numberTracksFlag(TickbuddyCapability(features = mapOf("numberTracks" to false))))
    }

    @Test fun `the goals flag is true only when the flag is true`() {
        assertTrue(goalsFlag(TickbuddyCapability(features = mapOf("goals" to true))))
        assertFalse(goalsFlag(null))
        assertFalse(goalsFlag(TickbuddyCapability(version = "3.2.0", features = mapOf("stats" to true))))
        assertFalse(goalsFlag(TickbuddyCapability(features = mapOf("goals" to false))))
    }

    @Test fun `the goalsUntilMet flag is true only when the flag is true`() {
        assertTrue(goalsUntilMetFlag(TickbuddyCapability(features = mapOf("goals" to true, "goalsUntilMet" to true))))
        assertFalse(goalsUntilMetFlag(null))
        assertFalse(goalsUntilMetFlag(TickbuddyCapability(version = "3.3.1", features = mapOf("goals" to true))))
        assertFalse(goalsUntilMetFlag(TickbuddyCapability(features = mapOf("goalsUntilMet" to false))))
    }
}
