package com.martinhammer.tickdroid.ui.today

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.martinhammer.tickdroid.domain.Aggregate
import com.martinhammer.tickdroid.domain.GoalText
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackColor
import com.martinhammer.tickdroid.domain.TrackPrefs
import com.martinhammer.tickdroid.domain.TrackType
import com.martinhammer.tickdroid.ui.common.GOAL_LABEL
import com.martinhammer.tickdroid.ui.common.TrackBadge
import com.martinhammer.tickdroid.ui.common.goalTargetInlineContent
import com.martinhammer.tickdroid.ui.common.goalTargetText
import com.martinhammer.tickdroid.ui.journal.compactFormatter
import com.martinhammer.tickdroid.ui.journal.numberCellText
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The ring round a goal track's badge on Today (D1, D1a, T4, T5), drawn in the design page's
// 48-unit box mapped to 48dp, centred on the 40dp badge so the row doesn't grow.

private val BadgeSize = 40.dp
private val RingRadius = 22.25.dp // 20.5 to 24
private val RingStroke = 3.5.dp
private val InnerRadius = 17.5.dp
private val InnerStroke = 2.5.dp
// The markers across the ring, in the design's 48-unit box: at 12 o'clock and at between's lower end.
private val StartTickFrom = 16.2.dp
private val StartTickTo = 23.8.dp
private val StartTickWidth = 1.4.dp
private val LowerTickFrom = 16.4.dp
private val LowerTickTo = 23.6.dp
private val LowerTickWidth = 1.3.dp
private val NotchWidth = 1.5.dp
private val DotRadius = 3.2.dp
private val DotOutline = 1.4.dp
private const val FlipMillis = 300

/** The ring's theme colours (§6.2): solid, no gradient. */
private class RingColours(
    val track: Color,
    val empty: Color,
    /** The dial's "short of the zone" only. */
    val grey: Color,
    val ink: Color,
    val band: Color,
    val earlier: Color,
    val earlierUsed: Color,
    val surface: Color,
) {
    fun of(paint: ArcPaint): Color = when (paint) {
        ArcPaint.Empty -> empty
        ArcPaint.Band -> band
        ArcPaint.Full -> track
        ArcPaint.Ink -> ink
        ArcPaint.Earlier -> earlier
        ArcPaint.EarlierUsed -> earlierUsed
    }
}

@Composable
private fun ringColours(prefs: TrackPrefs): RingColours {
    val scheme = MaterialTheme.colorScheme
    val empty = scheme.surfaceContainerHighest
    val track = squareColour(prefs.colorKey, empty.luminance() < 0.5f, scheme.primary)
    return RingColours(
        track = track,
        empty = empty,
        grey = lerp(scheme.outline, scheme.onSurface, 0.55f),
        ink = scheme.onSurface,
        band = lerp(empty, track, 0.30f),
        earlier = lerp(empty, track, 0.45f),
        earlierUsed = lerp(empty, scheme.outline, 0.30f),
        surface = scheme.surface,
    )
}

