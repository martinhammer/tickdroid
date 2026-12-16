package com.martinhammer.tickdroid.ui.common

import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.FixtureGoalFormat
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalPeriod
import com.martinhammer.tickdroid.domain.GoalText
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.PeriodType
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalLabelsTest {

    private val today = LocalDate.of(2026, 12, 9)
    private val track = Track(1, 10, "Exercise", TrackType.YesNo, 1, false)
    private val text = GoalText(FixtureGoalFormat)

    private fun version(id: Long = 70, since: String = "2026-11-30", until: String? = null) = GoalVersion(
        id, Comparison.AtLeast, 5, null, null, GoalPeriod.of(PeriodUnit.Week, 1), emptyList(),
        LocalDate.parse(since), until?.let(LocalDate::parse),
    )

    @Test fun `status of each kind of goal`() {
        assertEquals(GoalStatus.NoGoalYet, goalStatusOf(null, track, today))
        assertEquals(GoalStatus.NoGoalYet, goalStatusOf(Goal(7, 1, emptyList()), track, today))
        assertEquals(GoalStatus.NoActiveGoal, goalStatusOf(Goal(7, 1, listOf(version(until = "2026-12-07"))), track, today))
        // A version that starts after today isn't in force yet.
        assertEquals(GoalStatus.NoActiveGoal, goalStatusOf(Goal(7, 1, listOf(version(since = "2026-12-10"))), track, today))
        val current = goalStatusOf(Goal(7, 1, listOf(version())), track, today)
        assertTrue(current is GoalStatus.Current)
        val fixedWeek = version().copy(period = GoalPeriod(PeriodType.Fixed, PeriodUnit.Week, 1))
        assertTrue(goalStatusOf(Goal(7, 1, listOf(fixedWeek)), track, today) is GoalStatus.UpdateRequired)
        // An unknown track type can't read any goal.
        val unknown = track.copy(type = TrackType.Unknown("duration"))
        assertTrue(goalStatusOf(Goal(7, 1, listOf(version())), unknown, today) is GoalStatus.UpdateRequired)
    }

    @Test fun `the Goal row's words`() {
        assertEquals("No goal yet", goalRowText(GoalStatus.NoGoalYet, track, text))
        assertEquals("No active goal", goalRowText(GoalStatus.NoActiveGoal, track, text))
        assertEquals("Goal: Tickdroid update required", goalRowText(GoalStatus.UpdateRequired(version()), track, text))
        assertEquals("At least 5 times per week", goalRowText(goalStatusOf(Goal(7, 1, listOf(version())), track, today), track, text))
    }

    @Test fun `a line names the goal after the type, the target read as Goal`() {
        val current = goalStatusOf(Goal(7, 1, listOf(version())), track, today)
        // The inline target's alternate text stands in for it in the string TalkBack reads.
        assertEquals("Yes/No · Goal: At least 5 times per week", goalLineText(current, track, text, prefix = "Yes/No · ")?.text)
        assertEquals("  Goal: Tickdroid update required", goalLineText(GoalStatus.UpdateRequired(version()), track, text)?.text)
        assertEquals(null, goalLineText(GoalStatus.NoGoalYet, track, text))
        assertEquals(null, goalLineText(null, track, text))
    }

    @Test fun `About goals names the week start only when known`() {
        val with = aboutGoalsParagraphs("Monday", untilMet = false)
        assertEquals(listOf("Periods.", "What counts.", "Comparisons.", "Goal streak."), with.map { it.lead })
        assertEquals(
            "A goal is evaluated per day, week or month, or per 2 or more of them, counted from its start date. " +
                "Weeks start on the first day of the week in your Nextcloud settings (currently Monday). " +
                "Changing the period resets the goal streak.",
            with[0].text,
        )
        assertTrue(aboutGoalsParagraphs(null, untilMet = false)[0].text.contains("in your Nextcloud settings. Changing the period"))
        assertEquals(
            "Yes/No: the days ticked. Counter: the values added up. Number: the values added up (“in total”) " +
                "or averaged (“on average”). Choice: the days with one of the goal's options.",
            with[1].text,
        )
        assertEquals("“At least”, “at most”, “exactly”, or “between”, which includes both numbers.", with[2].text)
        assertEquals(
            "The periods in a row in which the goal was met; a goal break counts the periods missed in a row.",
            with[3].text,
        )
    }

    @Test fun `About goals says when the next period starts, only with goalsUntilMet`() {
        val paragraphs = aboutGoalsParagraphs("Monday", untilMet = true)
        assertEquals(
            listOf("Periods.", "When the next period starts.", "What counts.", "Comparisons.", "Goal streak."),
            paragraphs.map { it.lead },
        )
        assertEquals(
            "Normally when the period ends. “At least” and “exactly” goals can instead start it the day after the goal " +
                "is met. A period that runs late shows as overdue until the goal is met, and counts as missed.",
            paragraphs[1].text,
        )
    }

    @Test fun `the Goal screen's help sentence`() {
        assertEquals(
            "A goal is an ongoing target or expectation, with a period (day, week or month), a value and a " +
                "comparison such as “at least” or “exactly”. On the Today screen, a ring around the track's " +
                "badge shows the progress.",
            GOAL_HELP,
        )
    }

    @Test fun `the Fix line`() {
        assertEquals(
            "For a mistake. Existing results are discarded and evaluated again with the new goal, from its start date (5 Oct 2026).",
            fixGoalOptionText("5 Oct 2026"),
        )
    }
}
