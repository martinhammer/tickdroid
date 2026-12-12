package com.martinhammer.tickdroid.ui.today

import com.martinhammer.tickdroid.domain.Comparison
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalRingGeometryTest {

    private val eps = 1e-5f

    @Test fun `count segments split the lap with gaps`() {
        val arcs = countArcs(lap = 5, total = 2, comparison = Comparison.AtLeast, value = 5, met = false)
        assertEquals(5, arcs.outer.size)
        assertEquals(0.006f, arcs.outer[0].start, eps)
        assertEquals(0.2f - 0.012f, arcs.outer[0].sweep, eps)
        assertTrue(arcs.outer[0].paint is ArcPaint.Direction)
        assertTrue(arcs.outer[1].paint is ArcPaint.Direction)
        assertEquals(ArcPaint.Empty, arcs.outer[2].paint)
        assertTrue(arcs.inner.isEmpty())
        // Above 20 segments the gap narrows.
        assertEquals(0.008f, countGap(21), eps)
    }

    @Test fun `a met goal fills in the full colour, at least never overruns`() {
        val arcs = countArcs(lap = 3, total = 5, comparison = Comparison.AtLeast, value = 3, met = true)
        assertTrue(arcs.outer.all { it.paint == ArcPaint.Full })
        assertTrue(arcs.inner.isEmpty())
    }

    @Test fun `over the limit adds one inner segment per time over, at most a lap`() {
        val arcs = countArcs(lap = 3, total = 5, comparison = Comparison.AtMost, value = 3, met = false)
        assertEquals(2, arcs.inner.size)
        assertTrue(arcs.inner.all { it.paint == ArcPaint.Ink })
        assertEquals(3, countArcs(3, 10, Comparison.AtMost, 3, false).inner.size)
    }

    @Test fun `between's unfilled segments from its lower end are the band`() {
        val arcs = countArcs(lap = 5, total = 1, comparison = Comparison.Between, value = 3, met = false)
        assertEquals(listOf(false, false, false, true, true), arcs.outer.map { it.paint == ArcPaint.Band })
    }

    @Test fun `a lap of 0 is an empty ring and an inner circle split per time over`() {
        val none = countArcs(lap = 0, total = 0, comparison = Comparison.AtMost, value = 0, met = false)
        assertEquals(listOf(Arc(0f, 1f, ArcPaint.Empty)), none.outer)
        assertTrue(none.inner.isEmpty())
        val two = countArcs(lap = 0, total = 2, comparison = Comparison.AtMost, value = 0, met = false)
        assertEquals(2, two.inner.size)
        assertEquals(0.5f - 0.012f, two.inner[0].sweep, eps)
        assertEquals(30, countArcs(0, 99, Comparison.Exactly, 0, false).inner.size)
    }

    @Test fun `direction colours`() {
        assertEquals(0.25f, directionT(0.25f, Comparison.AtLeast, 0f), eps)
        assertEquals(0.25f, directionT(0.25f, Comparison.Exactly, 0f), eps)
        assertEquals(0.75f, directionT(0.25f, Comparison.AtMost, 0f), eps)
        // Between with its lower end at 0.5: into colour up to it, then fading by three quarters.
        assertEquals(0.5f, directionT(0.25f, Comparison.Between, 0.5f), eps)
        assertEquals(1f, directionT(0.5f, Comparison.Between, 0.5f), eps)
        assertEquals(0.25f, directionT(1f, Comparison.Between, 0.5f), eps)
    }

    @Test fun `proportional days after the earlier arc, small ones joined`() {
        // Lap 1000: earlier 200, then days of 5 (under 1%, joined into the next), 100 and 300.
        val arcs = proportionalArcs(lap = 1000, earlier = 200, days = listOf(5L, 100L, 300L), comparison = Comparison.AtLeast, value = 1000, met = false)
        val filled = arcs.outer.filter { it.paint !is ArcPaint.Empty }
        assertTrue(filled[0].paint is ArcPaint.Earlier)
        assertEquals(0.2f - PROPORTIONAL_GAP, filled[0].sweep, eps)
        // 5 joins 100: one segment of 0.105.
        assertEquals(3, filled.size)
        assertEquals(0.105f - PROPORTIONAL_GAP, filled[1].sweep, eps)
        assertEquals(0.3f - PROPORTIONAL_GAP, filled[2].sweep, eps)
        assertEquals(listOf(0f), arcs.ticks)
    }

    @Test fun `proportional overrun goes on the inner ring, not for at least`() {
        val over = proportionalArcs(lap = 100, earlier = 0, days = listOf(80, 50), comparison = Comparison.AtMost, value = 100, met = false)
        assertEquals(1, over.inner.size)
        assertEquals(0.3f - PROPORTIONAL_GAP, over.inner[0].sweep, eps)
        val atLeast = proportionalArcs(lap = 100, earlier = 0, days = listOf(80, 50), comparison = Comparison.AtLeast, value = 100, met = true)
        assertTrue(atLeast.inner.isEmpty())
        // Between draws a tick at its lower end.
        assertEquals(listOf(0f, 0.25f), proportionalArcs(200, 0, emptyList(), Comparison.Between, 50, false).ticks)
    }

    @Test fun `the dial's scale for every comparison`() {
        val between = dialScale(Comparison.Between, 70_000, 72_000, 1)
        assertEquals(67_000L, between.min)
        assertEquals(75_000L, between.max)
        assertEquals(0.375f, between.zoneFrom, eps)
        assertEquals(0.625f, between.zoneTo, eps)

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
