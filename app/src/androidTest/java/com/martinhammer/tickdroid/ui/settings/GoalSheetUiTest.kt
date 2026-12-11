package com.martinhammer.tickdroid.ui.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasTestTag
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.GoalDraft
import com.martinhammer.tickdroid.domain.GoalDraftField
import com.martinhammer.tickdroid.domain.GoalPeriod
import com.martinhammer.tickdroid.domain.GoalText
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackType
import com.martinhammer.tickdroid.domain.readDraft
import com.martinhammer.tickdroid.ui.common.GoalStatus
import com.martinhammer.tickdroid.ui.common.IcuGoalFormat
import com.martinhammer.tickdroid.ui.theme.TickdroidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** The goal form with hand-built state; no Hilt, no ViewModel. */
class GoalSheetUiTest {

    @get:Rule val rule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 9)
    private val goalText = GoalText(IcuGoalFormat(Locale.UK))
    private val yesNo = Track(1, serverId = 10, name = "Exercise", type = TrackType.YesNo, sortOrder = 1, private = false)
    private val number = yesNo.copy(type = TrackType.Number, unit = "km", decimalPlaces = 1, allowNegative = false)
    private val choice = yesNo.copy(type = TrackType.Choice, options = (1..99).map { "Option label $it" })

    private fun newForm(draft: GoalDraft = GoalDraft()) = GoalFormState(GoalFormMode.New, draft, today, key = "k")

    /** Draws the form, keeping its draft and errors as the ViewModel would. */
    private fun show(
        track: Track,
        form: GoalFormState = newForm(),
        current: GoalStatus.Current? = null,
        checked: Boolean = false,
        focus: GoalDraftField? = null,
        onSave: (GoalDraft) -> Unit = {},
    ) {
        rule.setContent {
            TickdroidTheme {
                var state by remember { mutableStateOf(form) }
                var focusField by remember { mutableStateOf(focus) }
                GoalForm(
                    context = GoalFormContext(
                        track = track,
                        form = state,
                        errors = if (checked) readDraft(state.draft, track).errors else emptyMap(),
                        current = current,
                        today = today,
                        firstDay = 1,
                        minSince = null,
                        saving = false,
                    ),
                    goalText = goalText,
                    onDraftChange = { state = state.copy(draft = it) },
                    onSinceChange = { state = state.copy(since = it) },
                    onFixChange = { state = state.copy(fix = it) },
                    onSave = { onSave(state.draft) },
                    focusField = focusField,
                    onFocusHandled = { focusField = null },
                )
            }
        }
    }

    @Test fun yesNo_fields_andAddGoalDisabledWhileEmpty() {
        var saved: GoalDraft? = null
        show(yesNo, onSave = { saved = it })
        rule.onNodeWithText("New goal").assertIsDisplayed()
        rule.onNodeWithText("Times").assertIsDisplayed()
        rule.onNodeWithTag("goalOptions").assertDoesNotExist()
        rule.onNodeWithTag("goalAggregate-sum").assertDoesNotExist()
        rule.onNodeWithTag("saveGoal").performScrollTo().assertIsNotEnabled()

        rule.onNodeWithTag("goalValue").performTextInput("5")
        rule.onNodeWithText("At least 5 times per week").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("goalStartDate").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("saveGoal").performScrollTo().assertIsEnabled().performClick()
        assertEquals("5", saved?.value)
    }

    @Test fun number_hasAggregate_andTheUnitInItsLabels() {
        show(number, newForm(GoalDraft(comparison = Comparison.Between)))
        rule.onNodeWithTag("goalAggregate-sum").assertIsDisplayed()
        rule.onNodeWithText("From (km)").assertIsDisplayed()
        rule.onNodeWithText("To (km)").assertIsDisplayed()
    }

    @Test fun number_oneDay_isAlwaysOnAverage() {
        show(number, newForm(GoalDraft(unit = PeriodUnit.Day, count = "1")))
        rule.onNodeWithTag("goalAggregate-average").assertIsNotEnabled()
        rule.onNodeWithTag("goalAggregate-sum").assertIsNotEnabled()
    }

    @Test fun aFailedSave_showsTheMessageUnderTimes_andFocusesIt() {
        show(yesNo, newForm(GoalDraft(value = "9")), checked = true, focus = GoalDraftField.Value)
        rule.onNodeWithText("Yes/No and Choice goals take a whole number of days, 0 to 7 per week").assertIsDisplayed()
        rule.onNodeWithTag("goalValue").assertIsFocused()
    }

    @Test fun choice_optionsDialog_scrollsAllNinetyNine_andKeepsPlaceOrder() {
        show(choice, newForm(GoalDraft(value = "1")))
        rule.onNodeWithTag("goalOptions").performClick()
        rule.onNodeWithTag("goalOption-3").performClick()
        rule.onNodeWithTag("goalOptionsList").performScrollToNode(hasTestTag("goalOption-99"))
        rule.onNodeWithTag("goalOption-99").performClick()
        rule.onNodeWithTag("goalOptionsList").performScrollToNode(hasTestTag("goalOption-1"))
        rule.onNodeWithTag("goalOption-1").performClick()
        rule.onNodeWithTag("goalOptionsOk").performClick()
        // Three long labels don't fit on one line: the count instead.
        rule.onNodeWithText("3 options").assertIsDisplayed()
    }

    @Test fun choice_fewOptions_showByPlaceAndLabel() {
        show(choice.copy(options = listOf("Excited", "Happy", "Sad")), newForm(GoalDraft(value = "1", options = listOf(2, 1))))
        rule.onNodeWithText("1 Excited, 2 Happy").assertIsDisplayed()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test fun startDates_refuseTomorrow_andBeforeTheLastEnd() {
        fun millis(day: LocalDate) = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dates = startDates(today, minSince = LocalDate.of(2026, 11, 30))
        assertTrue(dates.isSelectableDate(millis(today)))
        assertFalse(dates.isSelectableDate(millis(today.plusDays(1))))
        assertTrue(dates.isSelectableDate(millis(LocalDate.of(2026, 11, 30))))
        assertFalse(dates.isSelectableDate(millis(LocalDate.of(2026, 11, 29))))
    }

    private fun current(since: String): GoalStatus.Current {
        val version = GoalVersion(
            70, Comparison.AtLeast, 5, null, null, GoalPeriod.of(PeriodUnit.Week, 1), emptyList(), LocalDate.parse(since), null,
        )
        return GoalStatus.Current(version, version.fields(yesNo)!!)
    }

    @Test fun change_radiosOnlyAfterAFinishedPeriod() {
        show(yesNo, GoalFormState(GoalFormMode.Change, GoalDraft(value = "5"), today, key = "k"), current = current("2026-11-30"))
        rule.onNodeWithText("Change goal").assertIsDisplayed()
        rule.onNodeWithTag("currentGoalCard").assertIsDisplayed()
        rule.onNodeWithText("At least 5 times per week · since 30 Nov 2026").assertIsDisplayed()
        rule.onNodeWithTag("goalStartDate").assertDoesNotExist()
        rule.onNodeWithTag("goalFix").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("New goal from this week").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Save").performScrollTo().assertIsDisplayed()
    }

    @Test fun change_noRadiosInTheFirstPeriod() {
        show(yesNo, GoalFormState(GoalFormMode.Change, GoalDraft(value = "5"), today, key = "k"), current = current("2026-12-07"))
        rule.onNodeWithTag("goalFix").assertDoesNotExist()
        rule.onNodeWithTag("goalNewFromPeriod").assertDoesNotExist()
    }
}