/**
 * The badge with its ring, a 48dp button showing the goal in a rich tooltip (D1a) while the badge
 * flips like a coin to this period's number. [dismiss] closes the tooltip (the pager moved, the
 * note card or an entry opened).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalBadge(
    track: Track,
    prefs: TrackPrefs,
    model: GoalRingModel,
    today: LocalDate,
    goalText: GoalText,
    dismiss: Boolean,
    onOpenGoal: () -> Unit,
) {
    val tooltipState = rememberTooltipState(isPersistent = true)
    val scope = rememberCoroutineScope()
    LaunchedEffect(dismiss) { if (dismiss) tooltipState.dismiss() }
    // A second tap on the badge closes the tooltip (Martin 13 Dec). Decided when the press begins:
    // the popup dismisses on an outside tap and the badge counts as outside, so that dismissal may
    // run before the badge sees the press, and the click would otherwise show it again.
    val press = remember { BadgePress() }

    val parts = goalText.goalLineParts(model.shownStanding, model.fields, track, today)
    // Row 5: while the phone has entries the server hasn't counted, its total and no state.
    val state = if (model.differsFromServer) "" else parts.state
    val body = listOf(parts.progress, state).filter { it.isNotEmpty() }.joinToString(" · ")
    val label = "${track.name}. " +
        goalText.goalLabel(model.shownStanding, model.fields, track, today, state = if (model.differsFromServer) "" else null)
    val sentence = goalText.goalSentence(model.fields, track)

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = {
            RichTooltip(
                title = {
                    Text(goalTargetText(sentence), inlineContent = goalTargetInlineContent(MaterialTheme.colorScheme.onSurfaceVariant))
                },
                action = {
                    TextButton(
                        onClick = {
                            scope.launch { tooltipState.dismiss() }
                            onOpenGoal()
                        },
                        modifier = Modifier.testTag("goalTooltipOpen"),
                    ) { Text(GOAL_LABEL) }
                },
                modifier = Modifier.testTag("goalTooltip"),
            ) {
                Column {
                    if (body.isNotEmpty()) Text(body)
                    if (parts.streak.isNotEmpty()) Text(parts.streak)
                }
            }
        },
        state = tooltipState,
        onDismissRequest = {
            press.dismissedAt = SystemClock.uptimeMillis()
            tooltipState.dismiss()
        },
        enableUserInput = false,
    ) {
        RingedBadge(
            track = track,
            prefs = prefs,
            model = model,
            // The target state, so the badge turns back as soon as the tooltip starts to close.
            flipped = tooltipState.transition.targetState,
            modifier = Modifier
                .pointerInput(tooltipState) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        press.wasOpen = press.openAtPress(tooltipState.transition.targetState, SystemClock.uptimeMillis())
                    }
                }
                .clickable(
                    onClickLabel = if (tooltipState.transition.targetState) "Hide goal" else "Show goal",
                    role = Role.Button,
                ) {
                    // TalkBack's double tap has no press: then the state as it is decides.
                    val open = press.wasOpen ?: tooltipState.transition.targetState
                    press.wasOpen = null
                    if (open) tooltipState.dismiss() else scope.launch { tooltipState.show() }
                }
                .semantics { contentDescription = label }
                .testTag("goalBadge-${track.localId}"),
        )
    }
}

/**
 * Whether the tooltip was open when a press on the badge began: open then, or dismissed (as an
 * outside tap) by this same press just before the badge saw it. Times are the real uptime, read
 * when each runs, so they compare within one press whatever clock the events carry.
 */
internal class BadgePress {
    var dismissedAt: Long? = null
    var wasOpen: Boolean? = null

    fun openAtPress(open: Boolean, now: Long): Boolean {
        val dismissed = dismissedAt ?: return open
        return open || now - dismissed <= SAME_PRESS_MILLIS
    }

    private companion object {
        /** An outside dismissal this close before the badge's press belongs to the same press. */
        const val SAME_PRESS_MILLIS = 250L
    }
}

/** The 40dp badge with the ring drawn round it (outside its bounds) and the coin flip. */
@Composable
private fun RingedBadge(track: Track, prefs: TrackPrefs, model: GoalRingModel, flipped: Boolean, modifier: Modifier) {
    val colours = ringColours(prefs)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val arcs = remember(model) { ringArcs(model) }
    val scale = remember(model) {
        if (model.kind == RingKind.Dial) dialScale(model.fields.comparison, model.fields.value, model.fields.value2, track.places) else null
    }
    // Compose follows the system animator scale: with Remove animations this swaps at once.
    val rotation by animateFloatAsState(if (flipped) 180f else 0f, tween(FlipMillis), label = "goalFlip")
    val density = LocalDensity.current.density
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(BadgeSize)
            .drawWithContent {
                mirrored(rtl) {
                    if (scale != null) drawDial(model, scale, colours) else drawArcs(arcs?.outer.orEmpty(), RingRadius, RingStroke, colours)
                    arcs?.ticks?.forEach { tick ->
                        if (tick.lower) {
                            drawRadialTick(tick.turn, colours.ink, LowerTickFrom, LowerTickTo, LowerTickWidth)
                        } else {
                            drawRadialTick(tick.turn, colours.ink, StartTickFrom, StartTickTo, StartTickWidth)
                        }
                    }
                }
                drawContent()
                // The overrun ring sits over the badge's rim.
                mirrored(rtl) { drawArcs(arcs?.inner.orEmpty(), InnerRadius, InnerStroke, colours) }
            },
    ) {
        Box(
            Modifier.graphicsLayer {
                rotationY = rotation
                cameraDistance = 12f * density
            },
        ) {
            if (rotation <= 90f) {
                TrackBadge(track, prefs)
            } else {
                // The back of the coin, turned back so it reads.
                Box(Modifier.graphicsLayer { rotationY = 180f }) { FlipFace(track, prefs, model) }
            }
        }
    }
}

private fun ringArcs(model: GoalRingModel): RingArcs? {
    val f = model.fields
    return when (model.kind) {
        RingKind.Count -> countArcs(model.lap.toInt(), model.total ?: 0, f.comparison, f.value)
        RingKind.Proportional -> proportionalArcs(model.lap, model.earlier, model.days, f.comparison, f.value)
        RingKind.Dial -> null
    }
}

