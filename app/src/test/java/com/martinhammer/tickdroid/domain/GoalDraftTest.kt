package com.martinhammer.tickdroid.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `readDraft`, `draftMissing`, `sameGoal` and the form's periods, as the web's `goals.test.ts` (v3.3.0). */
class GoalDraftTest {

    private fun start(track: Track) = GoalDraft(value = "3", options = if (track.type == TrackType.Choice) listOf(1) else emptyList())

    @Test fun `reads a valid goal`() {
        val result = readDraft(GoalDraft(value = "5", options = listOf(5, 3, 4)), moodTrack)
        assertTrue(result.errors.isEmpty())
        assertEquals(goal(value = 5, options = listOf(3, 4, 5)), result.fields)
        assertEquals(Aggregate.Average, readDraft(GoalDraft(value = "7", unit = PeriodUnit.Day), kgTrack).fields?.aggregate)
        assertEquals(period(PeriodUnit.Day, 1), readDraft(GoalDraft(value = "3", unit = PeriodUnit.Day, count = "1"), counterTrack).fields?.period)
        assertEquals(goal(period = period(PeriodUnit.Day, 3)), readDraft(GoalDraft(value = "3", unit = PeriodUnit.Day, count = "3"), yesNoTrack).fields)
        assertEquals(Aggregate.Sum, readDraft(GoalDraft(value = "20", unit = PeriodUnit.Day, count = "3"), kmTrack).fields?.aggregate)
        assertEquals(Aggregate.Average, readDraft(GoalDraft(value = "20", unit = PeriodUnit.Day, count = "1"), kmTrack).fields?.aggregate)
        assertEquals("a Number in thousandths", 70_500L, readDraft(GoalDraft(value = "70.5"), kgTrack).fields?.value)
        assertNull("no aggregate off a Number", readDraft(GoalDraft(value = "3", aggregate = Aggregate.Average), yesNoTrack).fields?.aggregate)
    }

    @Test fun `refuses with the server's messages, in its order`() {
        data class Case(val track: Track, val change: (GoalDraft) -> GoalDraft, val field: GoalDraftField, val message: String)
        listOf(
            Case(yesNoTrack, { it.copy(value = "8") }, GoalDraftField.Value, "Yes/No and Choice goals take a whole number of days, 0 to 7 per week"),
            Case(yesNoTrack, { it.copy(value = "15", count = "2") }, GoalDraftField.Value, "Yes/No and Choice goals take a whole number of days, 0 to 14 per 2 weeks"),
            Case(yesNoTrack, { it.copy(value = "0") }, GoalDraftField.Value, "At least starts at 1"),
            Case(yesNoTrack, { it.copy(count = "100") }, GoalDraftField.Count, "Periods can be 1 to 99 days, weeks or months"),
            Case(yesNoTrack, { it.copy(count = "") }, GoalDraftField.Count, "Periods can be 1 to 99 days, weeks or months"),
            Case(yesNoTrack, { it.copy(value = "4", unit = PeriodUnit.Day, count = "3") }, GoalDraftField.Value, "Yes/No and Choice goals take a whole number of days, 0 to 3 per 3 days"),
            Case(yesNoTrack, { it.copy(value = "2", unit = PeriodUnit.Day, count = "1") }, GoalDraftField.Value, "Yes/No and Choice goals take a whole number of days, 0 to 1 per day"),
            Case(yesNoTrack, { it.copy(unit = PeriodUnit.Day, count = "100") }, GoalDraftField.Count, "Periods can be 1 to 99 days, weeks or months"),
            Case(moodTrack, { it.copy(value = "32", unit = PeriodUnit.Month) }, GoalDraftField.Value, "Yes/No and Choice goals take a whole number of days, 0 to 31 per month"),
            Case(counterTrack, { it.copy(value = "-1") }, GoalDraftField.Value, "Counter goals take a whole number, 0 or more"),
            Case(counterTrack, { it.copy(value = "2147483648") }, GoalDraftField.Value, "Counter goals can be at most 2147483647"),
            Case(counterTrack, { it.copy(comparison = Comparison.Between, value = "4", value2 = "") }, GoalDraftField.Value2, "Between needs two values"),
            Case(counterTrack, { it.copy(comparison = Comparison.Between, value = "4", value2 = "4") }, GoalDraftField.Value2, "The first value must be below the second"),
            Case(kgTrack, { it.copy(value = "ten") }, GoalDraftField.Value, "Number tracks take a number, such as 10.4"),
            Case(kgTrack, { it.copy(value = "-1") }, GoalDraftField.Value, "This track doesn't allow negative values"),
            Case(kgTrack, { it.copy(value = "3000000") }, GoalDraftField.Value, "Numbers must be between -2147483.647 and 2147483.647"),
            Case(moodTrack, { it.copy(options = emptyList()) }, GoalDraftField.Options, "Choice goals need at least one option"),
        ).forEachIndexed { i, case ->
            val result = readDraft(case.change(start(case.track)), case.track)
            assertNull("case $i", result.fields)
            assertEquals("case $i", mapOf(case.field to case.message), result.errors)
        }
    }

