package com.martinhammer.tickdroid.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What the fixture doesn't cover, ported from the web's `goals.test.ts` (v3.3.0) where it has the
 * case, plus Tickdroid's own confirms (figure H, D8e). British English through [FixtureGoalFormat].
 */
class GoalTextTest {

    private val text = GoalText(FixtureGoalFormat)

    @Test fun `periods and goal streaks in words`() {
        assertEquals("today", text.periodSpan(period(PeriodUnit.Day, 1)))
        assertEquals("these 3 days", text.periodSpan(period(PeriodUnit.Day, 3)))
        assertEquals("these 3 months", text.periodSpan(period(PeriodUnit.Month, 3)))
        assertEquals("12-day goal streak", text.goalStreakText(GoalRun(true, 4), period(PeriodUnit.Day, 3)))
        assertEquals("1-week goal break", text.goalStreakText(GoalRun(false, 1), WEEK))
        assertEquals("", text.goalStreakText(null, WEEK))
    }

    @Test fun `an option's current label`() {
        val renamed = moodTrack.copy(options = listOf("Awful", "Poor", "OK"))
        assertEquals("At most 1 time \"Poor\" per week", text.goalSentence(goal(Comparison.AtMost, 1, options = listOf(2)), renamed))
    }

    @Test fun `sinceText, thisPeriodText and periodRangeText`() {
        assertEquals("Since 30 Nov 2026 · weeks start Monday", text.sinceText(d("2026-11-30"), WEEK, MONDAY))
        assertEquals("Since 30 Nov 2026 · weeks start Sunday", text.sinceText(d("2026-11-30"), WEEK, 0))
        assertEquals("Since 30 Nov 2026", text.sinceText(d("2026-11-30"), period(PeriodUnit.Month, 1), MONDAY))
        assertEquals("Since 30 Nov 2026", text.sinceText(d("2026-11-30"), WEEK, null))
        val today = d("2026-12-07")
        assertEquals(
            "This period: Mon 7 to Wed 9 Dec",
            text.thisPeriodText(period(PeriodUnit.Day, 3), PeriodRange(d("2026-12-07"), d("2026-12-09")), today),
        )
        assertEquals(
            "This period: Mon 30 Nov to Sun 13 Dec",
            text.thisPeriodText(period(PeriodUnit.Week, 2), PeriodRange(d("2026-11-30"), d("2026-12-13")), today),
        )
        assertEquals(
            "This period: Thu 1 Oct to Thu 31 Dec",
            text.thisPeriodText(period(PeriodUnit.Month, 3), PeriodRange(d("2026-10-01"), d("2026-12-31")), today),
        )
        assertEquals("", text.thisPeriodText(WEEK, PeriodRange(d("2026-12-07"), d("2026-12-13")), today))
        assertEquals("", text.thisPeriodText(period(PeriodUnit.Day, 3), null, today))
        assertEquals("Wed 30 Dec 2026 to Fri 1 Jan 2027", text.periodRangeText(d("2026-12-30"), d("2027-01-01"), today))
        assertEquals("Mon 4 to Wed 6 Jan 2027", text.periodRangeText(d("2027-01-04"), d("2027-01-06"), today))
    }

    @Test fun `earlier goals' dates and results`() {
        assertEquals("5 Oct 2026 to 1 Nov 2026", text.versionDatesText(d("2026-10-05"), d("2026-11-02")))
        assertEquals("3 of 4 weeks met", text.versionResultText(GoalVersionResult(3, 4), WEEK))
        assertEquals("3 of 4 periods met", text.versionResultText(GoalVersionResult(3, 4), period(PeriodUnit.Week, 2)))
        assertEquals("met", text.versionResultText(GoalVersionResult(1, 1), WEEK))
        assertEquals("missed", text.versionResultText(GoalVersionResult(0, 1), WEEK))
        assertEquals("not evaluated", text.versionResultText(GoalVersionResult(0, 0), WEEK))
        assertEquals("not evaluated", text.versionResultText(null, WEEK))
    }

