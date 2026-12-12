package com.martinhammer.tickdroid.ui.today

import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.MAX_DECIMAL_PLACES
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// The ring's geometry in turns (0 at 12 o'clock, clockwise), free of Compose so it is JVM-tested
// (GoalRingGeometryTest). GoalRing turns these into arcs and colours.

/** What colour an arc takes; [GoalRing] maps it to the theme. */
sealed interface ArcPaint {
    /** An empty segment (`surfaceContainerHighest`). */
    data object Empty : ArcPaint

    /** Between's band from its lower end (a level-1 tint). */
    data object Band : ArcPaint

    /** Filled: `lerp(grey, track colour, t)` (R3's direction). */
    data class Direction(val t: Float) : ArcPaint

    /** A met goal: the full track colour. */
    data object Full : ArcPaint

    /** Over the limit: the text colour (R2's "ink"). */
    data object Ink : ArcPaint

    /** The paler part of the period before the phone's days, of the colour its middle would have. */
    data class Earlier(val t: Float, val met: Boolean) : ArcPaint
}

/** One arc: from [start] for [sweep] turns. */
data class Arc(val start: Float, val sweep: Float, val paint: ArcPaint)

/** The outer ring's arcs, the inner (overrun) ring's arcs, and tick marks (turns) in `onSurface`. */
data class RingArcs(val outer: List<Arc>, val inner: List<Arc>, val ticks: List<Float> = emptyList())

/** The gap between count segments: 0.012 of a turn up to 20 segments, 0.008 above. */
fun countGap(segments: Int): Float = if (segments <= 20) 0.012f else 0.008f

/** The gap between proportional segments. */
const val PROPORTIONAL_GAP = 0.007f

/** Entries under this share of the lap join the next one (row 10d). */
const val MIN_SHARE = 0.01f

/**
 * R3: how far a filled segment whose middle is at fraction [f] of the lap has gone from grey to
 * the track colour. At least and exactly into colour, at most out of it, between into colour by
 * its lower end [lo] (a fraction) and then fading by three quarters.
 */
fun directionT(f: Float, comparison: Comparison, lo: Float): Float = when (comparison) {
    Comparison.AtLeast, Comparison.Exactly -> f
    Comparison.AtMost -> 1f - f
    Comparison.Between -> if (lo <= 0f || f >= lo) {
        if (lo >= 1f) 1f else 1f - 0.75f * (f - lo) / (1f - lo)
    } else {
        f / lo
    }
}.coerceIn(0f, 1f)

/** Between's lower end as a fraction of the lap (0 for the others). */
fun lowerFraction(comparison: Comparison, value: Long, lap: Long): Float =
    if (comparison == Comparison.Between && lap > 0) (value.toFloat() / lap).coerceIn(0f, 1f) else 0f

/**
 * Count segments: [lap] segments (gaps per [countGap]), the first `min(total, lap)` filled by
 * direction (all [ArcPaint.Full] when [met]), between's unfilled ones from its lower end on as
 * the band; past the lap (not for at least) one inner segment per time over, the same size, at
 * most [lap]. A lap of 0 (row 10e): one full empty ring, and inner segments splitting the inner
 * circle evenly, one per time over, at most 30.
 */
fun countArcs(lap: Int, total: Long, comparison: Comparison, value: Long, met: Boolean): RingArcs {
    if (lap <= 0) {
        val over = min(total, MAX_COUNT_SEGMENTS.toLong()).toInt()
        val inner = if (over <= 0 || comparison == Comparison.AtLeast) emptyList() else evenArcs(over, countGap(over), ArcPaint.Ink)
        return RingArcs(listOf(Arc(0f, 1f, ArcPaint.Empty)), inner)
    }
    val gap = countGap(lap)
    val filled = min(max(total, 0), lap.toLong()).toInt()
    val lo = lowerFraction(comparison, value, lap.toLong())
    val outer = (0 until lap).map { i ->
        val paint = when {
            i < filled && met -> ArcPaint.Full
            i < filled -> ArcPaint.Direction(directionT((i + 0.5f) / lap, comparison, lo))
            comparison == Comparison.Between && i >= value -> ArcPaint.Band
            else -> ArcPaint.Empty
        }
        Arc(i.toFloat() / lap + gap / 2, 1f / lap - gap, paint)
    }
    val over = if (comparison == Comparison.AtLeast) 0 else min(max(total - lap, 0), lap.toLong()).toInt()
    val inner = (0 until over).map { i -> Arc(i.toFloat() / lap + gap / 2, 1f / lap - gap, ArcPaint.Ink) }
    return RingArcs(outer, inner)
}

private fun evenArcs(n: Int, gap: Float, paint: ArcPaint): List<Arc> =
    (0 until n).map { i -> Arc(i.toFloat() / n + gap / 2, 1f / n - gap, paint) }

/**
 * Proportional segments (R6): the paler [earlier] arc first (the period before the phone's days),
 * then each of the phone's [days] sized `value / lap`, entries under 1% of the lap joined to the
 * next; the rest of the outer ring empty (between's part from its lower end as the band); a start
 * tick at 12 o'clock and between's at its lower end; the part beyond the lap on the inner ring
 * (not for at least). A lap of 0: an empty ring, and a full inner ring once there is any total.
 */