    @Test fun `at least 0 is fine on a Number, and below 0 when the track allows it`() {
        assertEquals(0L, readDraft(GoalDraft(value = "0"), kgTrack).fields?.value)
        assertEquals(-5_000L, readDraft(GoalDraft(value = "-5"), kgTrack.copy(allowNegative = true)).fields?.value)
    }

    @Test fun `fixing Every clears the days message`() {
        val eight = GoalDraft(value = "8")
        assertEquals(setOf(GoalDraftField.Value), readDraft(eight, yesNoTrack).errors.keys)
        assertTrue(readDraft(eight.copy(count = "2"), yesNoTrack).errors.isEmpty())
        // While Every is wrong only its message shows: no limit on the days.
        assertEquals(setOf(GoalDraftField.Count), readDraft(eight.copy(count = "0"), yesNoTrack).errors.keys)
    }

    @Test fun `waits for the required fields`() {
        assertTrue(draftMissing(GoalDraft(), yesNoTrack))
        assertFalse(draftMissing(GoalDraft(value = "8"), yesNoTrack))
        assertTrue(draftMissing(GoalDraft(comparison = Comparison.Between, value = "2"), counterTrack))
        assertTrue(draftMissing(GoalDraft(value = "2"), moodTrack))
        assertFalse(draftMissing(GoalDraft(value = "2", options = listOf(1)), moodTrack))
        assertFalse("Every is checked on Save", draftMissing(GoalDraft(value = "2", count = ""), yesNoTrack))
    }

    @Test fun `the form's period while Every reads`() {
        assertEquals(period(PeriodUnit.Week, 2), draftPeriod(GoalDraft(count = " 2 ")))
        assertNull(draftPeriod(GoalDraft(count = "0")))
        assertNull(draftPeriod(GoalDraft(count = "100")))
        assertNull(draftPeriod(GoalDraft(count = "x")))
    }

    @Test fun `tells an unchanged goal`() {
        assertTrue(sameGoal(goal(value = 70_000), goal(value = 70_000), kgTrack))
        assertFalse(sameGoal(goal(), goal(value = 4), yesNoTrack))
        assertTrue(sameGoal(goal(options = listOf(1, 2)), goal(options = listOf(1, 2)), moodTrack))
        assertFalse(sameGoal(goal(), goal(period = period(PeriodUnit.Week, 2)), yesNoTrack))
        val fixedDay = GoalPeriod(PeriodType.Fixed, PeriodUnit.Day, 1)
        assertTrue(sameGoal(goal(period = fixedDay), goal(period = period(PeriodUnit.Day, 1)), yesNoTrack))
        assertFalse(sameGoal(goal(aggregate = Aggregate.Sum), goal(aggregate = Aggregate.Average), kgTrack))
    }

