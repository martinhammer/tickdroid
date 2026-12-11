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
        val with = aboutGoalsParagraphs("Monday")
        assertEquals(listOf("Periods.", "What counts.", "Comparisons.", "Goal streak.", null), with.map { it.lead })
        assertTrue(with[0].text.contains("account settings (currently Monday). A goal over"))
        assertTrue(aboutGoalsParagraphs(null)[0].text.contains("account settings. A goal over"))
        assertEquals(GOAL_RING_PARAGRAPH, with.last().text)
    }

    @Test fun `the Fix line`() {
        assertEquals(
            "For a mistake. Existing results are discarded and evaluated again with the new goal, from its start date (5 Oct 2026).",
            fixGoalOptionText("5 Oct 2026"),
        )
    }
}
