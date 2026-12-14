package com.martinhammer.tickdroid.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class GoalMeasureTest {

    private val day = LocalDate.of(2026, 12, 1)
    private fun ticks(vararg values: Int) = values.mapIndexed { i, v -> Tick(1, day.plusDays(i.toLong()), v) }

    private fun track(type: TrackType, places: Int? = null) = Track(1, 10, "T", type, 0, false, decimalPlaces = places)
    private fun version(aggregate: Aggregate? = null, options: List<Int> = emptyList()) = GoalVersion(
        41, Comparison.AtLeast, 3, null, aggregate, GoalPeriod(PeriodType.Calendar, PeriodUnit.Week, 1),
        options, day, null,
    )

    @Test fun `yes-no counts ticked days`() {
        assertEquals(2L, GoalMeasure.measure(track(TrackType.YesNo), version(), ticks(1, 0, 1)))
    }

    @Test fun `a counter sums its values`() {
        assertEquals(9L, GoalMeasure.measure(track(TrackType.Counter), version(), ticks(2, 3, 4)))
    }

    @Test fun `a Number sum is in thousandths and passes 32 bits`() {
        val big = ticks(Int.MAX_VALUE, Int.MAX_VALUE, -1500)
        assertEquals(2L * Int.MAX_VALUE - 1500, GoalMeasure.measure(track(TrackType.Number, 1), version(Aggregate.Sum), big))
    }

    @Test fun `a Number average is rounded to the track's places half away from zero, null with no entries`() {
        val avg = version(Aggregate.Average)
        // 70.0, 70.1 → 70.05 → 70.1 at 1 place
        assertEquals(70_100L, GoalMeasure.measure(track(TrackType.Number, 1), avg, ticks(70_000, 70_100)))
        // −1.0, −1.1 → −1.05 → −1.1 (away from zero)
        assertEquals(-1_100L, GoalMeasure.measure(track(TrackType.Number, 1), avg, ticks(-1_000, -1_100)))
        // 0 is an entry: 0 and 3 → 1.5 → 2 at 0 places
        assertEquals(2_000L, GoalMeasure.measure(track(TrackType.Number, 0), avg, ticks(0, 3_000)))
        assertEquals(1_667L, GoalMeasure.measure(track(TrackType.Number, 3), avg, ticks(1_000, 2_000, 2_000)))
        assertNull(GoalMeasure.measure(track(TrackType.Number, 1), avg, emptyList()))
    }

    @Test fun `a Choice counts days holding one of the goal's options`() {
        assertEquals(2L, GoalMeasure.measure(track(TrackType.Choice), version(options = listOf(1, 2)), ticks(1, 3, 2)))
    }

    @Test fun `segments are each day's contribution oldest first, empty days left out`() {
        val unordered = listOf(Tick(1, day.plusDays(2), 4), Tick(1, day, 2), Tick(1, day.plusDays(1), 0))
        assertEquals(
            listOf(day to 2L, day.plusDays(2) to 4L),
            GoalMeasure.segments(track(TrackType.Counter), version(), unordered),
        )
        assertEquals(
            listOf(day.plusDays(1) to 1L),
            GoalMeasure.segments(track(TrackType.Choice), version(options = listOf(2)), ticks(1, 2, 3)),
        )
    }
}
