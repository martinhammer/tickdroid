package com.martinhammer.tickdroid.ui.settings

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.martinhammer.tickdroid.R
import com.martinhammer.tickdroid.domain.GoalDraftField
import com.martinhammer.tickdroid.domain.GoalText
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.formatNumber
import com.martinhammer.tickdroid.ui.common.ABOUT_GOALS
import com.martinhammer.tickdroid.ui.common.CHANGE_GOAL
import com.martinhammer.tickdroid.ui.common.DELETE_GOAL
import com.martinhammer.tickdroid.ui.common.DELETE_THIS_GOAL
import com.martinhammer.tickdroid.ui.common.EARLIER_GOALS
import com.martinhammer.tickdroid.ui.common.END_GOAL
import com.martinhammer.tickdroid.ui.common.GOAL_HELP
import com.martinhammer.tickdroid.ui.common.GOAL_LABEL
import com.martinhammer.tickdroid.ui.common.GOAL_UPDATE_REQUIRED
import com.martinhammer.tickdroid.ui.common.GOAL_UPDATE_REQUIRED_TEXT
import com.martinhammer.tickdroid.ui.common.GoalStatus
import com.martinhammer.tickdroid.ui.common.HelpSheet
import com.martinhammer.tickdroid.ui.common.MaxContentWidth
import com.martinhammer.tickdroid.ui.common.NEW_GOAL
import com.martinhammer.tickdroid.ui.common.NO_ACTIVE_GOAL_EMPTY
import com.martinhammer.tickdroid.ui.common.NO_GOAL_YET_EMPTY
import com.martinhammer.tickdroid.ui.common.aboutGoalsParagraphs
import com.martinhammer.tickdroid.ui.common.rememberGoalText
import com.martinhammer.tickdroid.ui.common.rememberLocaleFirstDay
import kotlinx.coroutines.launch