    @Test fun `figure H's confirms, per unit and count`() {
        assertEquals(
            "This ends the goal today. Earlier weeks keep their results; this week isn't evaluated. You can set a new goal at any time.",
            text.endGoalText(WEEK),
        )
        assertEquals(
            "This ends the goal today. Earlier days keep their results; today isn't evaluated. You can set a new goal at any time.",
            text.endGoalText(period(PeriodUnit.Day, 1)),
        )
        assertEquals(
            "This ends the goal today. Earlier periods keep their results; these 2 weeks aren't evaluated. You can set a new goal at any time.",
            text.endGoalText(period(PeriodUnit.Week, 2)),
        )
        assertEquals(
            "This deletes the goal and its results, weeks met and goal streaks, from Tickbuddy and from every device " +
                "that syncs with it. Your ticks and notes are kept. It can't be undone.",
            text.deleteGoalText(WEEK),
        )
        assertEquals(
            "This deletes the goal and its results, months met and goal streaks, from Tickbuddy and from every device " +
                "that syncs with it. Your ticks and notes are kept. It can't be undone.",
            text.deleteGoalText(period(PeriodUnit.Month, 1)),
        )
        assertEquals(
            "This deletes the goal and its results, periods met and goal streaks, from Tickbuddy and from every device " +
                "that syncs with it. Your ticks and notes are kept. It can't be undone.",
            text.deleteGoalText(period(PeriodUnit.Day, 3)),
        )
        assertEquals(
            "This deletes this earlier goal and its results, 5 Oct 2026 to 29 Nov 2026, from Tickbuddy and from every " +
                "device that syncs with it. Those weeks will have no goal. Your ticks and notes are kept. It can't be undone.",
            text.deleteVersionText(d("2026-10-05"), d("2026-11-30"), WEEK),
        )
    }

    @Test fun `start date hints`() {
        val today = d("2026-12-02")
        listOf(
            Triple("2026-06-03", WEEK, "The goal is evaluated from the week this date falls in, Monday 1 Jun 2026. Ticks from then on are included, so past weeks get results and a goal streak."),
            Triple("2026-06-10", period(PeriodUnit.Month, 1), "The goal is evaluated from the month this date falls in, 1 Jun 2026. Ticks from then on are included, so past months get results and a goal streak."),
            Triple("2026-06-10", period(PeriodUnit.Day, 1), "The goal is evaluated from this day. Ticks from then on are included, so past days get results and a goal streak."),
            Triple("2026-06-03", period(PeriodUnit.Week, 2), "The goal is evaluated from the 2 weeks starting Monday 1 Jun 2026. Ticks from then on are included, so past periods get results and a goal streak."),
            Triple("2026-12-02", WEEK, "The goal is evaluated from this week, Monday 30 Nov 2026."),
            Triple("2026-12-02", period(PeriodUnit.Month, 1), "The goal is evaluated from this month, 1 Dec 2026."),
            Triple("2026-12-02", period(PeriodUnit.Day, 1), "The goal is evaluated from today."),
            Triple("2026-12-02", period(PeriodUnit.Day, 3), "The goal is evaluated in blocks of 3 days, starting Wed 2 Dec 2026."),
            Triple("2026-11-23", period(PeriodUnit.Day, 3), "The goal is evaluated in blocks of 3 days, starting Mon 23 Nov 2026. Ticks from then on are included, so past days get results and a goal streak."),
            Triple("2026-12-02", period(PeriodUnit.Week, 2), "The goal is evaluated from these 2 weeks, starting Monday 30 Nov 2026."),
            Triple("2026-12-02", period(PeriodUnit.Month, 3), "The goal is evaluated from these 3 months, starting 1 Dec 2026."),
            Triple("2026-06-10", period(PeriodUnit.Month, 3), "The goal is evaluated from the 3 months starting 1 Jun 2026. Ticks from then on are included, so past periods get results and a goal streak."),
        ).forEachIndexed { i, (date, p, expected) ->
            assertEquals("hint $i", expected, text.startDateHint(d(date), p, today, MONDAY))
        }
    }

