package com.martinhammer.tickdroid.ui.today

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.martinhammer.tickdroid.data.repository.TickKey
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalPeriod
import com.martinhammer.tickdroid.domain.GoalRun
import com.martinhammer.tickdroid.domain.GoalStanding
import com.martinhammer.tickdroid.domain.GoalState
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.PeriodRange
import com.martinhammer.tickdroid.domain.PeriodType
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Tick
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackPrefs
import com.martinhammer.tickdroid.domain.TrackType
import com.martinhammer.tickdroid.ui.theme.TickdroidTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/** Today's goal rows (D1, D1a, rows 4, 5, 7 and 10g) with hand-built state; the phone's own formatter, in English. */
class TodayGoalUiTest {

    @get:Rule val rule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 9)
    private val monday = LocalDate.of(2026, 12, 7)
    private val track = Track(1, 10, "Cups of coffee", TrackType.Counter, 0, false)
    private val plain = Track(2, 20, "Reading", TrackType.YesNo, 1, false)
    private val version = GoalVersion(70, Comparison.AtMost, 15, null, null, GoalPeriod.of(PeriodUnit.Week, 1), emptyList(), LocalDate.of(2026, 11, 30), null)
    private val goal = Goal(7, 1, listOf(version))

    private fun standing(progress: Long = 13, state: GoalState = GoalState.OnTrack, base: Long = 13) = GoalStanding(
        goalId = 7, asOf = today, versionId = 70, period = PeriodRange(monday, LocalDate.of(2026, 12, 13)),
        progress = progress, state = state, remaining = 2, daysLeft = 5, run = GoalRun(true, 4),
        periodsMet = 4, periodsEvaluated = 4, windowFrom = monday, base = base,
    )

    private fun ring(standing: GoalStanding = standing(), ticks: Map<TickKey, Tick> = emptyMap()) =
        goalRingModel(track, goal, standing, ticks, today)!!

    private fun rows(
        ring: GoalRingModel?,
        day: LocalDate = today,
        note: String? = null,
        updateRequired: Boolean = false,
        onOpenGoal: () -> Unit = {},
    ) {
        rule.setContent {
            TickdroidTheme {
                Column {
                    TodayRow(
                        track = track, prefs = TrackPrefs(), day = day, today = today, ticks = emptyMap(), note = note,
                        run = null, showRun = false, notesSupported = true, editable = true,
                        onToggleBoolean = {}, onAdjustCounter = {}, onOpenNote = {}, onLockedTap = {},
                        ring = ring, goalUpdateRequired = updateRequired, onOpenGoal = onOpenGoal,
                    )
                    TodayRow(
                        track = plain, prefs = TrackPrefs(), day = day, today = today, ticks = emptyMap(), note = null,
                        run = null, showRun = false, notesSupported = true, editable = true,
                        onToggleBoolean = {}, onAdjustCounter = {}, onOpenNote = {}, onLockedTap = {},
                    )
                }
            }
        }
    }

    @Test fun goalBadge_isAButton_readByTalkBack() {
        rows(ring())
        rule.onNodeWithContentDescription("Cups of coffee. Goal: at most 15 per week, 2 under the limit")
            .assertHasClickAction()
        rule.onNodeWithTag("goalBadge-2").assertDoesNotExist()
    }

    @Test fun whileThePhoneHasUncountedEntries_noStateWords() {
        rows(ring(ticks = mapOf(TickKey(1, today) to Tick(1, today, 1))))
        rule.onNodeWithContentDescription("Cups of coffee. Goal: at most 15 per week").assertHasClickAction()
    }

    @Test fun tap_opensTheTooltip_withTheGoalButton() {
        var opened = 0
        rows(ring(), onOpenGoal = { opened++ })
        rule.onNodeWithTag("goalBadge-1").performClick()
        rule.onNodeWithText("13 of at most 15 this week · 2 under the limit").assertExists()
        rule.onNodeWithText("4-week goal streak").assertExists()
        rule.onNodeWithTag("goalFlipFace", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("goalTooltipOpen").performClick()
        assertEquals(1, opened)
        rule.waitForIdle()
        rule.onNodeWithTag("goalTooltip").assertDoesNotExist()
    }

    @Test fun secondTapOnTheBadge_closesTheTooltip_andFlipsBack() {
        rows(ring())
        rule.onNodeWithTag("goalBadge-1").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("goalTooltip").assertExists()
        rule.onNodeWithTag("goalFlipFace", useUnmergedTree = true).assertExists()

        rule.onNodeWithTag("goalBadge-1").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("goalTooltip").assertDoesNotExist()
        rule.onNodeWithTag("goalFlipFace", useUnmergedTree = true).assertDoesNotExist()

        // And a third tap opens it again: a toggle, not a one-way close.
        rule.onNodeWithTag("goalBadge-1").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("goalTooltip").assertExists()
    }

    @Test fun tooltip_closesWhenAskedTo() {
        var dismiss by mutableStateOf(false)
        rule.setContent {
            TickdroidTheme {
                TodayRow(
                    track = track, prefs = TrackPrefs(), day = today, today = today, ticks = emptyMap(), note = null,
                    run = null, showRun = false, notesSupported = false, editable = true,
                    onToggleBoolean = {}, onAdjustCounter = {}, onOpenNote = {}, onLockedTap = {},
                    ring = ring(), dismissTooltip = dismiss,
                )
            }
        }
        rule.onNodeWithTag("goalBadge-1").performClick()
        rule.onNodeWithTag("goalTooltip").assertExists()
        dismiss = true
        rule.waitForIdle()
        rule.onNodeWithTag("goalTooltip").assertDoesNotExist()
    }

    @Test fun neededToday_isAThirdLine_otherRowsKeepTheirHeight() {
        rows(ring(standing(progress = 3, state = GoalState.NeededToday, base = 3)), note = "decaf after 2")
        rule.onNodeWithText("Needed today").assertExists()
        val line2 = rule.onNode(hasTestTag("todayLine2") and hasAnyAncestor(hasTestTag("todayRow-1")), useUnmergedTree = true)
            .getBoundsInRoot()
        val needed = rule.onNodeWithTag("todayNeeded", useUnmergedTree = true).getBoundsInRoot()
        val note = rule.onNodeWithTag("todayNoteLine", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(4f, (needed.top - line2.bottom).value, 0.6f)
        assertEquals(8f, (note.top - needed.bottom).value, 0.6f)
        // A row without a goal is as tall as before: the 48dp cell (inside its 8dp padding).
        rule.onNodeWithTag("todayRow-2").assertHeightIsEqualTo(48.dp)
    }

    @Test fun neededToday_followsTheRealToday_onAnEarlierPageToo() {
        rows(ring(standing(progress = 3, state = GoalState.NeededToday, base = 3)), day = today.minusDays(2))
        rule.onNodeWithText("Needed today").assertExists()
    }

    @Test fun overdue_takesTheNeededLinesPlace_readByTalkBack() {
        val version = version.copy(comparison = Comparison.AtLeast, value = 1, period = GoalPeriod(PeriodType.UntilMet, PeriodUnit.Day, 10))
        val standing = standing(progress = 0, state = GoalState.Overdue, base = 0).copy(
            period = PeriodRange(today.minusDays(12), today.minusDays(3)), windowFrom = today.minusDays(12), run = null,
        )
        rows(goalRingModel(track, goal.copy(versions = listOf(version)), standing, emptyMap(), today), note = "decaf after 2")
        rule.onNodeWithText("3 days overdue").assertExists()
        rule.onNodeWithText("Needed today").assertDoesNotExist()
        rule.onNodeWithContentDescription("Cups of coffee. Goal: at least 1 within 10 days, 3 days overdue").assertHasClickAction()
        val line2 = rule.onNode(hasTestTag("todayLine2") and hasAnyAncestor(hasTestTag("todayRow-1")), useUnmergedTree = true)
            .getBoundsInRoot()
        val overdue = rule.onNodeWithTag("todayNeeded", useUnmergedTree = true).getBoundsInRoot()
        val note = rule.onNodeWithTag("todayNoteLine", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(4f, (overdue.top - line2.bottom).value, 0.6f)
        assertEquals(8f, (note.top - overdue.bottom).value, 0.6f)
    }

    @Test fun aGoalItCantRead_noRing_theNameSaysSo() {
        rows(ring = null, updateRequired = true)
        rule.onNodeWithTag("goalBadge-1").assertDoesNotExist()
        rule.onNodeWithContentDescription("Cups of coffee. Goal: Tickdroid update required").assertExists()
    }

    @Test fun flipText_numbersAndCounts() {
        val locale = java.util.Locale.UK
        assertEquals("…" to 16f, flipText(track, null, locale, 1f))
        assertEquals("1,234", flipText(track, 1234, locale, 1f).first)
        val km = track.copy(type = TrackType.Number, decimalPlaces = 1)
        assertEquals("12.5", flipText(km, 12_500, locale, 1f).first)
        // The phone's own short form: British English writes millions as "m".
        assertEquals("2.1m", flipText(km, 2_100_000_000, locale, 1f).first)
    }
}
