package com.martinhammer.tickdroid.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every case of Tickbuddy's `tests/fixtures/goal-texts.json` (main at 4e8f317, the "met when
 * certain" fix after v3.3.0), through the hand-written British English of [FixtureGoalFormat].
 * `src/test/resources/goal-texts.json` is a copy: replace it from Tickbuddy when the web's texts
 * change, never edit it.
 */
class GoalTextFixtureTest {

    @Test fun `every fixture case passes`() {
        val fixture = checkNotNull(javaClass.classLoader?.getResource("goal-texts.json")).readText()
        val (cases, mismatches) = GoalTextFixture.run(fixture, FixtureGoalFormat)
        assertEquals(97, cases)
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    @Test fun `the runner catches a difference - Sep instead of Sept`() {
        val fixture = checkNotNull(javaClass.classLoader?.getResource("goal-texts.json")).readText()
        val sep = object : GoalFormat by FixtureGoalFormat {
            override fun date(day: java.time.LocalDate, parts: DateParts) =
                FixtureGoalFormat.date(day, parts).replace("Sept", "Sep")
        }
        val (_, mismatches) = GoalTextFixture.run(fixture, sep)
        assertEquals(setOf("state", "line", "summary"), mismatches.map { it.field }.toSet())
        assertTrue(mismatches.all { "30 Sep 2027" in it.got })
    }
}