    @Test fun `New goal from this period - labels and lines`() {
        assertEquals("New goal from this week", text.newGoalOptionLabel(WEEK, WEEK))
        assertEquals("New goal from this month", text.newGoalOptionLabel(period(PeriodUnit.Month, 1), WEEK))
        assertEquals("New goal from today", text.newGoalOptionLabel(period(PeriodUnit.Day, 1), WEEK))
        assertEquals("New goal from these 2 weeks", text.newGoalOptionLabel(period(PeriodUnit.Week, 2), WEEK))
        assertEquals("New goal from today", text.newGoalOptionLabel(period(PeriodUnit.Day, 3), WEEK))

        val today = d("2026-12-02")
        val oct5 = d("2026-10-05")
        val month = period(PeriodUnit.Month, 1)
        val day = period(PeriodUnit.Day, 1)
        val fixedDay = GoalPeriod(PeriodType.Fixed, PeriodUnit.Day, 1)
        listOf(
            listOf(WEEK, oct5, WEEK, "Weeks up to 29 Nov 2026 keep their results. This week, from 30 Nov 2026, is evaluated with the new goal."),
            listOf(WEEK, oct5, month, "Weeks up to 29 Nov 2026 keep their results. The week from 30 Nov 2026 isn't evaluated. December 2026 is evaluated with the new goal, from 1 Dec 2026. The goal streak is reset, as the period changes."),
            listOf(month, oct5, WEEK, "Months up to November 2026 keep their results. December 2026 isn't evaluated. The week from 30 Nov 2026 is evaluated with the new goal. The goal streak is reset, as the period changes."),
            listOf(day, oct5, WEEK, "Days up to 1 Dec 2026 keep their results. The week from 30 Nov 2026 is evaluated with the new goal. The goal streak is reset, as the period changes."),
            listOf(day, oct5, day, "Days up to 1 Dec 2026 keep their results. Today is evaluated with the new goal."),
            listOf(fixedDay, oct5, day, "Days up to 1 Dec 2026 keep their results. Today is evaluated with the new goal."),
            listOf(WEEK, oct5, period(PeriodUnit.Week, 2), "Weeks up to 29 Nov 2026 keep their results. The week from 30 Nov 2026 isn't evaluated. The 2 weeks from 30 Nov 2026 are evaluated with the new goal. The goal streak is reset, as the period changes."),
            listOf(period(PeriodUnit.Week, 2), d("2026-11-16"), period(PeriodUnit.Week, 2), "Weeks up to 29 Nov 2026 keep their results. These 2 weeks, from 30 Nov 2026, are evaluated with the new goal."),
        ).forEachIndexed { i, (old, since, next, expected) ->
            assertEquals("variant $i", expected, text.newGoalOptionText(old as GoalPeriod, since as java.time.LocalDate, next as GoalPeriod, today, MONDAY, null))
        }

        val dec7 = d("2026-12-07")
        val threeDays = period(PeriodUnit.Day, 3)
        listOf(
            listOf(threeDays, d("2026-11-30"), threeDays, "Days up to 5 Dec 2026 keep their results. The 3 days from 6 Dec 2026 aren't evaluated. The 3 days from 7 Dec 2026 are evaluated with the new goal."),
            listOf(threeDays, d("2026-12-01"), threeDays, "Days up to 6 Dec 2026 keep their results. The 3 days from 7 Dec 2026 are evaluated with the new goal."),
            listOf(threeDays, d("2026-11-30"), day, "Days up to 5 Dec 2026 keep their results. The 3 days from 6 Dec 2026 aren't evaluated. Today is evaluated with the new goal. The goal streak is reset, as the period changes."),
            listOf(threeDays, d("2026-11-30"), WEEK, "Days up to 5 Dec 2026 keep their results. The 3 days from 6 Dec 2026 aren't evaluated. The week from 7 Dec 2026 is evaluated with the new goal. The goal streak is reset, as the period changes."),
            listOf(WEEK, d("2026-11-25"), threeDays, "Weeks up to 6 Dec 2026 keep their results. The 3 days from 7 Dec 2026 are evaluated with the new goal. The goal streak is reset, as the period changes."),
        ).forEachIndexed { i, (old, since, next, expected) ->
            assertEquals("N days $i", expected, text.newGoalOptionText(old as GoalPeriod, since as java.time.LocalDate, next as GoalPeriod, dec7, MONDAY, null))
        }
    }

