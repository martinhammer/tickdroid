package com.martinhammer.tickdroid.domain

import java.math.BigInteger
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// Every word a goal shows: a Kotlin copy of Tickbuddy's `src/goals.ts` at v3.3.0, function for
// function where Tickdroid shows the text, with the web's names. Held to the shared fixture
// `goal-texts.json` (GoalTextFixtureTest on the JVM, GoalTextIcuTest through the phone's ICU).
// Pure: numbers and dates go through a [GoalFormat], the words are English as everywhere in
// Tickdroid. Values are in tick units (days or a Counter value as they are, a Number in
// thousandths), so the web's float differences ("15.1 − 15") are exact subtractions here.
// Progress, states and goal streaks come from the server; only the form's hints work out periods
// ([periodOf]), the web's copy of the server's anchoring, and they never feed the ring or a state.

/** How wide a date part is written: "Mon" / "Monday", "Nov" / "November". */
enum class Width { Short, Long }

/**
 * The parts of a date to write, as the web's `Intl.DateTimeFormat` options: an optional weekday,
 * the day, an optional month and the year. The day is left out only for "December 2026".
 */
data class DateParts(
    val weekday: Width? = null,
    val day: Boolean = true,
    val month: Width? = null,
    val year: Boolean = false,
)

/**
 * Numbers and dates in the phone's language (production: `IcuGoalFormat`), or British English
 * written out by hand (tests: `FixtureGoalFormat`), so the fixture runs on the JVM.
 */
interface GoalFormat {
    /** A Number's thousandths at [places], grouped: "1,204.5". */
    fun number(milli: Long, places: Int): String

    /** A whole number, grouped: "1,204". */
    fun count(n: Long): String

    /** A date with the given [parts], as `Intl` writes it with its first comma removed (as the web's `format`). */
    fun date(day: LocalDate, parts: DateParts): String
}

/** Where the form's sentence has an empty value. */
const val SENTENCE_GAP = "…"

/** The most a Counter goal can ask (`TickService::MAX_VALUE`). */
private const val MAX_COUNTER = 2_147_483_647L

private val SHORT_DATE = DateParts(month = Width.Short, year = true)

class GoalText(private val format: GoalFormat) {

    // --- Dates ---

    /** "30 Nov 2026" */
    fun shortDate(day: LocalDate): String = format.date(day, SHORT_DATE)

    private fun weekdayDate(day: LocalDate) = format.date(day, DateParts(weekday = Width.Long, month = Width.Short, year = true))
    private fun shortWeekdayDate(day: LocalDate) = format.date(day, DateParts(weekday = Width.Short, month = Width.Short, year = true))
    private fun monthYear(day: LocalDate) = format.date(day, DateParts(day = false, month = Width.Long, year = true))

    /** "today", "tomorrow", "Sunday" within the week, else "31 Dec" ("31 Jan 2027" in another year). */
    fun comingDayName(day: LocalDate, today: LocalDate): String {
        if (!day.isAfter(today)) return "today"
        if (day == today.plusDays(1)) return "tomorrow"
        if (!day.isAfter(today.plusDays(6))) return format.date(day, DateParts(weekday = Width.Long, day = false))
        return format.date(day, DateParts(month = Width.Short, year = day.year != today.year))
    }

    private fun byDay(last: LocalDate, today: LocalDate) = "by ${comingDayName(last, today)}"

    /**
     * "Mon 7 to Wed 9 Dec", "Mon 30 Nov to Wed 2 Dec", "Wed 30 Dec 2026 to Fri 1 Jan 2027": a
     * period's first and last day, the year only outside this one.
     */
    fun periodRangeText(from: LocalDate, to: LocalDate, today: LocalDate): String {
        val withYear = from.year != to.year || to.year != today.year
        val sameMonth = from.year == to.year && from.month == to.month
        val start = DateParts(weekday = Width.Short, month = if (sameMonth) null else Width.Short, year = from.year != to.year)
        val end = DateParts(weekday = Width.Short, month = Width.Short, year = withYear)
        return "${format.date(from, start)} to ${format.date(to, end)}"
    }

    // --- Periods in words ---

    /** "day", "week", "month"; plural "days", … */
    fun periodWord(unit: PeriodUnit, plural: Boolean): String = if (plural) "${unit.wire}s" else unit.wire

