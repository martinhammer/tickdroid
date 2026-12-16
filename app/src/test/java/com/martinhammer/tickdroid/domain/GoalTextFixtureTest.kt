package com.martinhammer.tickdroid.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Every case of Tickbuddy's `tests/fixtures/goal-texts.json` (with goals that wait until
 * they're met), through the hand-written British English of [FixtureGoalFormat]. Cases in another
 * locale are skipped here: GoalTextIcuTest runs them through the phone's formatter.
 * `src/test/resources/goal-texts.json` is a copy: replace it from Tickbuddy when the web's texts
 * change, never edit it.
 */
class GoalTextFixtureTest {

    private fun british(locale: Locale, format: GoalFormat) = format.takeIf { locale == Locale.UK }

    @Test fun `every British fixture case passes`() {
        val fixture = checkNotNull(javaClass.classLoader?.getResource("goal-texts.json")).readText()
        val (cases, mismatches) = GoalTextFixture.run(fixture) { british(it, FixtureGoalFormat) }
        assertEquals(125, cases)
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    @Test fun `the runner catches a difference - Sep instead of Sept`() {
        val fixture = checkNotNull(javaClass.classLoader?.getResource("goal-texts.json")).readText()
        val sep = object : GoalFormat by FixtureGoalFormat {
            override fun date(day: java.time.LocalDate, parts: DateParts) =
                FixtureGoalFormat.date(day, parts).replace("Sept", "Sep")
        }
        val (_, mismatches) = GoalTextFixture.run(fixture) { british(it, sep) }
        assertEquals(setOf("state", "line", "summary"), mismatches.map { it.field }.toSet())
        assertTrue(mismatches.all { "30 Sep 2027" in it.got })
    }
}