    @Test fun `week starts, periods and finished periods`() {
        assertEquals(d("2026-10-26"), weekStartOf(d("2026-10-27"), 1))
        assertEquals(d("2026-10-25"), weekStartOf(d("2026-10-27"), 0))
        assertEquals(d("2026-10-24"), weekStartOf(d("2026-10-27"), 6))
        assertEquals(d("2026-10-19"), weekStartOf(d("2026-10-25"), 1))
        assertEquals(d("2026-03-29"), weekStartOf(d("2026-03-29"), 0))
        assertEquals(d("2026-12-28"), weekStartOf(d("2027-01-01"), 1))

        assertEquals(PeriodRange(d("2026-11-30"), d("2026-12-13")), periodOf(d("2026-12-03"), period(PeriodUnit.Week, 2), d("2026-11-04"), MONDAY))
        assertEquals(PeriodRange(d("2026-10-01"), d("2026-12-31")), periodOf(d("2026-12-03"), period(PeriodUnit.Month, 3), d("2026-07-20"), MONDAY))
        assertEquals(PeriodRange(d("2027-02-01"), d("2027-02-28")), periodOf(d("2027-02-10"), period(PeriodUnit.Month, 1), d("2026-07-20"), MONDAY))
        assertEquals(PeriodRange(d("2026-12-03"), d("2026-12-03")), periodOf(d("2026-12-03"), period(PeriodUnit.Day, 1), d("2026-07-20"), MONDAY))
        val threeDays = period(PeriodUnit.Day, 3)
        assertEquals(PeriodRange(d("2026-12-07"), d("2026-12-09")), periodOf(d("2026-12-07"), threeDays, d("2026-12-07"), MONDAY))
        assertEquals(PeriodRange(d("2026-12-10"), d("2026-12-12")), periodOf(d("2026-12-10"), threeDays, d("2026-12-07"), MONDAY))
        assertEquals(PeriodRange(d("2026-12-05"), d("2026-12-07")), periodOf(d("2026-12-07"), threeDays, d("2026-12-02"), 0))
        assertEquals(PeriodRange(d("2026-10-24"), d("2026-10-26")), periodOf(d("2026-10-26"), threeDays, d("2026-10-24"), MONDAY))
        assertEquals(PeriodRange(d("2026-12-30"), d("2027-01-05")), periodOf(d("2027-01-01"), period(PeriodUnit.Day, 7), d("2026-12-30"), MONDAY))

        assertFalse(hasFinishedPeriod(WEEK, d("2026-11-30"), d("2026-12-03"), MONDAY, null))
        assertTrue(hasFinishedPeriod(WEEK, d("2026-11-29"), d("2026-12-03"), MONDAY, null))
        assertFalse(hasFinishedPeriod(period(PeriodUnit.Day, 1), d("2026-12-03"), d("2026-12-03"), MONDAY, null))
        assertFalse(hasFinishedPeriod(threeDays, d("2026-12-01"), d("2026-12-03"), MONDAY, null))
        assertTrue(hasFinishedPeriod(threeDays, d("2026-12-01"), d("2026-12-04"), MONDAY, null))
    }

    // --- Next period starts ---

    private val waiting = GoalDraft(value = "3", unit = PeriodUnit.Day, count = "10", untilMet = true)
    private val ten = untilMet(PeriodUnit.Day, 10)

    private fun draftOf(fields: GoalFields, track: Track) =
        GoalText(FixtureGoalFormat).draftFrom(fields, track) { milli, places -> editableNumber(milli.toInt(), places, java.util.Locale.UK) }

    @Test fun `the period's type is untilMet, else what the server picks`() {
        assertEquals(ten, readDraft(waiting, yesNoTrack).fields?.period)
        assertEquals(PeriodType.Fixed, readDraft(waiting.copy(untilMet = false), yesNoTrack).fields?.period?.type)
        assertEquals(PeriodType.Calendar, readDraft(waiting.copy(untilMet = false, unit = PeriodUnit.Month), yesNoTrack).fields?.period?.type)
        assertEquals(PeriodType.Calendar, readDraft(waiting.copy(untilMet = false, value = "1", count = "1"), yesNoTrack).fields?.period?.type)
        assertEquals(ten, draftPeriod(waiting))
        val stored = goal(period = ten)
        assertEquals(stored, readDraft(draftOf(stored, yesNoTrack), yesNoTrack).fields)
        assertFalse("turned off it is another goal", sameGoal(stored, readDraft(waiting.copy(untilMet = false), yesNoTrack).fields!!, yesNoTrack))
    }

    @Test fun `only At least and Exactly can wait, the others switch it back`() {
        assertEquals(listOf(true, false, true, false), Comparison.entries.map { GoalDraft(comparison = it).canWait })
        assertTrue(waiting.withComparison(Comparison.Exactly).untilMet)
        assertFalse(waiting.withComparison(Comparison.AtMost).untilMet)
        assertFalse(waiting.withComparison(Comparison.Between).untilMet)
        assertFalse("not back on by itself", waiting.withComparison(Comparison.AtMost).withComparison(Comparison.AtLeast).untilMet)
    }