    /** "per day", "per week", "per 2 weeks". */
    fun perPeriod(period: GoalPeriod): String =
        if (period.count == 1) "per ${period.unit.wire}" else "per ${period.count} ${period.unit.wire}s"

    /** The open period: "today", "this week", "these 3 days", "these 2 weeks". */
    fun periodSpan(period: GoalPeriod): String {
        if (period.count > 1) return "these ${period.count} ${period.unit.wire}s"
        return if (period.unit == PeriodUnit.Day) "today" else "this ${period.unit.wire}"
    }

    /** "these 3 days, ending Wednesday" for counts of 2 or more with the period's dates; [periodSpan] otherwise. */
    private fun endingSpan(period: GoalPeriod, standing: GoalStanding, today: LocalDate): String {
        val span = periodSpan(period)
        val range = standing.period
        if (period.count < 2 || range == null) return span
        return "$span, ending ${comingDayName(range.to, today)}"
    }

    /** "3-week goal streak", "1-week goal break"; "6-week goal streak" for 3 periods of 2 weeks. Empty without one. */
    fun goalStreakText(run: GoalRun?, period: GoalPeriod): String {
        if (run == null) return ""
        return "${run.length * period.count}-${period.unit.wire} goal ${if (run.isStreak) "streak" else "break"}"
    }

    // --- The sentence ---

    private fun isCount(track: Track) = track.type == TrackType.YesNo || track.type == TrackType.Choice

    /** A goal value as shown: a Number at the track's places, anything else as a whole number. */
    fun goalValueText(value: Long, track: Track): String =
        if (track.type == TrackType.Number) format.number(value, track.places) else format.count(value)

    private fun optionsText(places: List<Int>, track: Track): String {
        if (places.size >= 4) return "one of ${places.size} options"
        val labels = places.map { "\"${track.optionLabel(it) ?: format.count(it.toLong())}\"" }
        if (labels.size <= 1) return labels.joinToString("")
        return "${labels.dropLast(1).joinToString(", ")} or ${labels.last()}"
    }

    /** A value in the sentence: as shown, and its number when it is one. */
    private data class SentenceValue(val text: String, val number: Long?)

    /**
     * The goal in one sentence: "At least 3 times per week", "At most 15 per week", "At least
     * 100 km in total per month", "Between 70.0 and 72.0 kg on average per week", "0 times "Bad"
     * per week". A Choice option's label is the track's current one.
     */
    fun goalSentence(fields: GoalFields, track: Track): String {
        fun shown(value: Long) = SentenceValue(goalValueText(value, track), value)
        return sentenceOf(
            comparison = fields.comparison,
            value = shown(fields.value),
            value2 = fields.value2?.let(::shown),
            aggregate = fields.aggregate,
            oneDay = fields.period.unit == PeriodUnit.Day && fields.period.count == 1,
            per = perPeriod(fields.period),
            options = fields.options,
            track = track,
        )
    }

    private fun sentenceOf(
        comparison: Comparison,
        value: SentenceValue,
        value2: SentenceValue?,
        aggregate: Aggregate?,
        oneDay: Boolean,
        per: String,
        options: List<Int>?,
        track: Track,
    ): String {
        val amount = when {
            comparison == Comparison.Between && value2 != null -> "Between ${value.text} and ${value2.text}"
            // 0 drops the comparison: "at most 0 times" reads as "0 times"
            value.number == 0L && comparison != Comparison.AtLeast -> value.text
            else -> "${comparisonWord(comparison)} ${value.text}"
        }
        val parts = mutableListOf(amount)
        if (isCount(track)) {
            parts += if (comparison != Comparison.Between && value.number == 1L) "time" else "times"
            if (track.type == TrackType.Choice && !options.isNullOrEmpty()) parts += optionsText(options, track)
        } else if (track.type == TrackType.Number) {
            if (!track.unit.isNullOrEmpty()) parts += track.unit
            if (!oneDay && aggregate != null) parts += if (aggregate == Aggregate.Sum) "in total" else "on average"
        }
        parts += per
        return parts.joinToString(" ")
    }

    fun comparisonWord(comparison: Comparison): String = when (comparison) {
        Comparison.AtLeast -> "At least"
        Comparison.AtMost -> "At most"
        Comparison.Exactly -> "Exactly"
        Comparison.Between -> "Between"
    }

    // --- How it stands (Today) ---

    private fun lowerEnd(fields: GoalFields): Long? = if (fields.comparison == Comparison.AtMost) null else fields.value

