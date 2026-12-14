package com.martinhammer.tickdroid.ui.today

import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.MAX_DECIMAL_PLACES
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// The ring's geometry in turns (0 at 12 o'clock, clockwise), free of Compose so it is JVM-tested
// (GoalRingGeometryTest). GoalRing turns these into arcs and colours. Solid colour, no gradient
// (13 Dec): the ring depends only on the total and the lap, never on "met" (M7).

/** What colour an arc takes; [GoalRing] maps it to the theme. */
sealed interface ArcPaint {
    /** An empty segment (`surfaceContainerHighest`), or what an "at most" goal has used. */
    data object Empty : ArcPaint

    /** Between's band above its lower end (a level-1 tint). */
    data object Band : ArcPaint

    /** Filled: the track's colour; for "at most", what is still allowed. */
    data object Full : ArcPaint

    /** Over the limit: the text colour (R2's "ink"). */
    data object Ink : ArcPaint

    /** The paler part of the period before the phone's days ("at least", "exactly", "between"). */
    data object Earlier : ArcPaint

    /** "At most": the part used before the phone's days, a shade darker than empty. */
    data object EarlierUsed : ArcPaint
}

/** One arc: from [start] for [sweep] turns. */
data class Arc(val start: Float, val sweep: Float, val paint: ArcPaint)

/** A marker across the ring in `onSurface`: at 12 o'clock ([lower] false) or at between's lower end. */
data class RingTick(val turn: Float, val lower: Boolean)

/** The outer ring's arcs, the inner (overrun) ring's arcs, and the marker ticks. */
data class RingArcs(val outer: List<Arc>, val inner: List<Arc>, val ticks: List<RingTick> = emptyList())

/** The gap between count segments: 0.012 of a turn up to 20 segments, 0.008 above. */
fun countGap(segments: Int): Float = if (segments <= 20) 0.012f else 0.008f

/** The gap between proportional segments. */
const val PROPORTIONAL_GAP = 0.007f

/** Entries under this share of the lap join the next one (row 10d). */
const val MIN_SHARE = 0.01f

/** Between's lower end as a fraction of the lap (0 for the others). */
fun lowerFraction(comparison: Comparison, value: Long, lap: Long): Float =
    if (comparison == Comparison.Between && lap > 0) (value.toFloat() / lap).coerceIn(0f, 1f) else 0f

/** Between's two markers: at 12 o'clock and at its lower end. */
private fun betweenTicks(comparison: Comparison, lo: Float): List<RingTick> =
    if (comparison == Comparison.Between) listOf(RingTick(0f, lower = false), RingTick(lo, lower = true)) else emptyList()

/**
 * Count segments: [lap] segments (gaps per [countGap]). "At least", "exactly" and "between" fill
 * the first `min(total, lap)` in the track colour, between's unfilled ones from its lower end on
 * as the band (with its two ticks); "at most" counts down: the first `min(total, lap)` are used
 * (empty) and the rest in colour. Past the lap (not for at least) one inner segment per time
 * over, the same size, at most [lap]. A lap of 0 (row 10e): one full empty ring, and inner
 * segments splitting the inner circle evenly, one per time over, at most 30.
 */
fun countArcs(lap: Int, total: Long, comparison: Comparison, value: Long): RingArcs {
    if (lap <= 0) {
        val over = min(total, MAX_COUNT_SEGMENTS.toLong()).toInt()
        val inner = if (over <= 0 || comparison == Comparison.AtLeast) emptyList() else evenArcs(over, countGap(over), ArcPaint.Ink)
        return RingArcs(listOf(Arc(0f, 1f, ArcPaint.Empty)), inner)
    }
    val gap = countGap(lap)
    val filled = min(max(total, 0), lap.toLong()).toInt()
    val outer = (0 until lap).map { i ->
        val paint = when {
            comparison == Comparison.AtMost -> if (i < filled) ArcPaint.Empty else ArcPaint.Full
            i < filled -> ArcPaint.Full
            comparison == Comparison.Between && i >= value -> ArcPaint.Band
            else -> ArcPaint.Empty
        }
        Arc(i.toFloat() / lap + gap / 2, 1f / lap - gap, paint)
    }
    val over = if (comparison == Comparison.AtLeast) 0 else min(max(total - lap, 0), lap.toLong()).toInt()
    val inner = (0 until over).map { i -> Arc(i.toFloat() / lap + gap / 2, 1f / lap - gap, ArcPaint.Ink) }
    return RingArcs(outer, inner, betweenTicks(comparison, lowerFraction(comparison, value, lap.toLong())))
}

