package com.martinhammer.tickdroid.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SheetState
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.martinhammer.tickdroid.domain.Aggregate
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.GoalDraft
import com.martinhammer.tickdroid.domain.GoalDraftField
import com.martinhammer.tickdroid.domain.GoalStanding
import com.martinhammer.tickdroid.domain.GoalText
import com.martinhammer.tickdroid.domain.GoalVersionResult
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackType
import com.martinhammer.tickdroid.domain.draftMissing
import com.martinhammer.tickdroid.domain.draftPeriod
import com.martinhammer.tickdroid.domain.hasFinishedPeriod
import com.martinhammer.tickdroid.ui.common.ADD_GOAL
import com.martinhammer.tickdroid.ui.common.CHANGE_GOAL
import com.martinhammer.tickdroid.ui.common.CURRENT_GOAL
import com.martinhammer.tickdroid.ui.common.ENTER_A_NUMBER
import com.martinhammer.tickdroid.ui.common.FIX_THIS_GOAL
import com.martinhammer.tickdroid.ui.common.GoalStatus
import com.martinhammer.tickdroid.ui.common.MaxContentWidth
import com.martinhammer.tickdroid.ui.common.NEW_GOAL
import com.martinhammer.tickdroid.ui.common.NEXT_PERIOD_STARTS
import com.martinhammer.tickdroid.ui.common.ON_A_FIXED_SCHEDULE
import com.martinhammer.tickdroid.ui.common.ON_A_FIXED_SCHEDULE_TEXT
import com.martinhammer.tickdroid.ui.common.WHEN_THE_GOAL_IS_MET
import com.martinhammer.tickdroid.ui.common.WHEN_THE_GOAL_IS_MET_TEXT
import com.martinhammer.tickdroid.ui.common.fixGoalOptionText
import com.martinhammer.tickdroid.ui.entry.PlaceCircle
import com.martinhammer.tickdroid.ui.entry.SignedNumberInput
import com.martinhammer.tickdroid.ui.entry.numberFieldChange
import com.martinhammer.tickdroid.widget.SegmentLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * New goal and Change goal (D3, figures F and F2), built as New track: one column, every field
 * full width with its label above it, no Cancel (swipe down or tap outside). On failure it stays
 * open with what was typed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalSheet(
    sheetState: SheetState,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, modifier = Modifier.testTag("goalSheet")) {
        content()
    }
}

/** What the form needs besides the draft, so the UI tests can draw it without a ViewModel. */
internal class GoalFormContext(
    val track: Track,
    val form: GoalFormState,
    val errors: Map<GoalDraftField, String>,
    /** Change goal: the goal being changed. */
    val current: GoalStatus.Current?,
    val today: LocalDate,
    /** The week start in use: the server's, else the phone's (decision 10b). */
    val firstDay: Int,
    /** New goal after End goal: the earliest Start date. */
    val minSince: LocalDate?,
    val saving: Boolean,
    /** The server has `goalsUntilMet`: Next period starts shows, and a 1-day Number goal can be in total. */
    val untilMetSupported: Boolean,
    /** Change goal: the current version's standing and counts, which know an untilMet goal's periods. */
    val standing: GoalStanding?,
    val results: Map<Long, GoalVersionResult>,
)

