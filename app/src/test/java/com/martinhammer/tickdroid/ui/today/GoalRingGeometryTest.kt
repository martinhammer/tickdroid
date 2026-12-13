package com.martinhammer.tickdroid.ui.today

import com.martinhammer.tickdroid.domain.Comparison
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalRingGeometryTest {

    private val eps = 1e-5f

    private fun RingArcs.paints() = outer.map { it.paint }

    @Test fun `count segments split the lap with gaps, filled in the track colour`() {
        val arcs = countArcs(lap = 5, total = 2, comparison = Comparison.AtLeast, value = 5)
        assertEquals(5, arcs.outer.size)
        assertEquals(0.006f, arcs.outer[0].start, eps)
        assertEquals(0.2f - 0.012f, arcs.outer[0].sweep, eps)
        assertEquals(listOf(ArcPaint.Full, ArcPaint.Full, ArcPaint.Empty, ArcPaint.Empty, ArcPaint.Empty), arcs.paints())
        assertTrue(arcs.inner.isEmpty())
        assertTrue(arcs.ticks.isEmpty())
        // Above 20 segments the gap narrows.
        assertEquals(0.008f, countGap(21), eps)
    }

    @Test fun `at least and exactly are full once the total reaches the goal, at least never overruns`() {
        val atLeast = countArcs(lap = 3, total = 5, comparison = Comparison.AtLeast, value = 3)
        assertTrue(atLeast.outer.all { it.paint == ArcPaint.Full })
        assertTrue(atLeast.inner.isEmpty())
        assertTrue(countArcs(3, 3, Comparison.Exactly, 3).outer.all { it.paint == ArcPaint.Full })
    }

    @Test fun `at most counts down from full`() {
        val start = countArcs(lap = 4, total = 0, comparison = Comparison.AtMost, value = 4)
        assertTrue(start.outer.all { it.paint == ArcPaint.Full })
        val used = countArcs(lap = 4, total = 1, comparison = Comparison.AtMost, value = 4)
        assertEquals(listOf(ArcPaint.Empty, ArcPaint.Full, ArcPaint.Full, ArcPaint.Full), used.paints())
        val atLimit = countArcs(lap = 4, total = 4, comparison = Comparison.AtMost, value = 4)
        assertTrue(atLimit.outer.all { it.paint == ArcPaint.Empty })
        assertTrue(atLimit.inner.isEmpty())
    }

    @Test fun `over the limit - an empty outer ring for at most, a full one for between, inner segments per time over`() {
        val atMost = countArcs(lap = 3, total = 5, comparison = Comparison.AtMost, value = 3)
        assertTrue(atMost.outer.all { it.paint == ArcPaint.Empty })
        assertEquals(2, atMost.inner.size)
        assertTrue(atMost.inner.all { it.paint == ArcPaint.Ink })
        assertEquals(3, countArcs(3, 10, Comparison.AtMost, 3).inner.size)
        val between = countArcs(lap = 4, total = 5, comparison = Comparison.Between, value = 2)
        assertTrue(between.outer.all { it.paint == ArcPaint.Full })
        assertEquals(1, between.inner.size)
    }

    @Test fun `between fills up, its band above the lower number, with its two ticks`() {
        val arcs = countArcs(lap = 5, total = 1, comparison = Comparison.Between, value = 3)
        assertEquals(
            listOf(ArcPaint.Full, ArcPaint.Empty, ArcPaint.Empty, ArcPaint.Band, ArcPaint.Band),
            arcs.paints(),
        )
        assertEquals(listOf(RingTick(0f, lower = false), RingTick(0.6f, lower = true)), arcs.ticks)
    }

    @Test fun `a lap of 0 is an empty ring and an inner circle split per time over`() {
        val none = countArcs(lap = 0, total = 0, comparison = Comparison.AtMost, value = 0)
        assertEquals(listOf(Arc(0f, 1f, ArcPaint.Empty)), none.outer)
        assertTrue(none.inner.isEmpty())
        val two = countArcs(lap = 0, total = 2, comparison = Comparison.AtMost, value = 0)
        assertEquals(2, two.inner.size)
        assertEquals(0.5f - 0.012f, two.inner[0].sweep, eps)
        assertEquals(30, countArcs(0, 99, Comparison.Exactly, 0).inner.size)
    }

    @Test fun `proportional days after the paler earlier arc, small ones joined`() {
        // Lap 1000: earlier 200, then days of 5 (under 1%, joined into the next), 100 and 300.
        val arcs = proportionalArcs(lap = 1000, earlier = 200, days = listOf(5L, 100L, 300L), comparison = Comparison.AtLeast, value = 1000)
        assertEquals(listOf(ArcPaint.Earlier, ArcPaint.Full, ArcPaint.Full, ArcPaint.Empty), arcs.paints())
        assertEquals(0.2f - PROPORTIONAL_GAP, arcs.outer[0].sweep, eps)
        // 5 joins 100: one segment of 0.105.
        assertEquals(0.105f - PROPORTIONAL_GAP, arcs.outer[1].sweep, eps)
        assertEquals(0.3f - PROPORTIONAL_GAP, arcs.outer[2].sweep, eps)
        assertEquals(listOf(RingTick(0f, lower = false)), arcs.ticks)
    }

    @Test fun `proportional at most counts down - the earlier arc and the days drawn as used, the rest in colour`() {
        val arcs = proportionalArcs(lap = 1000, earlier = 200, days = listOf(100L, 300L), comparison = Comparison.AtMost, value = 1000)
        assertEquals(listOf(ArcPaint.EarlierUsed, ArcPaint.Empty, ArcPaint.Empty, ArcPaint.Full), arcs.paints())
        // The colour left runs from the used end to 12 o'clock.
        assertEquals(0.6f + PROPORTIONAL_GAP / 2, arcs.outer[3].start, eps)
        assertEquals(0.4f - PROPORTIONAL_GAP, arcs.outer[3].sweep, eps)
        // Nothing used yet: full.
        assertEquals(listOf(ArcPaint.Full), proportionalArcs(1000, 0, emptyList(), Comparison.AtMost, 1000).paints())
    }

    @Test fun `proportional overrun goes on the inner ring, not for at least`() {
        val over = proportionalArcs(lap = 100, earlier = 0, days = listOf(80, 50), comparison = Comparison.AtMost, value = 100)
        assertEquals(1, over.inner.size)
        assertEquals(0.3f - PROPORTIONAL_GAP, over.inner[0].sweep, eps)
        assertTrue(over.outer.none { it.paint == ArcPaint.Full })
        val atLeast = proportionalArcs(lap = 100, earlier = 0, days = listOf(80, 50), comparison = Comparison.AtLeast, value = 100)
        assertTrue(atLeast.inner.isEmpty())
        // Between draws a tick at its lower end, and its band above it.
        val between = proportionalArcs(200, 0, emptyList(), Comparison.Between, 50)
        assertEquals(listOf(RingTick(0f, false), RingTick(0.25f, true)), between.ticks)
        assertEquals(listOf(ArcPaint.Empty, ArcPaint.Band), between.paints())
    }

    @Test fun `the dial's scale for every comparison`() {
        val between = dialScale(Comparison.Between, 70_000, 72_000, 1)
        assertEquals(67_800L, between.min)
        assertEquals(74_200L, between.max)
        // The zone spans about 10:30 to 1:30 (−0.125 to +0.125 of a turn).
        assertEquals(-0.125f, dialTurn(between.zoneFrom), 0.002f)
        assertEquals(0.125f, dialTurn(between.zoneTo), 0.002f)

        val atLeast = dialScale(Comparison.AtLeast, 10_000, null, 1)
        assertEquals(9_000L, atLeast.min)
        assertEquals(11_000L, atLeast.max)
        assertEquals(0.5f to 1f, atLeast.zoneFrom to atLeast.zoneTo)
        assertEquals(listOf(0.5f), atLeast.notches)

        val atMost = dialScale(Comparison.AtMost, 10_000, null, 1)
        assertEquals(0f to 0.5f, atMost.zoneFrom to atMost.zoneTo)

        // At 0, one unit at the track's places either side.
        val zero = dialScale(Comparison.Exactly, 0, null, 1)
        assertEquals(-100L, zero.min)
        assertEquals(100L, zero.max)
        assertEquals(listOf(0.5f), zero.notches)

        assertEquals(0.5f, atLeast.position(10_000), eps)
        assertEquals(1f, atLeast.position(50_000), eps)
        assertEquals(-0.4f, dialTurn(0f), eps)
        assertEquals(0.4f, dialTurn(1f), eps)
    }

    @Test fun `the dot's side of the zone`() {
        assertEquals(DialSide.Short, dialSide(Comparison.AtLeast, 9, 10, null))
        assertEquals(DialSide.Inside, dialSide(Comparison.AtLeast, 10, 10, null))
        assertEquals(DialSide.Over, dialSide(Comparison.AtMost, 11, 10, null))
        assertEquals(DialSide.Inside, dialSide(Comparison.Between, 71, 70, 72))
        assertEquals(DialSide.Over, dialSide(Comparison.Between, 73, 70, 72))
        assertEquals(DialSide.Short, dialSide(Comparison.Exactly, 9, 10, null))
    }
}
