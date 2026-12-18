package com.martinhammer.tickdroid.ui.settings

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import com.martinhammer.tickdroid.domain.Aggregate
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.GoalDraft
import com.martinhammer.tickdroid.domain.GoalDraftField
import com.martinhammer.tickdroid.domain.GoalPeriod
import com.martinhammer.tickdroid.domain.GoalText
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.GoalVersionResult
import com.martinhammer.tickdroid.domain.PeriodType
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
        untilMetSupported: Boolean = false,
        results: Map<Long, GoalVersionResult> = emptyMap(),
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
                        untilMetSupported = untilMetSupported,
                        standing = null,
                        results = results,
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
        // The keyboard still sliding in moves the form under the click on Save, which is then lost.
        Espresso.closeSoftKeyboard()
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

    @Test fun number_oneDay_isAlwaysOnAverage_withoutTheFlag() {
        show(number, newForm(GoalDraft(unit = PeriodUnit.Day, count = "1")))
        rule.onNodeWithTag("goalAggregate-average").assertIsNotEnabled().assertIsSelected()
        rule.onNodeWithTag("goalAggregate-sum").assertIsNotEnabled()
    }

    @Test fun number_oneDay_canBeInTotal_withTheFlag() {
        show(number, newForm(GoalDraft(value = "10", unit = PeriodUnit.Day, count = "1")), untilMetSupported = true)
        rule.onNodeWithTag("goalAggregate-average").assertIsSelected()
        rule.onNodeWithTag("goalAggregate-sum").assertIsEnabled().performClick().assertIsSelected()
        rule.onNodeWithText("At least 10.0 km in total per day").performScrollTo().assertIsDisplayed()
    }

    // --- Next period starts (T4, T5) ---

    @Test fun nextPeriodStarts_absentWithoutTheFlag() {
        show(yesNo)
        rule.onNodeWithText("Next period starts").assertDoesNotExist()
        rule.onNodeWithTag("goalWhenMet").assertDoesNotExist()
    }

    @Test fun nextPeriodStarts_describesTheChosenOne_andFollowsTheComparison() {
        show(yesNo, newForm(GoalDraft(value = "1", unit = PeriodUnit.Day, count = "10")), untilMetSupported = true)
        rule.onNodeWithTag("goalFixedSchedule").performScrollTo().assertIsSelected()
        rule.onNodeWithText("When the period ends").assertExists()
        rule.onNodeWithTag("goalWhenMet").performClick().assertIsSelected()
        rule.onNodeWithText("The day after the goal is met").assertExists()
        rule.onNodeWithText("At least 1 time within 10 days").assertExists()

        rule.onNodeWithTag("goalComparison").performScrollTo().performClick()
        rule.onNodeWithText("At most").performClick()
        rule.onNodeWithTag("goalWhenMet").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("goalFixedSchedule").assertIsSelected()
        rule.onNodeWithText("At most 1 time per 10 days").assertExists()
    }

    @Test fun whenTheGoalIsMet_fixesAggregateToInTotal_andTimesTo1PerDay() {
        show(number, newForm(GoalDraft(value = "3", aggregate = Aggregate.Average)), untilMetSupported = true)
        rule.onNodeWithTag("goalWhenMet").performScrollTo().performClick()
        rule.onNodeWithTag("goalAggregate-sum").performScrollTo().assertIsNotEnabled().assertIsSelected()
        rule.onNodeWithTag("goalAggregate-average").assertIsNotEnabled()
    }

    @Test fun whenTheGoalIsMet_perDay_timesIs1AndDisabled() {
        show(yesNo, newForm(GoalDraft(unit = PeriodUnit.Day, count = "1", untilMet = true)), untilMetSupported = true)
        rule.onNodeWithTag("goalValue").assertIsNotEnabled().assertTextContains("1")
        rule.onNodeWithTag("saveGoal").performScrollTo().assertIsEnabled()
    }

    @Test fun theSentenceComesAfterStartDate() {
        show(yesNo, untilMetSupported = true)
        val next = rule.onNodeWithTag("goalWhenMet").getUnclippedBoundsInRoot()
        val start = rule.onNodeWithTag("goalStartDate").getUnclippedBoundsInRoot()
        val sentence = rule.onNodeWithTag("goalSentence").getUnclippedBoundsInRoot()
        val save = rule.onNodeWithTag("saveGoal").getUnclippedBoundsInRoot()
        assertTrue(next.bottom < start.top)
        assertTrue(start.bottom < sentence.top)
        assertTrue(sentence.bottom < save.top)
    }

    /** T4: at the largest font size on a 360dp phone the labels wrap in full, both segments as tall. */
    @Test fun nextPeriodStarts_labelsWrapInFull_on360dpAtTheLargestFont() {
        val lines = mutableMapOf<Pair<Float, Boolean>, List<String>>()
        var scale by mutableStateOf(1f)
        var draft by mutableStateOf(GoalDraft())
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                TickdroidTheme {
                    Box(Modifier.width(360.dp)) {
                        GoalForm(
                            context = GoalFormContext(
                                yesNo, newForm(draft), emptyMap(), null, today, 1, null, false,
                                untilMetSupported = true, standing = null, results = emptyMap(),
                            ),
                            goalText = goalText, onDraftChange = { draft = it }, onSinceChange = {}, onFixChange = {}, onSave = {},
                        )
                    }
                }
            }
        }
        for (s in listOf(0.7f, 1f, 1.3f, 2f)) for (met in listOf(false, true)) {
            scale = s
            draft = GoalDraft(untilMet = met)
            rule.waitForIdle()
            for ((label, chosen) in listOf("On a fixed schedule" to !met, "When the goal is met" to met)) {
                val layouts = mutableListOf<TextLayoutResult>()
                rule.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                // Not hasVisualOverflow: its width half is true by a rounded pixel for a label that fits.
                assertFalse("$label at $s is cut", layout.didOverflowHeight)
                assertEquals("$label at $s in full", label.length, layout.getLineEnd(layout.lineCount - 1))
                assertFalse("$label at $s is ellipsized", (0 until layout.lineCount).any(layout::isLineEllipsized))
                val text = (0 until layout.lineCount).map { label.substring(layout.getLineStart(it), layout.getLineEnd(it)).trim() }
                lines[s to chosen] = lines[s to chosen].orEmpty() + text.joinToString(" / ")
            }
            val fixed = rule.onNodeWithTag("goalFixedSchedule").getUnclippedBoundsInRoot()
            val whenMet = rule.onNodeWithTag("goalWhenMet").getUnclippedBoundsInRoot()
            assertEquals((fixed.bottom - fixed.top).value, (whenMet.bottom - whenMet.top).value, 0.6f)
            // One line each at this size: as tall as the Period row, not its 48dp touch targets.
            if (s == 0.7f && !met) assertEquals(40f, (fixed.bottom - fixed.top).value, 0.6f)
        }
        lines.forEach { (key, value) -> Log.i("NextPeriodLabels", "scale ${key.first}, chosen ${key.second}: $value") }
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

    @Test fun change_anUntilMetGoal_hasRadiosOnceAPeriodWasCounted() {
        val version = current("2026-11-30").version.copy(period = GoalPeriod(PeriodType.UntilMet, PeriodUnit.Day, 10))
        val status = GoalStatus.Current(version, version.fields(yesNo)!!)
        val draft = GoalDraft(value = "5", unit = PeriodUnit.Day, count = "10", untilMet = true)
        show(
            yesNo, GoalFormState(GoalFormMode.Change, draft, today, key = "k"), current = status,
            untilMetSupported = true, results = mapOf(70L to GoalVersionResult(1, 2)),
        )
        rule.onNodeWithText("New goal from today").performScrollTo().assertIsDisplayed()
    }

    @Test fun change_noRadiosInTheFirstPeriod() {
        show(yesNo, GoalFormState(GoalFormMode.Change, GoalDraft(value = "5"), today, key = "k"), current = current("2026-12-07"))
        rule.onNodeWithTag("goalFix").assertDoesNotExist()
        rule.onNodeWithTag("goalNewFromPeriod").assertDoesNotExist()
    }
}
