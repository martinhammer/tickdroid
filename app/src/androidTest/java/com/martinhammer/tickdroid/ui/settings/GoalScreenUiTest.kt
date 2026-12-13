package com.martinhammer.tickdroid.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performScrollTo
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalPeriod
import com.martinhammer.tickdroid.domain.GoalText
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.GoalVersionResult
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackPrefs
import com.martinhammer.tickdroid.domain.TrackType
import com.martinhammer.tickdroid.ui.common.GoalStatus
import com.martinhammer.tickdroid.ui.common.IcuGoalFormat
import com.martinhammer.tickdroid.ui.common.goalStatusOf
import com.martinhammer.tickdroid.ui.theme.TickdroidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** The Goal screen's content and the track screen's Goal row, with hand-built state; no Hilt. */
class GoalScreenUiTest {

    @get:Rule val rule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 9)
    private val track = Track(1, serverId = 10, name = "Exercise", type = TrackType.YesNo, sortOrder = 1, private = false)
    private val goalText = GoalText(IcuGoalFormat(Locale.UK))

    private fun version(id: Long, since: String, until: String? = null, comparison: Comparison? = Comparison.AtLeast) = GoalVersion(
        id, comparison, 5, null, null, GoalPeriod.of(PeriodUnit.Week, 1), emptyList(),
        LocalDate.parse(since), until?.let(LocalDate::parse),
    )

    private fun stateFor(goal: Goal?) = GoalUiState(
        loaded = true,
        track = track,
        goal = goal,
        status = goalStatusOf(goal, track, today),
        results = mapOf(60L to GoalVersionResult(7, 8)),
        today = today,
        weekStart = 1,
    )

    private class Taps {
        var change = 0
        var end = 0
        var delete = 0
        var offline = 0
        var deletedVersion: Long? = null
    }

    private fun show(state: GoalUiState, online: Boolean = true): Taps {
        val taps = Taps()
        rule.setContent {
            TickdroidTheme {
                var open by remember { mutableStateOf(false) }
                GoalContent(
                    state = state,
                    track = track,
                    goalText = goalText,
                    firstDay = 1,
                    online = online,
                    earlierOpen = open,
                    onToggleEarlier = { open = !open },
                    onChange = { taps.change++ },
                    onEnd = { taps.end++ },
                    onDelete = { taps.delete++ },
                    onDeleteVersion = { taps.deletedVersion = it },
                    onOfflineTap = { taps.offline++ },
                )
            }
        }
        return taps
    }

    @Test fun noGoalYet() {
        show(stateFor(null))
        rule.onNodeWithText("No goal yet. Tap + to add one.").assertIsDisplayed()
        rule.onNodeWithTag("changeGoal").assertDoesNotExist()
        rule.onNodeWithTag("earlierGoals").assertDoesNotExist()
    }

    @Test fun noActiveGoal_hasEarlierGoals() {
        show(stateFor(Goal(7, 1, listOf(version(60, "2026-10-05", "2026-11-30")))))
        rule.onNodeWithText("No active goal. Tap + to add one.").assertIsDisplayed()
        rule.onNodeWithTag("earlierGoals").assertIsDisplayed()
    }

    @Test fun updateRequired_isReadOnly() {
        show(stateFor(Goal(7, 1, listOf(version(70, "2026-11-30", comparison = null)))))
        rule.onNodeWithText("Goal: Tickdroid update required").assertIsDisplayed()
        rule.onNodeWithText(
            "This goal uses a setting this version of Tickdroid doesn't support. Update Tickdroid to see or change it.",
        ).assertIsDisplayed()
        rule.onNodeWithTag("changeGoal").assertDoesNotExist()
        rule.onNodeWithTag("endGoal").assertDoesNotExist()
        rule.onNodeWithTag("deleteGoal").assertDoesNotExist()
    }

    @Test fun currentGoal_card_andEarlierGoalsClosedByDefault() {
        val taps = show(stateFor(Goal(7, 1, listOf(version(60, "2026-10-05", "2026-11-30"), version(70, "2026-11-30")))))
        rule.onNodeWithText("At least 5 times per week").assertIsDisplayed()
        rule.onNodeWithText("Since 30 Nov 2026 · weeks start Monday").assertIsDisplayed()
        rule.onNodeWithTag("earlier-60").assertDoesNotExist()

        rule.onNodeWithTag("earlierGoals").performClick()
        rule.onNodeWithText("5 Oct 2026 to 29 Nov 2026 · 7 of 8 weeks met").assertIsDisplayed()
        rule.onNodeWithContentDescription("More for this goal").performClick()
        rule.onNodeWithText("Delete this goal").performClick()
        assertEquals(60L, taps.deletedVersion)

        rule.onNodeWithTag("changeGoal").performScrollTo().performClick()
        rule.onNodeWithTag("endGoal").performScrollTo().performClick()
        rule.onNodeWithTag("deleteGoal").performScrollTo().performClick()
        assertEquals(listOf(1, 1, 1), listOf(taps.change, taps.end, taps.delete))
    }

    @Test fun offline_buttonsGreyed_tapsGiveTheOfflineCallback() {
        val taps = show(stateFor(Goal(7, 1, listOf(version(60, "2026-10-05", "2026-11-30"), version(70, "2026-11-30")))), online = false)
        rule.onNodeWithTag("changeGoal").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("endGoal").assertIsNotEnabled()
        rule.onNodeWithTag("deleteGoal").assertIsNotEnabled()
        rule.onNodeWithText("Change goal").performClick()
        rule.onNodeWithText("Delete goal").performClick()
        rule.onNodeWithTag("earlierGoals").performScrollTo().performClick()
        rule.onNodeWithTag("earlierMenu-60").assertIsNotEnabled()
        assertEquals(listOf(0, 0, 2), listOf(taps.change, taps.delete, taps.offline))
    }

    @Test fun trackScreen_goalRow_opensTheGoal_alsoOffline() {
        var opened = 0
        val status = goalStatusOf(Goal(7, 1, listOf(version(70, "2026-11-30"))), track, today)
        rule.setContent {
            TickdroidTheme {
                TrackDetailContent(
                    track = track, prefs = TrackPrefs(), online = false, serverEditable = true, pendingPrivate = null,
                    onPrivateChange = {}, onColorKeyChange = {}, onEmojiChange = {}, onMoreEmojis = {}, onDelete = {},
                    onOfflineTap = {}, goal = status, onOpenGoal = { opened++ },
                )
            }
        }
        rule.onNodeWithContentDescription("Goal, At least 5 times per week").assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }

    @Test fun trackScreen_noGoalRow_withoutTheFlag() {
        rule.setContent {
            TickdroidTheme {
                TrackDetailContent(
                    track = track, prefs = TrackPrefs(), online = true, serverEditable = true, pendingPrivate = null,
                    onPrivateChange = {}, onColorKeyChange = {}, onEmojiChange = {}, onMoreEmojis = {}, onDelete = {},
                    onOfflineTap = {}, goal = null,
                )
            }
        }
        rule.onNodeWithTag("goalRow").assertDoesNotExist()
    }

    @Test fun trackScreen_goalRow_noGoalYet() {
        rule.setContent {
            TickdroidTheme {
                TrackDetailContent(
                    track = track, prefs = TrackPrefs(), online = true, serverEditable = true, pendingPrivate = null,
                    onPrivateChange = {}, onColorKeyChange = {}, onEmojiChange = {}, onMoreEmojis = {}, onDelete = {},
                    onOfflineTap = {}, goal = GoalStatus.NoGoalYet,
                )
            }
        }
        rule.onNodeWithContentDescription("Goal, No goal yet").assertIsDisplayed()
    }

    @Test fun trackScreen_goalRow_afterColourAndIcon_aboveArchiveAndDelete() {
        val status = goalStatusOf(Goal(7, 1, listOf(version(70, "2026-11-30"))), track, today)
        rule.setContent {
            TickdroidTheme {
                TrackDetailContent(
                    track = track, prefs = TrackPrefs(), online = true, serverEditable = true, pendingPrivate = null,
                    onPrivateChange = {}, onColorKeyChange = {}, onEmojiChange = {}, onMoreEmojis = {}, onDelete = {},
                    onOfflineTap = {}, archiveSupported = true, goal = status,
                )
            }
        }
        val icon = rule.onNodeWithText("Icon").getUnclippedBoundsInRoot()
        val goal = rule.onNodeWithTag("goalRow").performScrollTo().getUnclippedBoundsInRoot()
        val archive = rule.onNodeWithText("Archive track").performScrollTo().getUnclippedBoundsInRoot()
        assertTrue(goal.top > icon.bottom)
        assertTrue(goal.bottom < archive.top)
    }
}