fun proportionalArcs(lap: Long, earlier: Long, days: List<Long>, comparison: Comparison, value: Long, met: Boolean): RingArcs {
    val lo = lowerFraction(comparison, value, lap)
    val ticks = buildList {
        add(0f)
        if (comparison == Comparison.Between) add(lo)
    }
    if (lap <= 0) {
        val any = earlier + days.sum() > 0 && comparison != Comparison.AtLeast
        return RingArcs(listOf(Arc(0f, 1f, ArcPaint.Empty)), if (any) listOf(Arc(0f, 1f, ArcPaint.Ink)) else emptyList(), ticks)
    }
    // Join entries too small to see into the next one; a small last one stays as it is.
    val parts = mutableListOf<Float>()
    var carry = 0f
    days.forEach { day ->
        val share = day.toFloat() / lap + carry
        if (share < MIN_SHARE) carry = share else {
            parts += share
            carry = 0f
        }
    }
    if (carry > 0f) parts += carry

    val outer = mutableListOf<Arc>()
    val inner = mutableListOf<Arc>()
    var at = 0f
    val half = PROPORTIONAL_GAP / 2
    fun place(share: Float, paint: (mid: Float) -> ArcPaint) {
        if (share <= 0f) return
        val end = at + share
        if (at < 1f) {
            val outEnd = min(end, 1f)
            val mid = (at + outEnd) / 2
            outer += Arc(at + half, max(outEnd - at - PROPORTIONAL_GAP, 0.001f), paint(mid))
        }
        if (end > 1f && comparison != Comparison.AtLeast) {
            val from = max(at, 1f) - 1f
            val to = min(end - 1f, 1f)
            if (to > from) inner += Arc(from + half, max(to - from - PROPORTIONAL_GAP, 0.001f), ArcPaint.Ink)
        }
        at = end
    }
    val earlierShare = earlier.toFloat() / lap
    place(earlierShare) { mid -> ArcPaint.Earlier(directionT(mid, comparison, lo), met) }
    parts.forEach { share -> place(share) { mid -> if (met) ArcPaint.Full else ArcPaint.Direction(directionT(mid, comparison, lo)) } }
    // The rest of the lap.
    if (at < 1f) {
        if (comparison == Comparison.Between && lo > at) {
            outer += Arc(at + half, lo - at - PROPORTIONAL_GAP, ArcPaint.Empty)
            outer += Arc(lo + half, 1f - lo - PROPORTIONAL_GAP, ArcPaint.Band)
        } else {
            outer += Arc(at + half, 1f - at - PROPORTIONAL_GAP, if (comparison == Comparison.Between) ArcPaint.Band else ArcPaint.Empty)
        }
    }
    return RingArcs(outer.filter { it.sweep > 0f }, inner, ticks)
}

/** The dial's 0.8 turn, open at the bottom: positions 0 to 1 map to −0.4 to +0.4 turns. */
const val DIAL_SWEEP = 0.8f

/** A position (0 to 1) on the dial as a turn from 12 o'clock (negative is anticlockwise). */
fun dialTurn(position: Float): Float = -DIAL_SWEEP / 2 + DIAL_SWEEP * position.coerceIn(0f, 1f)

/** Where the dot sits against the goal's zone. */
enum class DialSide { Short, Inside, Over }

/**
 * The dial (row 6): the goal at 12 o'clock on a scale centred on it. Between from `lo − 1.5w` to
 * `hi + 1.5w`; one value `v` from `v − m` to `v + m`, `m` 10% of `|v|`, or one unit at the
 * track's [places] when `v` is 0. Values in thousandths.
 */
data class DialScale(val min: Long, val max: Long, val zoneFrom: Float, val zoneTo: Float, val comparison: Comparison) {
    fun position(value: Long): Float = if (max == min) 0.5f else ((value - min).toDouble() / (max - min)).toFloat().coerceIn(0f, 1f)

    /** Notches at the zone's ends that aren't the dial's ends. */
    val notches: List<Float> get() = listOf(zoneFrom, zoneTo).distinct().filter { it > 0f && it < 1f }
}

fun dialScale(comparison: Comparison, value: Long, value2: Long?, places: Int): DialScale {
    if (comparison == Comparison.Between && value2 != null) {
        val w = value2 - value
        val min = value - (w * 3) / 2
        val max = value2 + (w * 3) / 2
        val scale = DialScale(min, max, 0f, 0f, comparison)
        return scale.copy(zoneFrom = scale.position(value), zoneTo = scale.position(value2))
    }
    var unit = 1L
    repeat(MAX_DECIMAL_PLACES - places.coerceIn(0, MAX_DECIMAL_PLACES)) { unit *= 10 }
    val m = if (value == 0L) unit else max(abs(value) / 10, 1)
    return when (comparison) {
        Comparison.AtLeast -> DialScale(value - m, value + m, 0.5f, 1f, comparison)
        Comparison.AtMost -> DialScale(value - m, value + m, 0f, 0.5f, comparison)
        else -> DialScale(value - m, value + m, 0.5f, 0.5f, comparison)
    }
}

/** Which side of the zone [total] is on (the dot's colour). */
fun dialSide(comparison: Comparison, total: Long, value: Long, value2: Long?): DialSide = when (comparison) {
    Comparison.AtLeast -> if (total >= value) DialSide.Inside else DialSide.Short
    Comparison.AtMost -> if (total <= value) DialSide.Inside else DialSide.Over
    Comparison.Exactly -> when {
        total == value -> DialSide.Inside
        total < value -> DialSide.Short
        else -> DialSide.Over
    }
    Comparison.Between -> when {
        total < value -> DialSide.Short
        total > (value2 ?: value) -> DialSide.Over
        else -> DialSide.Inside
    }
}
