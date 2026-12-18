package com.martinhammer.tickdroid.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalTest {

    private val yesNo = Track(1, 10, "Run", TrackType.YesNo, 0, false)
    private val number = Track(2, 11, "Weight", TrackType.Number, 1, false, decimalPlaces = 1)
    private val choice = Track(3, 12, "Mood", TrackType.Choice, 2, false, options = listOf("Excited", "Happy", "Meh"))

    private val week = GoalPeriod(PeriodType.Calendar, PeriodUnit.Week, 1)

    private fun version(
        id: Long = 41,
        comparison: Comparison? = Comparison.AtLeast,
        value: Long? = 3,
        value2: Long? = null,
        aggregate: Aggregate? = null,
        period: GoalPeriod? = week,
        options: List<Int> = emptyList(),
        since: LocalDate? = LocalDate.of(2026, 11, 30),
        until: LocalDate? = null,
    ) = GoalVersion(id, comparison, value, value2, aggregate, period, options, since, until)

    @Test fun `a plain weekly goal on a known type is readable`() {
        assertTrue(version().isReadable(yesNo))
        assertTrue(version(aggregate = Aggregate.Sum, value = 100_000).isReadable(number))
        assertTrue(version(options = listOf(1, 2)).isReadable(choice))
    }

    @Test fun `this release's period pairs only`() {
        assertTrue(version(period = GoalPeriod(PeriodType.Calendar, PeriodUnit.Month, 3)).isReadable(yesNo))
        assertTrue(version(period = GoalPeriod(PeriodType.Calendar, PeriodUnit.Day, 1)).isReadable(yesNo))
        assertTrue("a 1-day fixed goal", version(period = GoalPeriod(PeriodType.Fixed, PeriodUnit.Day, 1)).isReadable(yesNo))
        assertTrue(version(period = GoalPeriod(PeriodType.Fixed, PeriodUnit.Day, 3)).isReadable(yesNo))
        assertFalse("a fixed week", version(period = GoalPeriod(PeriodType.Fixed, PeriodUnit.Week, 1)).isReadable(yesNo))
        assertFalse("calendar 2 days", version(period = GoalPeriod(PeriodType.Calendar, PeriodUnit.Day, 2)).isReadable(yesNo))
        assertFalse(version(period = GoalPeriod(PeriodType.Calendar, PeriodUnit.Week, 0)).isReadable(yesNo))
        assertFalse(version(period = GoalPeriod(PeriodType.Calendar, PeriodUnit.Week, 100)).isReadable(yesNo))
        assertFalse("unknown type, unit or a missing count", version(period = null).isReadable(yesNo))
    }

    @Test fun `an untilMet goal is readable with any unit, at least or exactly, a Number in total`() {
        for (unit in PeriodUnit.entries) {
            val period = GoalPeriod(PeriodType.UntilMet, unit, 10)
            assertTrue(version(period = period).isReadable(yesNo))
            assertTrue(version(comparison = Comparison.Exactly, period = period).isReadable(yesNo))
        }
        val ten = GoalPeriod(PeriodType.UntilMet, PeriodUnit.Day, 10)
        assertTrue(version(period = ten.copy(count = 1)).isReadable(yesNo))
        assertTrue(version(period = ten, options = listOf(1)).isReadable(choice))
        assertFalse(version(period = ten.copy(count = 100)).isReadable(yesNo))
        assertFalse(version(comparison = Comparison.AtMost, period = ten).isReadable(yesNo))
        assertFalse(version(comparison = Comparison.Between, value2 = 5, period = ten).isReadable(yesNo))
        assertTrue(version(aggregate = Aggregate.Sum, period = ten).isReadable(number))
        assertFalse(version(aggregate = Aggregate.Average, period = ten).isReadable(number))
        assertEquals(PeriodType.UntilMet, PeriodType.fromWire("untilMet"))
    }

    @Test fun `unknown comparison, aggregate or track type is read-only`() {
        assertFalse(version(comparison = null).isReadable(yesNo))
        assertFalse("a Number needs a known aggregate", version(aggregate = null).isReadable(number))
        assertFalse(version().isReadable(yesNo.copy(type = TrackType.Unknown("scale"))))
    }

    @Test fun `values must be there, value2 exactly with between, a Choice needs options`() {
        assertFalse(version(value = null).isReadable(yesNo))
        assertTrue(version(comparison = Comparison.Between, value = 2, value2 = 4).isReadable(yesNo))
        assertFalse(version(comparison = Comparison.Between, value = 2, value2 = null).isReadable(yesNo))
        assertFalse(version(comparison = Comparison.AtMost, value = 2, value2 = 4).isReadable(yesNo))
        assertFalse(version(options = emptyList()).isReadable(choice))
        assertFalse(version(since = null).isReadable(yesNo))
    }

    @Test fun `fields only for a readable version, aggregate and options only on their types`() {
        assertNull(version(comparison = null).fields(yesNo))
        val fields = version(aggregate = Aggregate.Sum, options = listOf(2)).fields(yesNo)!!
        assertNull(fields.aggregate)
        assertEquals(emptyList<Int>(), fields.options)
        assertEquals(listOf(1, 3), version(options = listOf(1, 3)).fields(choice)!!.options)
    }

    @Test fun `currentVersion is until null and since not after today, never the last one`() {
        val today = LocalDate.of(2026, 12, 5)
        val ended = version(id = 30, since = LocalDate.of(2026, 10, 5), until = LocalDate.of(2026, 12, 2))
        val current = version(id = 41, since = LocalDate.of(2026, 12, 2))
        assertEquals(41L, Goal(12, 1, listOf(ended, current)).currentVersion(today)?.serverId)
        val future = version(id = 50, since = LocalDate.of(2026, 12, 6))
        val goal = Goal(12, 1, listOf(ended, future))
        assertNull(goal.currentVersion(today))
        assertTrue(goal.hasEnded(today))
        assertEquals(listOf(30L, 50L), goal.earlierVersions(today).map { it.serverId })
        assertFalse(Goal(12, 1, emptyList()).hasEnded(today))
        assertEquals(listOf(30L), Goal(12, 1, listOf(ended, current)).earlierVersions(today).map { it.serverId })
    }

    @Test fun `samePeriod reads a 1-day fixed goal as calendar`() {
        assertTrue(samePeriod(GoalPeriod(PeriodType.Fixed, PeriodUnit.Day, 1), GoalPeriod(PeriodType.Calendar, PeriodUnit.Day, 1)))
        assertFalse(samePeriod(week, GoalPeriod(PeriodType.Calendar, PeriodUnit.Week, 2)))
        assertFalse(samePeriod(GoalPeriod(PeriodType.Fixed, PeriodUnit.Day, 7), week))
        val untilMetDay = GoalPeriod(PeriodType.UntilMet, PeriodUnit.Day, 1)
        assertFalse(samePeriod(untilMetDay, GoalPeriod(PeriodType.Calendar, PeriodUnit.Day, 1)))
        assertFalse(samePeriod(untilMetDay, GoalPeriod(PeriodType.Fixed, PeriodUnit.Day, 1)))
        assertTrue(samePeriod(untilMetDay, untilMetDay.copy()))
    }

    @Test fun `a write's period type is fixed for 2 or more days, calendar otherwise`() {
        assertEquals(PeriodType.Fixed, GoalPeriod.of(PeriodUnit.Day, 3).type)
        assertEquals(PeriodType.Calendar, GoalPeriod.of(PeriodUnit.Day, 1).type)
        assertEquals(PeriodType.Calendar, GoalPeriod.of(PeriodUnit.Month, 2).type)
    }

    @Test fun `several goals on a track - the lowest id is the track's`() {
        assertEquals(7L, trackGoal(listOf(Goal(9, 1, emptyList()), Goal(7, 1, emptyList())))?.serverId)
        assertNull(trackGoal(emptyList()))
    }

    @Test fun `states read from the wire, an unknown one kept`() {
        assertEquals(GoalState.NeededToday, GoalState.fromWire("neededToday"))
        assertEquals(GoalState.Overdue, GoalState.fromWire("overdue"))
        assertEquals(GoalState.ReachedLate, GoalState.fromWire("reachedLate"))
        assertEquals(GoalState.Unknown("almostThere"), GoalState.fromWire("almostThere"))
        assertNull(Comparison.fromWire("near"))
        assertEquals(Comparison.Between, Comparison.fromWire("between"))
    }

}