@Composable
internal fun GoalForm(
    context: GoalFormContext,
    goalText: GoalText,
    onDraftChange: (GoalDraft) -> Unit,
    onSinceChange: (LocalDate) -> Unit,
    onFixChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    focusField: GoalDraftField? = null,
    onFocusHandled: () -> Unit = {},
) {
    val track = context.track
    val form = context.form
    val draft = form.draft
    val errors = context.errors
    val change = form.mode == GoalFormMode.Change
    val isCount = track.type == TrackType.YesNo || track.type == TrackType.Choice
    val requesters = remember { GoalDraftField.entries.associateWith { FocusRequester() } }
    LaunchedEffect(focusField) {
        if (focusField != null) {
            requesters.getValue(focusField).requestFocus()
            onFocusHandled()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
    ) {
        val fieldWidth = Modifier.widthIn(max = MaxContentWidth).fillMaxWidth()
        Text(if (change) CHANGE_GOAL else NEW_GOAL, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(24.dp))

        val current = context.current
        if (change && current != null) {
            val since = current.version.since
            val sentence = goalText.goalSentence(current.fields, track)
            SentenceCard(
                label = CURRENT_GOAL,
                text = if (since != null) "$sentence · since ${goalText.shortDate(since)}" else sentence,
                container = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = fieldWidth.testTag("currentGoalCard"),
            )
            Spacer(Modifier.height(24.dp))
        }

        if (track.type == TrackType.Choice) {
            SectionLabel(label = "Options")
            Spacer(Modifier.height(8.dp))
            OptionsField(
                track = track,
                options = draft.options,
                onChange = { onDraftChange(draft.copy(options = it)) },
                error = errors[GoalDraftField.Options],
                modifier = fieldWidth.focusRequester(requesters.getValue(GoalDraftField.Options)),
            )
            Spacer(Modifier.height(16.dp))
        }

        if (track.type == TrackType.Number) {
            SectionLabel(label = "Aggregate")
            Spacer(Modifier.height(12.dp))
            // Every 1 day starts On average and keeps its own choice; a server without untilMet
            // goals refuses a day in total, so there both segments are disabled (row 10a). A goal
            // that waits until it's met is always In total.
            val shown = draft.shownAggregate
            val canChoose = !draft.untilMet && (!draft.isOneDay || context.untilMetSupported)
            val choices = listOf(Aggregate.Sum to "In total", Aggregate.Average to "On average")
            SingleChoiceSegmentedButtonRow(
                modifier = fieldWidth.focusRequester(requesters.getValue(GoalDraftField.Aggregate)).focusGroup(),
            ) {
                choices.forEachIndexed { index, (value, text) ->
                    SegmentedButton(
                        selected = shown == value,
                        onClick = { onDraftChange(draft.withAggregate(value)) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = choices.size),
                        enabled = canChoose,
                        modifier = Modifier.testTag("goalAggregate-${value.wire}"),
                    ) {
                        SegmentLabel(text, besideCheckMark = shown == value)
                    }
                }
            }
            errors[GoalDraftField.Aggregate]?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(16.dp))
        }

        SectionLabel(label = "Comparison")
        Spacer(Modifier.height(8.dp))
        DropdownField(
            value = comparisonLabel(draft.comparison),
            choices = Comparison.entries.map { it to comparisonLabel(it) },
            onSelect = { onDraftChange(draft.withComparison(it)) },
            error = errors[GoalDraftField.Comparison],
            modifier = fieldWidth.focusRequester(requesters.getValue(GoalDraftField.Comparison)).testTag("goalComparison"),
        )
        Spacer(Modifier.height(16.dp))

        val between = draft.comparison == Comparison.Between
        val unit = track.unit?.takeIf { track.type == TrackType.Number && it.isNotBlank() }
        fun label(word: String) = if (unit != null) "$word ($unit)" else word
        val valueFields = if (between) {
            listOf(GoalDraftField.Value to label("From"), GoalDraftField.Value2 to label("To"))
        } else {
            listOf(GoalDraftField.Value to if (isCount) "Times" else label("Value"))
        }
        valueFields.forEach { (field, text) ->
            val value = if (field == GoalDraftField.Value) draft.shownValue(track) else draft.value2
            val set = { new: String ->
                onDraftChange(if (field == GoalDraftField.Value) draft.copy(value = new) else draft.copy(value2 = new))
            }
            SectionLabel(label = text)
            Spacer(Modifier.height(8.dp))
            val modifier = fieldWidth
                .focusRequester(requesters.getValue(field))
                .testTag(if (field == GoalDraftField.Value) "goalValue" else "goalValue2")
            when {
                // A 1-day Yes/No or Choice goal: a day has it or not (row 10a).
                // Within a day, a tick can only be wanted once.
                isCount && draft.isOneDay -> DropdownField(
                    value = value.ifBlank { "" },
                    choices = listOf("1" to "1", "0" to "0"),
                    onSelect = set,
                    enabled = !draft.timesFixed(track),
                    error = errors[field],
                    modifier = modifier,
                )
                track.type == TrackType.Number -> DecimalField(
                    text = value,
                    onChange = set,
                    allowNegative = track.allowNegative == true,
                    error = errors[field],
                    modifier = modifier,
                )
                else -> WholeNumberField(text = value, onChange = set, error = errors[field], modifier = modifier)
            }
            Spacer(Modifier.height(16.dp))
        }

        SectionLabel(label = "Every")
        Spacer(Modifier.height(8.dp))
        WholeNumberField(
            text = draft.count,
            onChange = { onDraftChange(draft.copy(count = it)) },
            error = errors[GoalDraftField.Count],
            modifier = fieldWidth.focusRequester(requesters.getValue(GoalDraftField.Count)).testTag("goalCount"),
        )
        Spacer(Modifier.height(16.dp))

        SectionLabel(label = "Period")
        Spacer(Modifier.height(12.dp))
        val units = listOf(PeriodUnit.Day to "Days", PeriodUnit.Week to "Weeks", PeriodUnit.Month to "Months")
        SingleChoiceSegmentedButtonRow(modifier = fieldWidth) {
            units.forEachIndexed { index, (value, text) ->
                SegmentedButton(
                    selected = draft.unit == value,
                    onClick = { onDraftChange(draft.copy(unit = value)) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = units.size),
                    modifier = Modifier.testTag("goalUnit-${value.wire}"),
                ) {
                    SegmentLabel(text, besideCheckMark = draft.unit == value)
                }
            }
        }
        if (context.untilMetSupported) {
            Spacer(Modifier.height(16.dp))
            SectionLabel(label = NEXT_PERIOD_STARTS)
            Spacer(Modifier.height(12.dp))
            NextPeriodField(draft = draft, onDraftChange = onDraftChange, modifier = fieldWidth)
        }
        Spacer(Modifier.height(24.dp))

        val period = draftPeriod(draft)
        if (!change) {
            SectionLabel(label = "Start date")
            Spacer(Modifier.height(8.dp))
            StartDateField(
                since = form.since,
                text = goalText.shortDate(form.since),
                hint = period?.let { goalText.startDateHint(form.since, it, context.today, context.firstDay) }.orEmpty(),
                today = context.today,
                minSince = context.minSince,
                onChange = onSinceChange,
                modifier = fieldWidth.testTag("goalStartDate"),
            )
            Spacer(Modifier.height(24.dp))
        }

        // After every field it words, so nothing below it changes it (the web's order, T5).
        SentenceCard(
            label = if (change) NEW_GOAL else null,
            text = goalText.draftSentence(draft, track),
            container = MaterialTheme.colorScheme.secondaryContainer,
            modifier = fieldWidth.testTag("goalSentence"),
        )
        Spacer(Modifier.height(24.dp))

        val currentSince = current?.version?.since
        if (change && current != null && currentSince != null &&
            hasFinishedPeriod(
                current.fields.period, currentSince, context.today, context.firstDay, context.results[current.version.serverId],
            )
        ) {
            val next = period ?: current.fields.period
            ChangeKindRow(
                selected = form.fix,
                title = FIX_THIS_GOAL,
                text = fixGoalOptionText(goalText.shortDate(currentSince)),
                onClick = { onFixChange(true) },
                modifier = fieldWidth.testTag("goalFix"),
            )
            ChangeKindRow(
                selected = !form.fix,
                title = goalText.newGoalOptionLabel(next, current.fields.period),
                text = goalText.newGoalOptionText(
                    current.fields.period, currentSince, next, context.today, context.firstDay, context.standing,
                ),
                onClick = { onFixChange(false) },
                modifier = fieldWidth.testTag("goalNewFromPeriod"),
            )
            Spacer(Modifier.height(16.dp))
        }

        Button(
            onClick = onSave,
            enabled = !draftMissing(draft, track) && !context.saving,
            modifier = fieldWidth.testTag("saveGoal"),
        ) {
            if (context.saving) ButtonSpinner() else Text(if (change) "Save" else ADD_GOAL)
        }
    }
}