    @Test fun `sentence as typed`() {
        fun draft(vararg change: (GoalDraft) -> GoalDraft) = change.fold(GoalDraft()) { acc, f -> f(acc) }
        listOf(
            Triple(yesNoTrack, draft(), "At least … times per week"),
            Triple(yesNoTrack, draft({ it.copy(value = "8") }), "At least 8 times per week"),
            Triple(yesNoTrack, draft({ it.copy(value = "1") }), "At least 1 time per week"),
            Triple(counterTrack, draft({ it.copy(comparison = Comparison.AtMost, value = "0") }), "0 per week"),
            Triple(kgTrack, draft({ it.copy(comparison = Comparison.Between, aggregate = Aggregate.Average) }), "Between … and … kg on average per week"),
            Triple(kgTrack, draft({ it.copy(comparison = Comparison.Between, value = "70", value2 = "72.5", aggregate = Aggregate.Average) }), "Between 70.0 and 72.5 kg on average per week"),
            Triple(kgTrack, draft({ it.copy(value = "ten") }), "At least ten kg in total per week"),
            Triple(yesNoTrack, draft({ it.copy(value = "3", count = "") }), "At least 3 times per … weeks"),
            Triple(yesNoTrack, draft({ it.copy(value = "3", count = "2") }), "At least 3 times per 2 weeks"),
            Triple(yesNoTrack, draft({ it.copy(value = "1", unit = PeriodUnit.Day, count = "1") }), "At least 1 time per day"),
            Triple(yesNoTrack, draft({ it.copy(value = "1", unit = PeriodUnit.Day, count = "") }), "At least 1 time per … days"),
            Triple(yesNoTrack, draft({ it.copy(value = "2", unit = PeriodUnit.Day, count = "3") }), "At least 2 times per 3 days"),
            Triple(kgTrack, draft({ it.copy(value = "70", unit = PeriodUnit.Day, count = "1") }), "At least 70.0 kg per day"),
            Triple(kgTrack, draft({ it.copy(value = "70", unit = PeriodUnit.Day, count = "2") }), "At least 70.0 kg in total per 2 days"),
            Triple(moodTrack, draft({ it.copy(value = "2", options = listOf(5, 3)) }), "At least 2 times \"OK\" or \"Great\" per week"),
            Triple(kgTrack, draft({ it.copy(value = "70,5") }), "At least 70.5 kg in total per week"),
        ).forEachIndexed { i, (track, draft, expected) ->
            assertEquals("sentence $i", expected, text.draftSentence(draft, track))
        }
    }

    @Test fun `the form's starting values`() {
        assertEquals(GoalDraft(), text.draftFrom(null, yesNoTrack) { _, _ -> "" })
        val fromKg = text.draftFrom(goal(Comparison.Between, 70_000, 72_500, Aggregate.Average), kgTrack) { milli, places ->
            editableNumber(milli.toInt(), places, java.util.Locale.GERMANY)
        }
        assertEquals("70,0", fromKg.value)
        assertEquals("72,5", fromKg.value2)
        assertEquals(Aggregate.Average, fromKg.aggregate)
        assertEquals("5", text.draftFrom(goal(value = 5), yesNoTrack) { _, _ -> "x" }.value)
    }

    @Test fun `the TalkBack label, and with the state replaced`() {
        val standing = GoalStanding(
            12, d("2026-12-05"), 41, PeriodRange(d("2026-11-30"), d("2026-12-06")), 13, GoalState.OnTrack, 2, 2,
            null, 0, 0, null, null,
        )
        val fields = goal(Comparison.AtMost, 15)
        assertEquals("Goal: at most 15 per week, 2 under the limit", text.goalLabel(standing, fields, counterTrack, d("2026-12-05")))
        assertEquals("Goal: at most 15 per week", text.goalLabel(standing, fields, counterTrack, d("2026-12-05"), state = ""))
    }