    @Test fun `a goal that waits is in total, also every 1 day`() {
        val average = GoalDraft(value = "3", aggregate = Aggregate.Average, unit = PeriodUnit.Day, count = "10").withUntilMet(true)
        assertEquals(Aggregate.Sum, average.shownAggregate)
        assertEquals(Aggregate.Sum, readDraft(average, kmTrack).fields?.aggregate)
        assertEquals(Aggregate.Sum, readDraft(average.copy(count = "1"), kmTrack).fields?.aggregate)
    }

    @Test fun `a day waited for takes 1 time, whatever was typed`() {
        val day = waiting.copy(count = "1")
        assertEquals(1L, readDraft(day, yesNoTrack).fields?.value)
        assertFalse(draftMissing(day.copy(value = ""), yesNoTrack))
        assertTrue(draftMissing(waiting.copy(value = ""), yesNoTrack))
        assertEquals("At least 1 time within a day", GoalText(FixtureGoalFormat).draftSentence(day.copy(value = ""), yesNoTrack))
        assertEquals("a Counter takes any number", 3L, readDraft(day, counterTrack).fields?.value)
    }

    @Test fun `sentences as typed while waiting`() {
        val text = GoalText(FixtureGoalFormat)
        assertEquals("At least 3 times within 10 days", text.draftSentence(waiting, yesNoTrack))
        assertEquals("At least 3 times within … days", text.draftSentence(waiting.copy(count = ""), yesNoTrack))
        assertEquals("At least 3 km within 10 days", text.draftSentence(waiting, kmTrack))
        assertEquals("At least 3 km within … days", text.draftSentence(waiting.copy(count = ""), kmTrack))
        assertEquals("At least 3 km within a day", text.draftSentence(waiting.copy(count = "1"), kmTrack))
    }

    @Test fun `refuses what can't wait, with the server's messages`() {
        val above0 = "A goal whose next period starts when it's met needs a value above 0"
        fun check(track: Track, draft: GoalDraft, field: GoalDraftField, message: String) {
            val result = readDraft(draft, track)
            assertNull(result.fields)
            assertEquals(mapOf(field to message), result.errors)
        }
        check(yesNoTrack, waiting.copy(comparison = Comparison.AtMost), GoalDraftField.Comparison, "A goal whose next period starts when it's met takes at least or exactly")
        check(kmTrack, waiting.copy(aggregate = Aggregate.Average), GoalDraftField.Aggregate, "A goal whose next period starts when it's met is always in total")
        check(yesNoTrack, waiting.copy(comparison = Comparison.Exactly, value = "0"), GoalDraftField.Value, above0)
        check(kmTrack, waiting.copy(value = "0"), GoalDraftField.Value, above0)
        check(yesNoTrack, waiting.copy(value = "0"), GoalDraftField.Value, "At least starts at 1")
    }

    @Test fun `an untilMet version has a finished period once the stats counted one`() {
        fun finished(result: GoalVersionResult?) = hasFinishedPeriod(ten, d("2026-11-30"), d("2026-12-16"), MONDAY, result)
        assertFalse(finished(null))
        assertFalse(finished(GoalVersionResult(0, 0)))
        assertTrue(finished(GoalVersionResult(0, 1)))
    }

    // --- A Number goal per day ---

    @Test fun `a day starts on average, can be in total, and keeps its choice apart`() {
        val daily = GoalDraft(value = "10", unit = PeriodUnit.Day, count = "1")
        val text = GoalText(FixtureGoalFormat)
        assertEquals(Aggregate.Average, readDraft(daily, kmTrack).fields?.aggregate)
        assertEquals("At least 10 km per day", text.draftSentence(daily, kmTrack))
        val total = daily.withAggregate(Aggregate.Sum)
        assertEquals(Aggregate.Sum, readDraft(total, kmTrack).fields?.aggregate)
        assertEquals("At least 10 km in total per day", text.draftSentence(total, kmTrack))
        // Typing Every 10 passes through 1.
        assertEquals(Aggregate.Sum, readDraft(daily.copy(count = "10"), kmTrack).fields?.aggregate)
    }

    @Test fun `an unchanged day in total stays the same goal`() {
        for (aggregate in Aggregate.entries) {
            val stored = goal(value = 10_000, aggregate = aggregate, period = period(PeriodUnit.Day, 1))
            val draft = draftOf(stored, kmTrack)
            assertEquals(aggregate, draft.shownAggregate)
            assertTrue(sameGoal(stored, readDraft(draft, kmTrack).fields!!, kmTrack))
        }
    }
}