/**
 * Next period starts (T4): two segments, the chosen one's description under them. Only At least and
 * Exactly can wait until they're met. The labels wrap rather than shrink or shorten, so both
 * segments take the taller one's height: [IntrinsicSize.Min] and `fillMaxHeight`. That would also
 * stretch a one-line row to the 48dp its touch targets reserve, taller than the Period row above
 * it, so the space is reserved as padding instead (a tap still counts 48dp tall: Compose extends
 * small targets itself).
 */
@Composable
private fun NextPeriodField(draft: GoalDraft, onDraftChange: (GoalDraft) -> Unit, modifier: Modifier) {
    val choices = listOf(false to ON_A_FIXED_SCHEDULE, true to WHEN_THE_GOAL_IS_MET)
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        SingleChoiceSegmentedButtonRow(modifier = modifier.height(IntrinsicSize.Min)) {
            choices.forEachIndexed { index, (value, text) ->
                SegmentedButton(
                    selected = draft.untilMet == value,
                    onClick = { onDraftChange(draft.withUntilMet(value)) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = choices.size),
                    enabled = !value || draft.canWait,
                    modifier = Modifier.fillMaxHeight().padding(vertical = 4.dp).testTag(if (value) "goalWhenMet" else "goalFixedSchedule"),
                ) {
                    SegmentLabel(text, besideCheckMark = draft.untilMet == value, wrap = true)
                }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    Text(
        if (draft.untilMet) WHEN_THE_GOAL_IS_MET_TEXT else ON_A_FIXED_SCHEDULE_TEXT,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("goalNextPeriodText"),
    )
}

internal fun comparisonLabel(comparison: Comparison): String = when (comparison) {
    Comparison.AtLeast -> "At least"
    Comparison.AtMost -> "At most"
    Comparison.Exactly -> "Exactly"
    Comparison.Between -> "Between"
}

/** A goal's sentence in a filled card, with a small label above it on Change goal. */
@Composable
private fun SentenceCard(label: String?, text: String, container: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Card(colors = CardDefaults.cardColors(containerColor = container), modifier = modifier) {
        Column(Modifier.padding(16.dp)) {
            if (label != null) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
            }
            Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
    }
}

/** A read-only field opening a menu, as Decimal places. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> DropdownField(
    value: String,
    choices: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier,
    error: String? = null,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded && enabled, onExpandedChange = { expanded = it && enabled }) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled),
        )
        ExposedDropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            choices.forEach { (choice, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelect(choice)
                        expanded = false
                    },
                )
            }
        }
    }
}

/** Times, a Counter's value and Every: the number pad (`KeyboardType.Number`), end-aligned. */
@Composable
private fun WholeNumberField(text: String, onChange: (String) -> Unit, error: String?, modifier: Modifier) {
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text(ENTER_A_NUMBER, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth()) },
        textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.End),
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
        modifier = modifier,
    )
}