    private fun upperEnd(fields: GoalFields): Long? = when (fields.comparison) {
        Comparison.Between -> fields.value2
        Comparison.AtLeast -> null
        else -> fields.value
    }

    private fun amountText(value: Long, track: Track): String {
        val shown = goalValueText(value, track)
        return if (track.type == TrackType.Number && !track.unit.isNullOrEmpty()) "$shown ${track.unit}" else shown
    }

    /**
     * What's been done so far: "1 of 3 this week", "13 of at most 15 this week", "4 of 10 to 20
     * these 3 months", "18 of 100 km this month", "71.4 kg on average this week". Empty once met,
     * and for an average without entries.
     */
    fun progressText(standing: GoalStanding, fields: GoalFields, track: Track, span: String = periodSpan(fields.period)): String {
        val progress = standing.progress
        if (standing.state == GoalState.Met || progress == null) return ""
        if (track.type == TrackType.Number && fields.aggregate == Aggregate.Average) {
            return "${amountText(progress, track)} on average $span"
        }
        val done = goalValueText(progress, track)
        val value2 = fields.value2
        val target = if (fields.comparison == Comparison.Between && value2 != null) {
            "${goalValueText(fields.value, track)} to ${amountText(value2, track)}"
        } else {
            "${if (fields.comparison == Comparison.AtMost) "at most " else ""}${amountText(fields.value, track)}"
        }
        return "$done of $target $span"
    }

    /**
     * The state in words, with a capital: "2 more by Sunday", "6 to 16 more by 28 Feb", "2 under
     * the limit", "Needed today", "Met this week", "Can't be met this week" ("4 km below target" on
     * a Number goal), "On target", "At the limit", "1 over the limit" ("0.4 kg over the limit"),
     * "No entries yet this week"; a Number goal in progress against the goal (an average, or a
     * total): "On target so far", "1.2 kg under so far", "0.6 kg over so far". Empty for a state
     * this Tickdroid doesn't know.
     */
    fun stateText(
        standing: GoalStanding,
        fields: GoalFields,
        track: Track,
        today: LocalDate,
        span: String = periodSpan(fields.period),
    ): String = when (standing.state) {
        GoalState.OnTrack -> {
            val remaining = standing.remaining ?: 0
            if (!saysBy(standing, fields)) {
                "${amountText(remaining, track)} under the limit"
            } else {
                val progress = standing.progress ?: 0
                val by = byDay(standing.period?.to ?: today, today)
                val value2 = fields.value2
                // Between: what's left to each end, as "4 of 10 to 20" writes the range
                if (fields.comparison == Comparison.Between && value2 != null) {
                    "${goalValueText(remaining, track)} to ${amountText(value2 - progress, track)} more $by"
                } else {
                    "${amountText(remaining, track)} more $by"
                }
            }
        }
        GoalState.NeededToday -> "Needed today"
        GoalState.Met -> "Met $span"
        GoalState.CantBeMet -> {
            // A Number goal can't be met only once its last day has a value: the shortfall is known.
            val lo = lowerEnd(fields)
            val progress = standing.progress
            if (track.type == TrackType.Number && lo != null && progress != null) {
                "${amountText(lo - progress, track)} below target"
            } else {
                "Can't be met $span"
            }
        }
        GoalState.AtLimit -> if (fields.comparison == Comparison.Exactly) "On target" else "At the limit"
        GoalState.OverLimit -> {
            val over = standing.progress?.let { it - (upperEnd(fields) ?: 0) } ?: 0
            "${amountText(over, track)} over the limit"
        }
        GoalState.NoEntries -> "No entries yet $span"
        GoalState.InProgress -> averageHint(standing.progress, fields, track)
        is GoalState.Unknown, null -> ""
    }

    /** A Number goal in progress so far against the goal (an average or a total), at the track's places. */
    private fun averageHint(progress: Long?, fields: GoalFields, track: Track): String {
        if (progress == null) return ""
        val places = if (track.type == TrackType.Number) track.places else 0
        val shown = roundMilliLong(progress, places)
        val lo = lowerEnd(fields)
        val hi = upperEnd(fields)
        if (lo != null && shown < lo) return "${amountText(lo - shown, track)} under so far"
        if (hi != null && shown > hi) return "${amountText(shown - hi, track)} over so far"
        return "On target so far"
    }