/** The flipped badge: this period's number at the track's places, shortened to fit (row 10f). */
@Composable
private fun FlipFace(track: Track, prefs: TrackPrefs, model: GoalRingModel) {
    val locale = LocalConfiguration.current.locales[0]
    val fontScale = LocalDensity.current.fontScale
    val custom = TrackColor.fromKey(prefs.colorKey)
    val container = custom?.container ?: MaterialTheme.colorScheme.primaryContainer
    val onContainer = custom?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer
    val (text, size) = flipText(track, model.total, locale, fontScale)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(BadgeSize)
            .clip(CircleShape)
            .background(container)
            .testTag("goalFlipFace"),
    ) {
        Text(text, color = onContainer, fontSize = size.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/**
 * The flipped badge's text and size (sp): a Number as a Number cell shows it ([numberCellText]
 * fitted to 40dp, "2.1K" last), a count as a whole number, "…" with no entries yet.
 */
internal fun flipText(track: Track, total: Long?, locale: Locale, fontScale: Float): Pair<String, Float> {
    if (total == null) return "…" to 16f
    if (track.type == TrackType.Number) {
        val milli = total.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val cell = numberCellText(milli, track.places, BadgeSize.value, fontScale, locale, compactFormatter(locale))
        return cell.text to cell.sizeSp
    }
    return NumberFormat.getIntegerInstance(locale).format(total) to 16f
}

/** Draws [block] mirrored about the centre in RTL, so the ring runs anticlockwise (as the squares). */
private inline fun DrawScope.mirrored(rtl: Boolean, block: DrawScope.() -> Unit) {
    if (rtl) scale(-1f, 1f, pivot = center) { block() } else block()
}

private fun DrawScope.drawArcs(arcs: List<Arc>, radius: Dp, stroke: Dp, colours: RingColours, cap: StrokeCap = StrokeCap.Butt) {
    val r = radius.toPx()
    arcs.forEach { arc ->
        drawArc(
            color = colours.of(arc.paint),
            startAngle = -90f + arc.start * 360f,
            sweepAngle = arc.sweep * 360f,
            useCenter = false,
            topLeft = Offset(center.x - r, center.y - r),
            size = Size(r * 2, r * 2),
            style = Stroke(width = stroke.toPx(), cap = cap),
        )
    }
}

/** A point on a circle of [radius] at [turn] (0 at 12 o'clock, clockwise). */
private fun DrawScope.pointAt(turn: Float, radius: Float): Offset {
    val angle = (turn * 360f - 90f) * PI.toFloat() / 180f
    return Offset(center.x + radius * cos(angle), center.y + radius * sin(angle))
}

/** A short mark across the ring at [turn], from radius [from] to [to]: a marker or a dial's zone end. */
private fun DrawScope.drawRadialTick(turn: Float, color: Color, from: Dp, to: Dp, width: Dp) {
    drawLine(color, pointAt(turn, from.toPx()), pointAt(turn, to.toPx()), strokeWidth = width.toPx())
}

/** Row 6's dial: the open track, the zone tinted with notches, the dot (and a sum's arc to it). */
private fun DrawScope.drawDial(model: GoalRingModel, scale: DialScale, colours: RingColours) {
    val start = dialTurn(0f)
    drawArcs(listOf(Arc(start, DIAL_SWEEP, ArcPaint.Empty)), RingRadius, RingStroke, colours, StrokeCap.Round)
    if (scale.zoneTo > scale.zoneFrom) {
        val from = dialTurn(scale.zoneFrom)
        drawArcs(listOf(Arc(from, dialTurn(scale.zoneTo) - from, ArcPaint.Band)), RingRadius, RingStroke, colours)
    }
    scale.notches.forEach {
        drawRadialTick(dialTurn(it), colours.ink, RingRadius - RingStroke / 2 - 1.dp, RingRadius + RingStroke / 2 + 1.dp, NotchWidth)
    }
    val total = model.total ?: return
    val position = scale.position(total)
    val f = model.fields
    val colour = when (dialSide(f.comparison, total, f.value, f.value2)) {
        DialSide.Inside -> colours.track
        DialSide.Short -> colours.grey
        DialSide.Over -> colours.ink
    }
    val turn = dialTurn(position)
    if (f.aggregate != Aggregate.Average && turn > start) {
        val r = RingRadius.toPx()
        drawArc(
            color = colour,
            startAngle = -90f + start * 360f,
            sweepAngle = (turn - start) * 360f,
            useCenter = false,
            topLeft = Offset(center.x - r, center.y - r),
            size = Size(r * 2, r * 2),
            style = Stroke(width = RingStroke.toPx(), cap = StrokeCap.Round),
        )
    }
    val at = pointAt(turn, RingRadius.toPx())
    drawCircle(colours.surface, radius = DotRadius.toPx() + DotOutline.toPx(), center = at)
    drawCircle(colour, radius = DotRadius.toPx(), center = at)
}