/**
 * A Number track's value, as the Number card's field: the decimal pad, the minus key only where
 * negatives are allowed (N&C row 11i), typed text through [numberFieldChange].
 */
@Composable
private fun DecimalField(text: String, onChange: (String) -> Unit, allowNegative: Boolean, error: String?, modifier: Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    var field by remember { mutableStateOf(TextFieldValue(text)) }
    // Follows the draft when it changes from outside (a restore after rotation).
    if (field.text != text) field = TextFieldValue(text)
    SignedNumberInput(enabled = allowNegative) {
        OutlinedTextField(
            value = field,
            onValueChange = {
                field = numberFieldChange(field, it, locale)
                if (field.text != text) onChange(field.text)
            },
            singleLine = true,
            placeholder = { Text(ENTER_A_NUMBER, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth()) },
            textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.End),
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            modifier = modifier,
        )
    }
}

/**
 * A Choice goal's options (D8g): the chosen ones by place and label ("1 Excited, 2 Happy"), or
 * "5 options" when that doesn't fit on one line; a tap opens the multi-choice dialog.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionsField(
    track: Track,
    options: List<Int>,
    onChange: (List<Int>) -> Unit,
    error: String?,
    modifier: Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val chosen = options.sorted()
    val full = chosen.joinToString(", ") { "$it ${track.options.getOrNull(it - 1).orEmpty()}".trim() }
    val short = if (chosen.size == 1) "1 option" else "${chosen.size} options"
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        // The field's text area: its width less the 16dp paddings and the 48dp arrow.
        val available = with(density) { (maxWidth - 16.dp - 48.dp).roundToPx() }.coerceAtLeast(0)
        val fits = full.isEmpty() ||
            !measurer.measure(full, style, maxLines = 1, constraints = Constraints(maxWidth = available)).hasVisualOverflow
        Box {
            OutlinedTextField(
                value = if (fits) full else short,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
                modifier = Modifier.fillMaxWidth().testTag("goalOptions"),
            )
            // A read-only field takes no taps of its own: the overlay opens the dialog.
            Box(
                Modifier
                    .matchParentSize()
                    .clickable(onClickLabel = "Choose options", role = Role.Button) { open = true },
            )
        }
    }
    if (open) {
        OptionsDialog(
            track = track,
            selected = chosen,
            onConfirm = {
                onChange(it)
                open = false
            },
            onDismiss = { open = false },
        )
    }
}

/** "Options": every option in place order, each a checkbox row as the Choice sheet's; Cancel and OK. */
@Composable
internal fun OptionsDialog(
    track: Track,
    selected: List<Int>,
    onConfirm: (List<Int>) -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf(selected.toIntArray()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Options") },
        text = {
            LazyColumn(Modifier.testTag("goalOptionsList")) {
                itemsIndexed(track.options) { index, label ->
                    val place = index + 1
                    val checked = place in chosen
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(value = checked, role = Role.Checkbox) {
                                chosen = if (it) (chosen.toList() + place).sorted().toIntArray() else chosen.filter { p -> p != place }.toIntArray()
                            }
                            .testTag("goalOption-$place"),
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Spacer(Modifier.width(12.dp))
                        PlaceCircle(place)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(chosen.toList().sorted()) }, modifier = Modifier.testTag("goalOptionsOk")) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/**
 * Start date (D8f): a read-only field with a calendar icon opening Material's date picker, which
 * refuses days after [today] and, after End goal, days before [minSince]. Its hint underneath.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartDateField(
    since: LocalDate,
    text: String,
    hint: String,
    today: LocalDate,
    minSince: LocalDate?,
    onChange: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(
            value = text,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            supportingText = if (hint.isEmpty()) null else ({ Text(hint) }),
            trailingIcon = {
                IconButton(onClick = { open = true }) {
                    Icon(Icons.Outlined.CalendarToday, contentDescription = "Choose start date")
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        // The whole field opens the picker, not only its icon.
        Box(
            Modifier
                .matchParentSize()
                .clickable(onClickLabel = "Choose start date", role = Role.Button) { open = true },
        )
    }
    if (open) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = since.toUtcMillis(),
            selectableDates = startDates(today, minSince),
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { onChange(utcMillisToDate(it)) }
                        open = false
                    },
                    modifier = Modifier.testTag("startDateOk"),
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/** The days Start date can take: today and earlier, and not before [minSince] (after End goal). */
@OptIn(ExperimentalMaterial3Api::class)
internal fun startDates(today: LocalDate, minSince: LocalDate?): SelectableDates = object : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
        val day = utcMillisToDate(utcTimeMillis)
        return !day.isAfter(today) && (minSince == null || !day.isBefore(minSince))
    }

    override fun isSelectableYear(year: Int): Boolean = year <= today.year && (minSince == null || year >= minSince.year)
}

// The date picker works in UTC midnights.
private fun LocalDate.toUtcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun utcMillisToDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/** One of Change goal's two radio rows, with the web's line under its title. */
@Composable
private fun ChangeKindRow(selected: Boolean, title: String, text: String, onClick: () -> Unit, modifier: Modifier) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = modifier
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
