package com.martinhammer.tickdroid.domain

import java.time.LocalDate

// The phone's own measure of a goal over the days it holds, as the server's §5.3 defines it, so
// the ring can follow entries made on the phone before the server has counted them (decision 3).
// No period arithmetic, no state, no goal streak: the period's days come from the stats. Pure and
// JVM-tested (GoalMeasureTest).

object GoalMeasure {

    /**
     * The measure of [ticks] (one track's rows for the days wanted; rows marked deleted already
     * left out, so "has an entry" is "has a row"): Yes/No days ticked, a Counter's sum, a Number's
     * sum in thousandths, or its average rounded to the track's places half away from zero (null
     * with no entries), and for a Choice the days holding one of the goal's options.
     */
    fun measure(track: Track, version: GoalVersion, ticks: Collection<Tick>): Long? = when (track.type) {
        TrackType.YesNo -> ticks.count { it.value > 0 }.toLong()
        TrackType.Counter -> ticks.sumOf { it.value.toLong() }
        TrackType.Number -> if (version.aggregate == Aggregate.Average) {
            averageMilli(ticks.sumOf { it.value.toLong() }, ticks.size, track.places)
        } else {
            ticks.sumOf { it.value.toLong() }
        }
        TrackType.Choice -> ticks.count { it.value in version.options }.toLong()
        is TrackType.Unknown -> null
    }

    /**
     * Each day's own contribution, oldest first, for the proportional ring: 1 for a counted Yes/No
     * or Choice day, a Counter's or Number's value. Days that add nothing are left out.
     */
    fun segments(track: Track, version: GoalVersion, ticks: Collection<Tick>): List<Pair<LocalDate, Long>> =
        ticks.sortedBy { it.date }.mapNotNull { tick ->
            val part = when (track.type) {
                TrackType.YesNo -> if (tick.value > 0) 1L else 0L
                TrackType.Choice -> if (tick.value in version.options) 1L else 0L
                TrackType.Counter, TrackType.Number -> tick.value.toLong()
                is TrackType.Unknown -> 0L
            }
            if (part == 0L) null else tick.date to part
        }

    /**
     * The average of [count] entries summing to [sumMilli] thousandths, rounded to [places] half
     * away from zero, in thousandths; in whole numbers, so nothing is cut by a float or rounded
     * twice. Null with no entries.
     */
    internal fun averageMilli(sumMilli: Long, count: Int, places: Int): Long? {
        if (count == 0) return null
        var unit = 1L
        repeat(MAX_DECIMAL_PLACES - places.coerceIn(0, MAX_DECIMAL_PLACES)) { unit *= 10 }
        val divisor = count * unit
        var quotient = sumMilli / divisor
        val remainder = sumMilli % divisor
        if (2 * kotlin.math.abs(remainder) >= divisor) quotient += if (sumMilli < 0) -1 else 1
        return quotient * unit
    }
}