    // --- Goals that wait until they're met: 11 Dec 2026 is a Friday, 16 Dec a Wednesday ---

    private val ten = untilMet(PeriodUnit.Day, 10)
    private val oneWeek = untilMet(PeriodUnit.Week, 1)
    private val dec16 = d("2026-12-16")

    private fun open(from: String, to: String, state: GoalState? = null, asOf: java.time.LocalDate = dec16) = GoalStanding(
        12, asOf, 41, PeriodRange(d(from), d(to)), 0, state, 1, 0, null, 0, 0, null, null,
    )

    @Test fun `untilMet - the day a period is expected to be met by`() {
        listOf(
            Triple("2027-01-28", 1, "2027-02-27"),
            Triple("2027-01-29", 1, "2027-02-28"),
            Triple("2027-01-30", 1, "2027-02-28"),
            Triple("2027-01-31", 1, "2027-02-28"),
            Triple("2027-02-01", 1, "2027-02-28"),
            Triple("2027-02-28", 1, "2027-03-31"),
            Triple("2028-01-29", 1, "2028-02-28"),
            Triple("2028-01-30", 1, "2028-02-29"),
            Triple("2028-02-28", 1, "2028-03-27"),
            Triple("2028-02-29", 1, "2028-03-31"),
            Triple("2027-04-30", 1, "2027-05-31"),
            Triple("2027-03-31", 2, "2027-05-31"),
            Triple("2028-02-29", 12, "2029-02-28"),
            Triple("2027-02-28", 12, "2028-02-29"),
            Triple("2028-01-31", 1, "2028-02-29"),
            Triple("2026-12-01", 1, "2026-12-31"),
            Triple("2026-12-15", 1, "2027-01-14"),
            Triple("2026-12-31", 2, "2027-02-28"),
        ).forEach { (start, count, last) ->
            assertEquals("$count from $start", d(last), untilMetExpectedEnd(d(start), untilMet(PeriodUnit.Month, count)))
        }
        assertEquals(d("2026-12-20"), untilMetExpectedEnd(d("2026-12-11"), ten))
        assertEquals("2 weeks from a Thursday", d("2026-12-16"), untilMetExpectedEnd(d("2026-12-03"), untilMet(PeriodUnit.Week, 2)))
    }

    @Test fun `untilMet - overdue needs a tick, its days counted from the expected day`() {
        val overdue = open("2026-12-04", "2026-12-13", GoalState.Overdue)
        assertEquals(3L, daysOverdue(overdue, dec16))
        assertEquals("3 days overdue", text.overdueText(overdue, dec16))
        assertEquals("1 day overdue", text.overdueText(overdue, d("2026-12-14")))
        val fields = goal(value = 1, period = ten)
        assertEquals(true, text.goalLineParts(overdue, fields, yesNoTrack, dec16).needed)
        assertEquals("Goal: at least 1 time within 10 days, 3 days overdue", text.goalLabel(overdue, fields, yesNoTrack, dec16))
        assertEquals(listOf(true, true, false, false), listOf(GoalState.NeededToday, GoalState.Overdue, GoalState.ReachedLate, null).map(::isNeededState))
    }

    @Test fun `untilMet - the Goal screen's lines`() {
        assertEquals("Since 30 Nov 2026", text.sinceText(d("2026-11-30"), oneWeek, MONDAY))
        assertEquals(
            "This period: from Fri 11 Dec, expected by Sun 20 Dec",
            text.thisPeriodText(ten, PeriodRange(d("2026-12-11"), d("2026-12-20")), dec16),
        )
        assertEquals(
            "This period: from Mon 28 Dec 2026, expected by Sun 3 Jan 2027",
            text.thisPeriodText(oneWeek, PeriodRange(d("2026-12-28"), d("2027-01-03")), dec16),
        )
        assertEquals("", text.thisPeriodText(ten, null, dec16))
        assertEquals("5 of 7 periods met", text.versionResultText(GoalVersionResult(5, 7), oneWeek))
        assertEquals("3-period goal streak", text.goalStreakText(GoalRun(true, 3), ten))
    }