/**
 * The Goal screen (D2, figures E, H, I): the track's goal, Earlier goals, and every goal change.
 * Opened from the track screen's Goal row (and, later, Today's tooltip).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalScreen(
    onBack: () -> Unit,
    viewModel: GoalViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    val untilMetSupported by viewModel.goalsUntilMet.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val goalText = rememberGoalText()
    val firstDay = state.weekStart ?: rememberLocaleFirstDay()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var showEnd by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var deletingVersion by rememberSaveable { mutableStateOf<Long?>(null) }
    var earlierOpen by rememberSaveable { mutableStateOf(false) }
    var focusField by remember { mutableStateOf<GoalDraftField?>(null) }
    val offlineToast = { Toast.makeText(context, OfflineMessage, Toast.LENGTH_SHORT).show() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is GoalEvent.Toast -> Toast.makeText(context, event.text, Toast.LENGTH_LONG).show()
                GoalEvent.DialogsClose -> {
                    showEnd = false
                    showDelete = false
                    deletingVersion = null
                }
                is GoalEvent.FocusField -> focusField = event.field
                // Saved (or unchanged): the sheet slides away, then the form goes.
                GoalEvent.FormDone -> scope.launch { sheetState.hide() }.invokeOnCompletion { viewModel.closeForm() }
            }
        }
    }

    val track = state.track
    val noGoal = state.status == GoalStatus.NoGoalYet || state.status == GoalStatus.NoActiveGoal
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(GOAL_LABEL)
                        if (track != null) {
                            Text(
                                track.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showHelp = true }) {
                        Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = "Help")
                    }
                },
            )
        },
        floatingActionButton = {
            if (state.loaded && track != null && noGoal) {
                AddTrackFab(
                    online = online,
                    onClick = { if (online) viewModel.openNew() else offlineToast() },
                    description = NEW_GOAL,
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .windowInsetsPadding(
                    WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal),
                ),
        ) {
            when {
                !state.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                }
                track == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Track not found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> GoalContent(
                    state = state,
                    track = track,
                    goalText = goalText,
                    firstDay = firstDay,
                    online = online,
                    earlierOpen = earlierOpen,
                    onToggleEarlier = { earlierOpen = !earlierOpen },
                    onChange = {
                        val current = state.status as? GoalStatus.Current
                        if (current != null) {
                            viewModel.openChange(
                                goalText.draftFrom(current.fields, track) { milli, places ->
                                    formatNumber(milli, places, locale, grouping = false)
                                },
                            )
                        }
                    },
                    onEnd = { showEnd = true },
                    onDelete = { showDelete = true },
                    onDeleteVersion = { deletingVersion = it },
                    onOfflineTap = offlineToast,
                )
            }
        }
    }

    val form = state.form
    if (form != null && track != null) {
        GoalSheet(
            sheetState = sheetState,
            onDismiss = viewModel::closeForm,
        ) {
            GoalForm(
                context = GoalFormContext(
                    track = track,
                    form = form,
                    errors = state.errors,
                    current = state.status as? GoalStatus.Current,
                    today = state.today,
                    firstDay = firstDay,
                    minSince = state.minSince,
                    saving = state.saving,
                    untilMetSupported = untilMetSupported,
                    standing = state.standing,
                    results = state.results,
                ),
                goalText = goalText,
                onDraftChange = viewModel::updateDraft,
                onSinceChange = viewModel::setSince,
                onFixChange = viewModel::setFix,
                // Left open when the connection dropped: the toast instead of saving.
                onSave = { if (online) viewModel.save(firstDay) else offlineToast() },
                focusField = focusField,
                onFocusHandled = { focusField = null },
            )
        }
    }

    val current = state.status as? GoalStatus.Current
    if (showEnd && current != null) {
        EndGoalDialog(
            text = goalText.endGoalText(current.fields.period),
            ending = state.ending,
            onConfirm = { if (online) viewModel.end() else offlineToast() },
            onDismiss = { showEnd = false },
        )
    }
    if (showDelete && current != null) {
        DeleteGoalDialog(
            text = goalText.deleteGoalText(current.fields.period),
            deleting = state.deleting,
            ending = state.ending,
            onConfirm = { if (online) viewModel.delete() else offlineToast() },
            onEndInstead = { if (online) viewModel.end() else offlineToast() },
            onDismiss = { showDelete = false },
        )
    }
    val versionId = deletingVersion
    val version = state.goal?.versions?.firstOrNull { it.serverId == versionId }
    val versionPeriod = version?.period
    val versionSince = version?.since
    if (versionId != null && versionPeriod != null && versionSince != null) {
        DeleteEarlierGoalDialog(
            text = goalText.deleteVersionText(versionSince, version.until, versionPeriod),
            deleting = state.deletingVersionId == versionId,
            onConfirm = { if (online) viewModel.deleteVersion(versionId) else offlineToast() },
            onDismiss = { deletingVersion = null },
        )
    }
    if (showHelp) {
        HelpSheet(
            title = ABOUT_GOALS,
            // "(currently Monday)" only from the server's own week start.
            paragraphs = aboutGoalsParagraphs(state.weekStart?.let(goalText::weekdayName), untilMetSupported),
            onDismiss = { showHelp = false },
        )
    }
}

/** The screen's content without the Scaffold, sheet and dialogs. Internal for UI tests. */
@Composable
internal fun GoalContent(
    state: GoalUiState,
    track: Track,
    goalText: GoalText,
    firstDay: Int,
    online: Boolean,
    earlierOpen: Boolean,
    onToggleEarlier: () -> Unit,
    onChange: () -> Unit,
    onEnd: () -> Unit,
    onDelete: () -> Unit,
    onDeleteVersion: (versionId: Long) -> Unit,
    onOfflineTap: () -> Unit,
) {
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val busy = state.ending || state.deleting
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp)
            // Room for the last row to scroll clear of the FAB.
            .padding(bottom = 72.dp),
    ) {
        val wide = Modifier.widthIn(max = MaxContentWidth).fillMaxWidth()
        Text(GOAL_HELP, style = MaterialTheme.typography.bodyMedium, color = variant)
        Spacer(Modifier.height(24.dp))

        when (val status = state.status) {
            is GoalStatus.Current -> {
                val since = status.version.since
                val details = listOfNotNull(
                    since?.let { goalText.sinceText(it, status.fields.period, firstDay) },
                    goalText.thisPeriodText(status.fields.period, state.standing?.period, state.today).ifEmpty { null },
                ).joinToString(" · ")
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = wide.testTag("currentGoal"),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                        Icon(
                            painterResource(R.drawable.ic_goal),
                            contentDescription = null,
                            tint = variant,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                goalText.goalSentence(status.fields, track),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            if (details.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(details, style = MaterialTheme.typography.bodySmall, color = variant)
                            }
                        }
                    }
                }
            }
            is GoalStatus.UpdateRequired -> Column(wide.testTag("goalUpdateRequired")) {
                Text(GOAL_UPDATE_REQUIRED, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(GOAL_UPDATE_REQUIRED_TEXT, style = MaterialTheme.typography.bodyMedium, color = variant)
            }
            GoalStatus.NoGoalYet, GoalStatus.NoActiveGoal -> Text(
                if (state.status == GoalStatus.NoGoalYet) NO_GOAL_YET_EMPTY else NO_ACTIVE_GOAL_EMPTY,
                style = MaterialTheme.typography.bodyMedium,
                color = variant,
                textAlign = TextAlign.Center,
                modifier = wide.padding(vertical = 16.dp).testTag("goalEmpty"),
            )
        }

        val earlier = state.earlier
        if (earlier.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            EarlierHeader(open = earlierOpen, onToggle = onToggleEarlier, modifier = wide)
            if (earlierOpen) {
                earlier.forEach { version ->
                    EarlierRow(
                        version = version,
                        track = track,
                        goalText = goalText,
                        result = state.results[version.serverId],
                        online = online,
                        enabled = state.deletingVersionId == null,
                        onDelete = { onDeleteVersion(version.serverId) },
                        onOfflineTap = onOfflineTap,
                        modifier = wide,
                    )
                }
            }
        }

        if (state.status is GoalStatus.Current) {
            Spacer(Modifier.height(32.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = wide) {
                OfflineGuard(online = online, onBlockedTap = onOfflineTap, modifier = Modifier.fillMaxWidth()) { enabled ->
                    FilledTonalButton(
                        onClick = onChange,
                        enabled = enabled && !busy,
                        modifier = Modifier.fillMaxWidth().testTag("changeGoal"),
                    ) { Text(CHANGE_GOAL) }
                }
                OfflineGuard(online = online, onBlockedTap = onOfflineTap, modifier = Modifier.fillMaxWidth()) { enabled ->
                    FilledTonalButton(
                        onClick = onEnd,
                        enabled = enabled && !busy,
                        modifier = Modifier.fillMaxWidth().testTag("endGoal"),
                    ) { Text(END_GOAL) }
                }
                OfflineGuard(online = online, onBlockedTap = onOfflineTap, modifier = Modifier.fillMaxWidth()) { enabled ->
                    Button(
                        onClick = onDelete,
                        enabled = enabled && !busy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("deleteGoal"),
                    ) { Text(DELETE_GOAL) }
                }
            }
        }
    }
}