private fun evenArcs(n: Int, gap: Float, paint: ArcPaint): List<Arc> =
    (0 until n).map { i -> Arc(i.toFloat() / n + gap / 2, 1f / n - gap, paint) }

/**
 * Proportional segments (R6): the [earlier] arc first (the period before the phone's days), then
 * each of the phone's [days] sized `value / lap`, entries under 1% of the lap joined to the next.
 * Filling up ("at least", "exactly", "between"): the earlier arc paler, the days in colour, the
 * rest of the ring empty (between's part above its lower end as the band). Counting down ("at
 * most"): the ring starts in colour; the earlier arc and the days are drawn as used, the colour
 * left from the used end to 12 o'clock. A start tick at 12 o'clock, and between's at its lower
 * end; the part beyond the lap on the inner ring (not for at least). A lap of 0: an empty ring,
 * and a full inner ring once there is any total.
 */
fun proportionalArcs(lap: Long, earlier: Long, days: List<Long>, comparison: Comparison, value: Long): RingArcs {
    val lo = lowerFraction(comparison, value, lap)
    val ticks = buildList {
        add(RingTick(0f, lower = false))
        if (comparison == Comparison.Between) add(RingTick(lo, lower = true))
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

    val countsDown = comparison == Comparison.AtMost
    val outer = mutableListOf<Arc>()
    val inner = mutableListOf<Arc>()
    var at = 0f
    val half = PROPORTIONAL_GAP / 2
    fun place(share: Float, paint: ArcPaint) {
        if (share <= 0f) return
        val end = at + share
        if (at < 1f) {
            val outEnd = min(end, 1f)
            outer += Arc(at + half, max(outEnd - at - PROPORTIONAL_GAP, 0.001f), paint)
        }
        if (end > 1f && comparison != Comparison.AtLeast) {
            val from = max(at, 1f) - 1f
            val to = min(end - 1f, 1f)
            if (to > from) inner += Arc(from + half, max(to - from - PROPORTIONAL_GAP, 0.001f), ArcPaint.Ink)
        }
        at = end
    }
    place(earlier.toFloat() / lap, if (countsDown) ArcPaint.EarlierUsed else ArcPaint.Earlier)
    parts.forEach { share -> place(share, if (countsDown) ArcPaint.Empty else ArcPaint.Full) }
    // The rest of the lap: what's still allowed ("at most"), or what's still to come.
    if (at < 1f) {
        when {
            countsDown -> outer += Arc(at + half, 1f - at - PROPORTIONAL_GAP, ArcPaint.Full)
            comparison == Comparison.Between && lo > at -> {
                outer += Arc(at + half, lo - at - PROPORTIONAL_GAP, ArcPaint.Empty)
                outer += Arc(lo + half, 1f - lo - PROPORTIONAL_GAP, ArcPaint.Band)
            }
            else -> outer += Arc(at + half, 1f - at - PROPORTIONAL_GAP, if (comparison == Comparison.Between) ArcPaint.Band else ArcPaint.Empty)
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
 * The dial (row 6): the goal at 12 o'clock on a scale centred on it. Between from `lo − 1.1w`
 * to `hi + 1.1w` (its zone about 10:30 to 1:30); one value `v` from `v − m` to `v + m`, `m` 10%
 * of `|v|`, or one unit at the track's [places] when `v` is 0. Values in thousandths.
 */
data class DialScale(val min: Long, val max: Long, val zoneFrom: Float, val zoneTo: Float, val comparison: Comparison) {
    fun position(value: Long): Float = if (max == min) 0.5f else ((value - min).toDouble() / (max - min)).toFloat().coerceIn(0f, 1f)

    /** Notches at the zone's ends that aren't the dial's ends. */
    val notches: List<Float> get() = listOf(zoneFrom, zoneTo).distinct().filter { it > 0f && it < 1f }
}

fun dialScale(comparison: Comparison, value: Long, value2: Long?, places: Int): DialScale {
    if (comparison == Comparison.Between && value2 != null) {
        val w = value2 - value
        val min = value - (w * 11) / 10
        val max = value2 + (w * 11) / 10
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