    @Test fun `untilMet - the confirms say periods`() {
        assertEquals(
            "This ends the goal today. Earlier periods keep their results; this period isn't evaluated. You can set a new goal at any time.",
            text.endGoalText(ten),
        )
        assertEquals(true, "its results, periods met and goal streaks" in text.deleteGoalText(oneWeek))
        assertEquals(true, "Those periods will have no goal." in text.deleteVersionText(d("2026-10-05"), d("2026-11-30"), oneWeek))
    }

    @Test fun `untilMet - start date hints`() {
        val next = "Each next period starts the day after the goal is met."
        assertEquals(
            "The first period starts today and is expected to be met by Sun 20 Dec 2026. $next",
            text.startDateHint(d("2026-12-11"), ten, d("2026-12-11"), MONDAY),
        )
        assertEquals(
            "The first period starts on Tue 1 Dec 2026, expected to be met by Thu 10 Dec 2026. $next " +
                "Ticks from then on are included, so past periods get results and a goal streak.",
            text.startDateHint(d("2026-12-01"), ten, d("2026-12-11"), MONDAY),
        )
        assertEquals(
            "The first period starts today and is expected to be met by Sun 28 Feb 2027. $next",
            text.startDateHint(d("2027-01-31"), untilMet(PeriodUnit.Month, 1), d("2027-01-31"), MONDAY),
        )
    }

    @Test fun `untilMet - New goal from today, whichever of the two waits`() {
        assertEquals("New goal from today", text.newGoalOptionLabel(oneWeek, WEEK))
        assertEquals("New goal from today", text.newGoalOptionLabel(WEEK, oneWeek))

        val since = d("2026-11-30")
        val keeps = "Periods up to 10 Dec 2026 keep their results."
        val cut = "The period from 11 Dec 2026 isn't evaluated"
        val starts = "The new goal's first period starts today."
        val reset = "The goal streak is reset, as the period changes."
        fun line(old: GoalPeriod, next: GoalPeriod, standing: GoalStanding?) =
            text.newGoalOptionText(old, since, next, dec16, MONDAY, standing)
        fun at(state: GoalState?) = open("2026-12-11", "2026-12-20", state)
        assertEquals("$keeps $cut. $starts", line(ten, ten, at(GoalState.Overdue)))
        assertEquals("$keeps $cut. $starts $reset", line(ten, oneWeek, at(GoalState.OnTrack)))
        assertEquals("$keeps $cut. $starts $reset", line(ten, period(PeriodUnit.Day, 10), at(GoalState.OnTrack)))
        assertEquals("$keeps $cut, though it was met today. $starts", line(ten, ten, at(GoalState.Met)))
        assertEquals("$keeps $cut, though it was met today. $starts", line(ten, ten, at(GoalState.AtLimit)))
        assertEquals("$keeps $cut, though it was reached today. $starts", line(ten, ten, at(GoalState.ReachedLate)))
        assertEquals("$keeps $cut, though it was reached today. $starts", line(ten, ten, at(GoalState.OverLimit)))
        // Read yesterday, "met today" was said of yesterday.
        assertEquals("$keeps $cut. $starts", line(ten, ten, open("2026-12-11", "2026-12-20", GoalState.Met, asOf = d("2026-12-15"))))
        assertEquals("Periods up to 15 Dec 2026 keep their results. $starts", line(ten, ten, open("2026-12-16", "2026-12-25", GoalState.OnTrack)))
        // A calendar week counts from its own first day, not from today.
        assertEquals("$keeps $cut. The week from 14 Dec 2026 is evaluated with the new goal. $reset", line(ten, WEEK, at(GoalState.OnTrack)))
        assertEquals(
            "Weeks up to 13 Dec 2026 keep their results. The week from 14 Dec 2026 isn't evaluated. $starts $reset",
            line(WEEK, ten, at(GoalState.OnTrack)),
        )
        assertEquals(
            "Days up to 15 Dec 2026 keep their results. $starts $reset",
            line(period(PeriodUnit.Day, 1), untilMet(PeriodUnit.Day, 1), at(GoalState.OnTrack)),
        )
    }
}