/** "Earlier goals": opens and closes the list; closed on every visit. Works offline. */
@Composable
private fun EarlierHeader(open: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClickLabel = if (open) "Hide earlier goals" else "Show earlier goals", onClick = onToggle)
            .semantics(mergeDescendants = true) {
                contentDescription = EARLIER_GOALS
                stateDescription = if (open) "Expanded" else "Collapsed"
            }
            .testTag("earlierGoals"),
    ) {
        Text(
            EARLIER_GOALS,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Icon(
            if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * An earlier version: its sentence, "5 Oct 2026 to 29 Nov 2026 · 7 of 8 weeks met", and ⋮ with
 * Delete this goal. A version Tickdroid can't read says so and has no menu.
 */
@Composable
private fun EarlierRow(
    version: GoalVersion,
    track: Track,
    goalText: GoalText,
    result: com.martinhammer.tickdroid.domain.GoalVersionResult?,
    online: Boolean,
    enabled: Boolean,
    onDelete: () -> Unit,
    onOfflineTap: () -> Unit,
    modifier: Modifier,
) {
    val fields = version.fields(track)
    val since = version.since
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(vertical = 4.dp).testTag("earlier-${version.serverId}"),
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            if (fields == null || since == null) {
                Text(GOAL_UPDATE_REQUIRED, style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(goalText.goalSentence(fields, track), style = MaterialTheme.typography.bodyLarge)
                Text(
                    "${goalText.versionDatesText(since, version.until)} · ${goalText.versionResultText(result, fields.period)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (fields != null && since != null) {
            var menu by remember { mutableStateOf(false) }
            OfflineGuard(online = online, onBlockedTap = onOfflineTap) { canChange ->
                Box {
                    IconButton(
                        onClick = { menu = true },
                        enabled = canChange && enabled,
                        modifier = Modifier.testTag("earlierMenu-${version.serverId}"),
                    ) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More for this goal")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(DELETE_THIS_GOAL) },
                            onClick = {
                                menu = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}
