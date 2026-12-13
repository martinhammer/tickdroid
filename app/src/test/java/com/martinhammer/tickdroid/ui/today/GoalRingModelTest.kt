package com.martinhammer.tickdroid.ui.today

import com.martinhammer.tickdroid.data.repository.TickKey
import com.martinhammer.tickdroid.domain.Aggregate
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.FixtureGoalFormat
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalPeriod
import com.martinhammer.tickdroid.domain.GoalStanding
import com.martinhammer.tickdroid.domain.GoalText
import com.martinhammer.tickdroid.domain.GoalState
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.PeriodRange
import com.martinhammer.tickdroid.domain.PeriodType
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Tick
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalRingModelTest {

    private val today = LocalDate.of(2026, 12, 9) // Wednesday
    private val monday = LocalDate.of(2026, 12, 7)
    private val sunday = LocalDate.of(2026, 12, 13)
    private val yesNo = Track(1, 10, "Exercise", TrackType.YesNo, 1, false)
    private val counter = yesNo.copy(type = TrackType.Counter)
    private val km = yesNo.copy(type = TrackType.Number, unit = "km", decimalPlaces = 1, allowNegative = false)
    private val choice = yesNo.copy(type = TrackType.Choice, options = listOf("Bad", "OK", "Good"))
    private val week = GoalPeriod.of(PeriodUnit.Week, 1)

    private fun version(
        comparison: Comparison = Comparison.AtLeast,
        value: Long = 5,
        value2: Long? = null,
        aggregate: Aggregate? = null,
        options: List<Int> = emptyList(),
        period: GoalPeriod = week,
    ) = GoalVersion(70, comparison, value, value2, aggregate, period, options, LocalDate.of(2026, 11, 30), null)

    private fun goal(v: GoalVersion = version()) = Goal(7, 1, listOf(v))

    private fun standing(
        progress: Long? = 2,
        state: GoalState = GoalState.OnTrack,
        asOf: LocalDate = today,
        base: Long? = 0,
        windowFrom: LocalDate? = monday,
        versionId: Long? = 70,
        to: LocalDate = sunday,
    ) = GoalStanding(7, asOf, versionId, PeriodRange(monday, to), progress, state, null, 4, null, 0, 0, windowFrom, base)

    private fun ticks(vararg days: Pair<LocalDate, Int>) =
        days.associate { (date, value) -> TickKey(1, date) to Tick(1, date, value) }

    // --- The total (decision 3) ---

    @Test fun `the total follows an offline tick and untick on top of base`() {
        val synced = ticks(monday to 1, monday.plusDays(1) to 1)
        val s = standing(progress = 2, base = 0)
        assertEquals(2L, goalRingModel(yesNo, goal(), s, synced, today)?.total)
        val ticked = synced + ticks(today to 1)
        val m = goalRingModel(yesNo, goal(), s, ticked, today)!!
        assertEquals(3L, m.total)
        assertTrue(m.differsFromServer)
        assertEquals(3L, m.shownStanding.progress)
        assertEquals(1L, goalRingModel(yesNo, goal(), s, ticks(monday to 1), today)?.total)
    }

    @Test fun `a counter tap adds its value`() {
        val s = standing(progress = 7, base = 4)
        assertEquals(7L, goalRingModel(counter, goal(), s, ticks(monday to 3), today)?.total)
        assertEquals(8L, goalRingModel(counter, goal(), s, ticks(monday to 3, today to 1), today)?.total)
    }

    @Test fun `without a snapshot the server's progress as last read`() {
        val s = standing(progress = 4, base = null, windowFrom = null)
        assertEquals(4L, goalRingModel(yesNo, goal(), s, ticks(today to 1), today)?.total)
    }

    @Test fun `a live average from the phone's entries`() {
        val v = version(value = 10_000, aggregate = Aggregate.Average)
        val s = standing(progress = 10_000, base = null)
        val m = goalRingModel(km, goal(v), s, ticks(monday to 10_000, today to 12_000), today)!!
        assertEquals(11_000L, m.total)
        assertEquals(RingKind.Dial, m.kind)
        assertNull(goalRingModel(km, goal(v), s.copy(progress = null), emptyMap(), today)?.total)
    }

    @Test fun `a Choice counts only the goal's options`() {
        val v = version(value = 3, options = listOf(3))
        val s = standing(progress = 0, base = 0)
        assertEquals(1L, goalRingModel(choice, goal(v), s, ticks(monday to 3, today to 1), today)?.total)
    }

    // --- Needed today (row 4) ---

    @Test fun `Needed today goes once today has its entry`() {
        val s = standing(state = GoalState.NeededToday)
        assertTrue(goalRingModel(yesNo, goal(), s, emptyMap(), today)!!.neededToday)
        assertFalse(goalRingModel(yesNo, goal(), s, ticks(today to 1), today)!!.neededToday)
        // Any Choice option chosen today is today's entry, as the server's "met when certain".
        val v = version(value = 3, options = listOf(3))
        assertTrue(goalRingModel(choice, goal(v), s, emptyMap(), today)!!.neededToday)
        assertFalse(goalRingModel(choice, goal(v), s, ticks(today to 1), today)!!.neededToday)
        assertFalse(goalRingModel(choice, goal(v), s, ticks(today to 3), today)!!.neededToday)
        // Any entry on a Number, 0 included.
        val n = version(value = 10_000, aggregate = Aggregate.Sum)
        assertFalse(goalRingModel(km, goal(n), s, ticks(today to 0), today)!!.neededToday)
    }

    @Test fun `Needed today is hidden when the stats were read yesterday, the ring stays`() {
        val m = goalRingModel(yesNo, goal(), standing(state = GoalState.NeededToday, asOf = today.minusDays(1)), emptyMap(), today)
        assertNotNull(m)
        assertFalse(m!!.neededToday)
    }

    // --- No ring ---

    @Test fun `no ring once the stored period has ended, or for another version, or unreadable`() {
        assertNull(goalRingModel(yesNo, goal(), standing(to = today.minusDays(1)), emptyMap(), today))
        assertNull(goalRingModel(yesNo, goal(), standing(versionId = 99), emptyMap(), today))
        assertNull(goalRingModel(yesNo, goal(), null, emptyMap(), today))
        assertNull(goalRingModel(yesNo, null, standing(), emptyMap(), today))
        val fixedWeek = version(period = GoalPeriod(PeriodType.Fixed, PeriodUnit.Week, 1))
        assertNull(goalRingModel(yesNo, goal(fixedWeek), standing(), emptyMap(), today))
        assertTrue(goalNeedsUpdate(yesNo, goal(fixedWeek), today))
        assertFalse(goalNeedsUpdate(yesNo, goal(), today))
        assertFalse(goalNeedsUpdate(yesNo, null, today))
    }

    // --- Kind and lap ---

    @Test fun `the kind of ring for each type`() {
        assertEquals(RingKind.Count, goalRingModel(yesNo, goal(), standing(), emptyMap(), today)?.kind)
        assertEquals(RingKind.Count, goalRingModel(counter, goal(version(value = 30)), standing(), emptyMap(), today)?.kind)
        assertEquals(RingKind.Proportional, goalRingModel(counter, goal(version(value = 31)), standing(), emptyMap(), today)?.kind)
        assertEquals(
            RingKind.Proportional,
            goalRingModel(km, goal(version(value = 10_000, aggregate = Aggregate.Sum)), standing(), emptyMap(), today)?.kind,
        )
        val negatives = km.copy(allowNegative = true)
        assertEquals(
            RingKind.Dial,
            goalRingModel(negatives, goal(version(value = 10_000, aggregate = Aggregate.Sum)), standing(), emptyMap(), today)?.kind,
        )
        // Between's lap is its upper end.
        val between = goalRingModel(counter, goal(version(Comparison.Between, 3, 40)), standing(), emptyMap(), today)!!
        assertEquals(40L, between.lap)
        assertEquals(RingKind.Proportional, between.kind)
    }

    @Test fun `a proportional ring's earlier arc and days`() {
        val v = version(value = 50_000, aggregate = Aggregate.Sum)
        val s = standing(progress = 30_000, base = 20_000, windowFrom = monday)
        val m = goalRingModel(km, goal(v), s, ticks(monday to 4_000, today to 6_000), today)!!
        assertEquals(20_000L, m.earlier)
        assertEquals(listOf(4_000L, 6_000L), m.days)
        assertEquals(30_000L, m.total)
        assertFalse(m.differsFromServer)
    }

    @Test fun `after an offline untick of a met goal the words show the phone's total, no state`() {
        val text = GoalText(FixtureGoalFormat)
        val v = version(value = 4)
        val s = standing(progress = 4, state = GoalState.Met, base = 1)
        val synced = ticks(monday to 1, monday.plusDays(1) to 1, today to 1)
        val met = goalRingModel(yesNo, goal(v), s, synced, today)!!
        assertEquals("", text.goalLineParts(met.shownStanding, met.fields, yesNo, today).progress)
        assertEquals("Met this week", text.goalLineParts(met.shownStanding, met.fields, yesNo, today).state)

        val unticked = goalRingModel(yesNo, goal(v), s, ticks(monday to 1, monday.plusDays(1) to 1), today)!!
        val parts = text.goalLineParts(unticked.shownStanding, unticked.fields, yesNo, today)
        assertEquals("3 of 4 this week", parts.progress)
        assertEquals("", parts.state)
        assertEquals("Goal: at least 4 times per week", text.goalLabel(unticked.shownStanding, unticked.fields, yesNo, today, state = ""))
    }
}