    /** Whether the state names the period's last day itself: on track and still below the lower end. */
    private fun saysBy(standing: GoalStanding, fields: GoalFields): Boolean {
        val lo = lowerEnd(fields)
        val progress = standing.progress
        return standing.state == GoalState.OnTrack && lo != null && progress != null && progress < lo
    }

    /** Today's goal line in parts: sentence · progress · state · goal streak, empty parts left out. */
    data class LineParts(
        val sentence: String,
        val progress: String,
        val state: String,
        /** "Needed today" */
        val needed: Boolean,
        val streak: String,
    ) {
        /** The parts joined with " · ", as the web's `goalLineText`. */
        val text: String get() = listOf(sentence, progress, state, streak).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    /**
     * Today's goal line (the web's `goalLineParts`): the period's last day is named once, after
     * the first span, unless the state already says "by Wednesday".
     */
    fun goalLineParts(standing: GoalStanding, fields: GoalFields, track: Track, today: LocalDate): LineParts {
        val plain = periodSpan(fields.period)
        val ending = if (saysBy(standing, fields)) plain else endingSpan(fields.period, standing, today)
        val progress = progressText(standing, fields, track, ending)
        return LineParts(
            sentence = goalSentence(fields, track),
            progress = progress,
            state = stateText(standing, fields, track, today, if (progress.isEmpty()) ending else plain),
            needed = standing.state == GoalState.NeededToday,
            streak = goalStreakText(standing.run, fields.period),
        )
    }

    /** The sentence and the state joined with " · ": "At least 5 times per week · Needed today". */
    fun goalSummary(standing: GoalStanding, fields: GoalFields, track: Track, today: LocalDate): String =
        summaryParts(standing, fields, track, today).joinToString(" · ")

    private fun summaryParts(standing: GoalStanding, fields: GoalFields, track: Track, today: LocalDate): List<String> {
        val state = stateText(standing, fields, track, today, endingSpan(fields.period, standing, today))
        return listOf(goalSentence(fields, track), state).filter { it.isNotEmpty() }
    }

    /**
     * The goal in words for TalkBack, after the track's name (the web's widget `label`): "Goal: at
     * most 15 per week, 2 under the limit". [state] replaces the state's words when given ("" to
     * leave them out, decision 5).
     */
    fun goalLabel(standing: GoalStanding, fields: GoalFields, track: Track, today: LocalDate, state: String? = null): String {
        val parts = if (state == null) {
            summaryParts(standing, fields, track, today)
        } else {
            listOf(goalSentence(fields, track), state).filter { it.isNotEmpty() }
        }
        return "Goal: ${parts.joinToString(", ") { lowerFirst(it) }}"
    }

    // --- The Goal screen ---

    /** "Since 30 Nov 2026 · weeks start Monday": "weeks start …" only on weekly goals with a week start. */
    fun sinceText(since: LocalDate, period: GoalPeriod, firstDay: Int?): String {
        val text = "Since ${shortDate(since)}"
        if (period.unit != PeriodUnit.Week || firstDay == null) return text
        return "$text · weeks start ${weekdayName(firstDay)}"
    }

    /** "This period: Mon 7 to Wed 9 Dec" for counts of 2 or more; empty otherwise. */
    fun thisPeriodText(period: GoalPeriod, current: PeriodRange?, today: LocalDate): String {
        if (period.count < 2 || current == null) return ""
        return "This period: ${periodRangeText(current.from, current.to, today)}"
    }

    /** "Monday" for [firstDay] 0 (Sunday) to 6. */
    fun weekdayName(firstDay: Int): String =
        // 4 Jan 1970 was a Sunday
        format.date(LocalDate.of(1970, 1, 4).plusDays(firstDay.toLong()), DateParts(weekday = Width.Long, day = false))

    /** "5 Oct 2026 to 1 Nov 2026" (the day before [until]); "From 5 Oct 2026" while open. */
    fun versionDatesText(since: LocalDate, until: LocalDate?): String =
        if (until == null) "From ${shortDate(since)}" else "${shortDate(since)} to ${shortDate(until.minusDays(1))}"

    /** "3 of 4 weeks met", "met" or "missed" with one, "not evaluated" with none; "periods" above 1. */
    fun versionResultText(result: GoalVersionResult?, period: GoalPeriod): String {
        val evaluated = result?.periodsEvaluated ?: 0
        val met = result?.periodsMet ?: 0
        if (evaluated == 0) return "not evaluated"
        if (evaluated == 1) return if (met == 1) "met" else "missed"
        return "$met of $evaluated ${periodsWord(period)} met"
    }

    /** "weeks", "days", "months"; "periods" for counts above 1. */
    private fun periodsWord(period: GoalPeriod) = if (period.count > 1) "periods" else periodWord(period.unit, true)

    /** The hint under Start date: where counting really starts. */
    fun startDateHint(date: LocalDate, period: GoalPeriod, today: LocalDate, firstDay: Int): String {
        val first = periodOf(date, period, date, firstDay)
        val several = period.count > 1
        val ticks = "Ticks from then on are included, so past"
        if (period.unit == PeriodUnit.Day && several) {
            val blocks = "The goal is evaluated in blocks of ${period.count} days, starting ${shortWeekdayDate(date)}."
            return if (date == today) blocks else "$blocks $ticks days get results and a goal streak."
        }
        if (date == today) {
            return when (period.unit) {
                PeriodUnit.Day -> "The goal is evaluated from today."
                PeriodUnit.Week -> if (several) {
                    "The goal is evaluated from these ${period.count} weeks, starting ${weekdayDate(first.from)}."
                } else {
                    "The goal is evaluated from this week, ${weekdayDate(first.from)}."
                }
                PeriodUnit.Month -> if (several) {
                    "The goal is evaluated from these ${period.count} months, starting ${shortDate(first.from)}."
                } else {
                    "The goal is evaluated from this month, ${shortDate(first.from)}."
                }
            }
        }
        return when (period.unit) {
            PeriodUnit.Day -> "The goal is evaluated from this day. $ticks days get results and a goal streak."
            PeriodUnit.Week -> if (several) {
                "The goal is evaluated from the ${period.count} weeks starting ${weekdayDate(first.from)}. $ticks periods get results and a goal streak."
            } else {
                "The goal is evaluated from the week this date falls in, ${weekdayDate(first.from)}. $ticks weeks get results and a goal streak."
            }
            PeriodUnit.Month -> if (several) {
                "The goal is evaluated from the ${period.count} months starting ${shortDate(first.from)}. $ticks periods get results and a goal streak."
            } else {
                "The goal is evaluated from the month this date falls in, ${shortDate(first.from)}. $ticks months get results and a goal streak."
            }
        }
    }

    /** "New goal from this week", "… this month", "… these 2 weeks"; "… today" on every day period. */
    fun newGoalOptionLabel(period: GoalPeriod): String =
        "New goal from ${if (period.unit == PeriodUnit.Day) "today" else periodSpan(period)}"

    /** "The week from 30 Nov 2026", "December 2026", "Today", "The 3 days from …". */
    private fun periodName(period: GoalPeriod, from: LocalDate, today: LocalDate): String = when (period.unit) {
        PeriodUnit.Day -> when {
            period.count > 1 -> "The ${period.count} days from ${shortDate(from)}"
            from == today -> "Today"
            else -> shortDate(from)
        }
        PeriodUnit.Week ->
            if (period.count == 1) "The week from ${shortDate(from)}" else "The ${period.count} weeks from ${shortDate(from)}"
        PeriodUnit.Month ->
            if (period.count == 1) monthYear(from) else "The ${period.count} months from ${monthYear(from)}"
    }

    /**
     * The line under "New goal from this period": which results stay, which period is cut short,
     * which is the new goal's first.
     */
    fun newGoalOptionText(oldPeriod: GoalPeriod, oldSince: LocalDate, next: GoalPeriod, today: LocalDate, firstDay: Int): String {
        val old = periodOf(today, oldPeriod, oldSince, firstDay)
        val new = periodOf(today, next, today, firstDay)
        val lastKept = old.from.minusDays(1)
        val kept = if (oldPeriod.unit == PeriodUnit.Month) {
            "Months up to ${monthYear(lastKept)}"
        } else {
            "${capitalise(periodWord(oldPeriod.unit, true))} up to ${shortDate(lastKept)}"
        }
        val keep = "$kept keep their results."
        val continues = samePeriod(oldPeriod, next) && old.from == new.from
        if (continues && next.unit != PeriodUnit.Day) {
            val span = capitalise(periodSpan(next))
            return "$keep $span, from ${shortDate(new.from)}, ${if (next.count > 1) "are" else "is"} evaluated with the new goal."
        }
        // The old period holding today is cut short, unless it starts today
        val parts = mutableListOf(keep)
        if (!continues && old.from.isBefore(today)) {
            parts += "${periodName(oldPeriod, old.from, today)} ${if (oldPeriod.count > 1) "aren't" else "isn't"} evaluated."
        }
        val from = if (next.unit == PeriodUnit.Month) ", from ${shortDate(new.from)}" else ""
        parts += "${periodName(next, new.from, today)} ${if (next.count > 1) "are" else "is"} evaluated with the new goal$from."
        if (!samePeriod(oldPeriod, next)) parts += "The goal streak is reset, as the period changes."
        return parts.joinToString(" ")
    }

    /**
     * Figure H's End goal text: "This ends the goal today. Earlier weeks keep their results; this
     * week isn't evaluated. You can set a new goal at any time."
     */
    fun endGoalText(period: GoalPeriod): String {
        val verb = if (period.count > 1) "aren't" else "isn't"
        return "This ends the goal today. Earlier ${periodsWord(period)} keep their results; " +
            "${periodSpan(period)} $verb evaluated. You can set a new goal at any time."
    }

    /** Figure H's Delete goal text ("To keep its results, end it instead." is its own line). */
    fun deleteGoalText(period: GoalPeriod): String =
        "This deletes the goal and its results, ${periodsWord(period)} met and goal streaks, from Tickbuddy and from " +
            "every device that syncs with it. Your ticks and notes are kept. It can't be undone."

    /** D8e's Delete earlier goal text. */
    fun deleteVersionText(since: LocalDate, until: LocalDate?, period: GoalPeriod): String =
        "This deletes this earlier goal and its results, ${versionDatesText(since, until)}, from Tickbuddy and from " +
            "every device that syncs with it. Those ${periodsWord(period)} will have no goal. Your ticks and notes are kept. " +
            "It can't be undone."

    // --- The form ---

    /**
     * The form's sentence, as typed: out-of-range values as they are ("At least 8 times per week"),
     * a gap for an empty one ("At least … times per week"), text that isn't a number as typed.
     */
    fun draftSentence(draft: GoalDraft, track: Track): String {
        fun typed(text: String): SentenceValue {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return SentenceValue(SENTENCE_GAP, null)
            val number: Long? = if (track.type == TrackType.Number) {
                (parseTyped(trimmed, track.places, allowNegative = true) as? Typed.Value)?.milli?.toLong()
            } else {
                trimmed.takeIf { it.all(Char::isAsciiDigit) }?.toLongOrNull()
            }
            return if (number != null) SentenceValue(goalValueText(number, track), number) else SentenceValue(trimmed, null)
        }
        val count = draft.count.trim()
        val per = if (count.isNotEmpty() && count.all(Char::isAsciiDigit) && count.toIntOrNull() != null) {
            perPeriod(GoalPeriod.of(draft.unit, count.toInt()))
        } else {
            "per ${count.ifEmpty { SENTENCE_GAP }} ${draft.unit.wire}s"
        }
        return sentenceOf(
            comparison = draft.comparison,
            value = typed(draft.value),
            value2 = if (draft.comparison == Comparison.Between) typed(draft.value2) else null,
            aggregate = if (track.type == TrackType.Number) draft.aggregate else null,
            oneDay = draft.unit == PeriodUnit.Day && count == "1",
            per = per,
            options = if (track.type == TrackType.Choice) draft.options.sorted() else null,
            track = track,
        )
    }

    /** The form's starting values: from [fields] (values as typed, no grouping), else At least, every 1 week, In total. */
    fun draftFrom(fields: GoalFields?, track: Track, editable: (milli: Long, places: Int) -> String): GoalDraft {
        if (fields == null) return GoalDraft()
        fun plain(v: Long) = if (track.type == TrackType.Number) editable(v, track.places) else v.toString()
        return GoalDraft(
            comparison = fields.comparison,
            value = plain(fields.value),
            value2 = fields.value2?.let(::plain) ?: "",
            aggregate = fields.aggregate ?: Aggregate.Sum,
            unit = fields.period.unit,
            count = fields.period.count.toString(),
            options = fields.options,
        )
    }
}

// --- The form's checks (pure, no formatting) ---

/** The form's fields as typed. */
data class GoalDraft(
    val comparison: Comparison = Comparison.AtLeast,
    val value: String = "",
    val value2: String = "",
    val aggregate: Aggregate = Aggregate.Sum,
    val unit: PeriodUnit = PeriodUnit.Week,
    val count: String = "1",
    val options: List<Int> = emptyList(),
)

enum class GoalDraftField { Value, Value2, Count, Options }

/** The goal when every field reads, else a message per wrong field (the first of each). */
data class DraftResult(val fields: GoalFields?, val errors: Map<GoalDraftField, String>)

/**
 * Whether a field the goal needs is still empty: the value, both ends for between, an option on a
 * Choice. Save waits for them; anything else is checked on Save ([readDraft]).
 */
fun draftMissing(draft: GoalDraft, track: Track): Boolean =
    draft.value.isBlank() ||
        (draft.comparison == Comparison.Between && draft.value2.isBlank()) ||
        (track.type == TrackType.Choice && draft.options.isEmpty())

/** The form's period while its Every is valid, for the hints; null otherwise. */
fun draftPeriod(draft: GoalDraft): GoalPeriod? {
    val count = wholeNumber(draft.count) ?: return null
    return if (count in BigInteger.ONE..BigInteger.valueOf(MAX_PERIOD_COUNT.toLong())) GoalPeriod.of(draft.unit, count.toInt()) else null
}

/**
 * The form read and checked as the server checks it (server §6.4), with the server's messages.
 * A Number is read as the Number card reads it ([parseTyped]: one point or comma, rounded to the
 * track's places).
 */
fun readDraft(draft: GoalDraft, track: Track): DraftResult {
    val errors = linkedMapOf<GoalDraftField, String>()
    val count = wholeNumber(draft.count)?.takeIf { it in BigInteger.ONE..BigInteger.valueOf(MAX_PERIOD_COUNT.toLong()) }?.toInt()
    if (count == null) errors[GoalDraftField.Count] = "Periods can be 1 to $MAX_PERIOD_COUNT days, weeks or months"
    val period = GoalPeriod.of(draft.unit, count ?: 1)

    if (track.type == TrackType.Choice && draft.options.isEmpty()) errors[GoalDraftField.Options] = "Choice goals need at least one option"

    // While Every is wrong, its message is the one shown: no limit on the days
    val maxDays: Long? = if (count == null) {
        null
    } else {
        when (period.unit) {
            PeriodUnit.Week -> 7L * period.count
            PeriodUnit.Month -> 31L * period.count
            PeriodUnit.Day -> period.count.toLong()
        }
    }
    val isCount = track.type == TrackType.YesNo || track.type == TrackType.Choice

    fun read(text: String): Pair<Long?, String?> {
        if (isCount) {
            val days = wholeNumber(text)
            if (days == null || (maxDays != null && days > BigInteger.valueOf(maxDays))) {
                val per = if (period.count == 1) period.unit.wire else "${period.count} ${period.unit.wire}s"
                return null to "Yes/No and Choice goals take a whole number of days, 0 to ${maxDays ?: "Infinity"} per $per"
            }
            return days.toLong() to null
        }
        if (track.type == TrackType.Number) {
            return when (val typed = parseTyped(text, track.places, allowNegative = true)) {
                is Typed.Value ->
                    if (typed.milli < 0 && track.allowNegative != true) {
                        null to "This track doesn't allow negative values"
                    } else {
                        typed.milli.toLong() to null
                    }
                Typed.TooLarge -> null to "Numbers must be between -2147483.647 and 2147483.647"
                else -> null to "Number tracks take a number, such as 10.4"
            }
        }
        val number = wholeNumber(text) ?: return null to "Counter goals take a whole number, 0 or more"
        if (number > BigInteger.valueOf(MAX_COUNTER)) return null to "Counter goals can be at most $MAX_COUNTER"
        return number.toLong() to null
    }

    val (first, firstError) = read(draft.value)
    var value = 0L
    if (firstError != null) {
        errors[GoalDraftField.Value] = firstError
    } else {
        value = first!!
        if (draft.comparison == Comparison.AtLeast && track.type != TrackType.Number && value < 1) {
            errors[GoalDraftField.Value] = "At least starts at 1"
        }
    }
    var value2: Long? = null
    if (draft.comparison == Comparison.Between) {
        if (draft.value2.isBlank()) {
            errors[GoalDraftField.Value2] = "Between needs two values"
        } else {
            val (second, secondError) = read(draft.value2)
            if (secondError != null) {
                errors[GoalDraftField.Value2] = secondError
            } else {
                value2 = second
                if (GoalDraftField.Value !in errors && value >= second!!) {
                    errors[GoalDraftField.Value2] = "The first value must be below the second"
                }
            }
        }
    }

    if (errors.isNotEmpty()) return DraftResult(null, errors)
    val number = track.type == TrackType.Number
    return DraftResult(
        GoalFields(
            comparison = draft.comparison,
            value = value,
            value2 = value2,
            // Every 1 day is always an average
            aggregate = if (number) (if (period.unit == PeriodUnit.Day && period.count == 1) Aggregate.Average else draft.aggregate) else null,
            period = period,
            options = if (track.type == TrackType.Choice) draft.options.distinct().sorted() else emptyList(),
        ),
        errors,
    )
}

/** Whether two goals ask the same, so an unchanged Change goal closes without a request. */
fun sameGoal(a: GoalFields, b: GoalFields, track: Track): Boolean =
    a.comparison == b.comparison &&
        a.value == b.value &&
        a.value2 == b.value2 &&
        (track.type != TrackType.Number || a.aggregate == b.aggregate) &&
        samePeriod(a.period, b.period) &&
        a.options == b.options

// --- Periods (the form's hints only) ---

/** The first day of the week holding [day], weeks starting on [firstDay] (0 Sunday to 6). */
fun weekStartOf(day: LocalDate, firstDay: Int): LocalDate {
    val dow = day.dayOfWeek.value % 7 // Sunday 0
    return day.minusDays(((dow - firstDay + 7) % 7).toLong())
}

/**
 * The period holding [day] for a goal anchored on [since]: the block of N days counted from
 * [since] itself, or of N weeks or months counted from the week or month holding [since]. The
 * web's copy of the server's rule, for the form's hints only.
 */
fun periodOf(day: LocalDate, period: GoalPeriod, since: LocalDate, firstDay: Int): PeriodRange = when (period.unit) {
    PeriodUnit.Day -> {
        val k = Math.floorDiv(ChronoUnit.DAYS.between(since, day), period.count.toLong())
        val from = since.plusDays(k * period.count)
        PeriodRange(from, from.plusDays(period.count - 1L))
    }
    PeriodUnit.Week -> {
        val anchor = weekStartOf(since, firstDay)
        val length = 7L * period.count
        val k = Math.floorDiv(ChronoUnit.DAYS.between(anchor, day), length)
        val from = anchor.plusDays(k * length)
        PeriodRange(from, from.plusDays(length - 1))
    }
    PeriodUnit.Month -> {
        val anchor = since.withDayOfMonth(1)
        val months = (day.year * 12L + day.monthValue) - (anchor.year * 12L + anchor.monthValue)
        val k = Math.floorDiv(months, period.count.toLong())
        val from = anchor.plusMonths(k * period.count)
        PeriodRange(from, from.plusMonths(period.count.toLong()).minusDays(1))
    }
}

/**
 * Whether a version has a finished period as of [today]: its period holding today isn't its
 * first. Only then does Change goal offer "New goal from this period"; before, Save fixes it.
 */
fun hasFinishedPeriod(period: GoalPeriod, since: LocalDate, today: LocalDate, firstDay: Int): Boolean =
    periodOf(today, period, since, firstDay).from.isAfter(periodOf(since, period, since, firstDay).from)

private fun wholeNumber(text: String): BigInteger? =
    text.trim().takeIf { it.isNotEmpty() && it.all(Char::isAsciiDigit) }?.toBigInteger()

private fun Char.isAsciiDigit() = this in '0'..'9'

private fun capitalise(text: String) = text.replaceFirstChar { it.uppercaseChar() }

private fun lowerFirst(text: String) = text.replaceFirstChar { it.lowercaseChar() }

/** [roundMilli] for a Long (an average's thousandths, half away from zero). */
private fun roundMilliLong(milli: Long, places: Int): Long {
    var unit = 1L
    repeat(MAX_DECIMAL_PLACES - places.coerceIn(0, MAX_DECIMAL_PLACES)) { unit *= 10 }
    val q = milli / unit
    val r = milli % unit
    val rounded = if (2 * kotlin.math.abs(r) >= unit) q + (if (milli < 0) -1 else 1) else q
    return rounded * unit
}
