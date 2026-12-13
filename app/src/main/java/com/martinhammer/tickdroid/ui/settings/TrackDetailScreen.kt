package com.martinhammer.tickdroid.ui.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackColor
import com.martinhammer.tickdroid.domain.TrackPrefs
import com.martinhammer.tickdroid.ui.common.GOAL_LABEL
import com.martinhammer.tickdroid.ui.common.GoalStatus
import com.martinhammer.tickdroid.ui.common.MaxContentWidth
import com.martinhammer.tickdroid.ui.common.goalLineText
import com.martinhammer.tickdroid.ui.common.goalRowText
import com.martinhammer.tickdroid.ui.common.goalTargetInlineContent
import com.martinhammer.tickdroid.ui.common.rememberGoalText
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackDetailScreen(
    onBack: () -> Unit,
    onArchived: (serverId: Long) -> Unit = { onBack() },
    onOpenGoal: (localId: Long) -> Unit = {},
    viewModel: TrackDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val pickerState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var showRename by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var showUnit by rememberSaveable { mutableStateOf(false) }
    // The option being renamed, by place.
    var renamingPlace by rememberSaveable { mutableStateOf<Int?>(null) }
    val offlineToast = { Toast.makeText(context, OfflineMessage, Toast.LENGTH_SHORT).show() }
    val toast = { text: String -> Toast.makeText(context, text, Toast.LENGTH_LONG).show() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                TrackDetailEvent.RenameDone -> showRename = false
                // Only while this screen is the current one: if the user already pressed Back
                // during the delete, a second pop would take them off the list as well.
                TrackDetailEvent.Deleted -> if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onBack()
                is TrackDetailEvent.DeleteFailed -> {
                    showDelete = false
                    toast(event.text)
                }
                // As for Deleted: a Back pressed during the archive must not pop the list too.
                // The list then simply doesn't open its Archived row.
                is TrackDetailEvent.Archived ->
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) onArchived(event.serverId)
                is TrackDetailEvent.ArchiveFailed -> {
                    showArchive = false
                    showDelete = false
                    toast(event.text)
                }
                TrackDetailEvent.UnitDone -> showUnit = false
                TrackDetailEvent.OptionRenamed -> renamingPlace = null
                is TrackDetailEvent.Toast -> toast(event.text)
            }
        }
    }

    val track = state.track
    // The three server controls: offline they're greyed out (with the toast on tap); an
    // unsynced track or a change in flight disables them outright.
    val serverEditable = track?.serverId != null && !state.deleting && !state.archiving
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    TrackTitle(
                        name = track?.name ?: "Track",
                        showRename = track != null,
                        online = online,
                        renameEnabled = serverEditable,
                        onRename = { showRename = true },
                        onOfflineTap = offlineToast,
                    )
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
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .windowInsetsPadding(
                    WindowInsets.navigationBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Horizontal)
                )
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            when {
                !state.loaded -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                }
                track == null -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Track not found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> TrackDetailContent(
                    track = track,
                    prefs = state.prefs,
                    online = online,
                    serverEditable = serverEditable,
                    pendingPrivate = state.pendingPrivate,
                    onPrivateChange = { if (online) viewModel.setPrivate(it) else offlineToast() },
                    onColorKeyChange = viewModel::setColorKey,
                    onEmojiChange = viewModel::setEmoji,
                    onMoreEmojis = { showPicker = true },
                    onDelete = { showDelete = true },
                    archiveSupported = state.archiveSupported,
                    onArchive = { showArchive = true },
                    onOfflineTap = offlineToast,
                    goal = state.goal,
                    onOpenGoal = { onOpenGoal(track.localId) },
                    typeSettings = state.typeSettings,
                    typeActions = TypeSettingsActions(
                        onChangeUnit = { if (online) showUnit = true else offlineToast() },
                        onDecimalPlacesChange = { if (online) viewModel.setDecimalPlaces(it) else offlineToast() },
                        onAllowNegativeChange = { if (online) viewModel.setAllowNegative(it) else offlineToast() },
                        onRenameOption = { if (online) renamingPlace = it else offlineToast() },
                        onOrderedScaleChange = { if (online) viewModel.setOrderedScale(it) else offlineToast() },
                        onCellLabelChange = viewModel::setCellLabel,
                    ),
                )
            }
        }
    }

    if (showRename && track != null) {
        RenameTrackDialog(
            currentName = track.name,
            saving = state.renaming,
            onSave = { if (online) viewModel.rename(it) else offlineToast() },
            onDismiss = { showRename = false },
        )
    }
    if (showUnit && track != null) {
        ChangeUnitDialog(
            currentUnit = track.unit.orEmpty(),
            saving = state.savingUnit,
            onSave = { if (online) viewModel.setUnit(it) else offlineToast() },
            onDismiss = { showUnit = false },
        )
    }
    val place = renamingPlace
    if (place != null && track != null) {
        RenameOptionDialog(
            place = place,
            currentLabel = track.options.getOrNull(place - 1).orEmpty(),
            saving = state.renamingOption == place,
            onSave = { if (online) viewModel.renameOption(place, it) else offlineToast() },
            onDismiss = { renamingPlace = null },
        )
    }
    if (showDelete && track != null) {
        DeleteTrackDialog(
            name = track.name,
            deleting = state.deleting,
            onConfirm = { if (online) viewModel.delete() else offlineToast() },
            onDismiss = { showDelete = false },
            onArchiveInstead = if (state.archiveSupported) {
                { if (online) viewModel.archive() else offlineToast() }
            } else {
                null
            },
            archiving = state.archiving,
        )
    }
    if (showArchive && track != null) {
        ArchiveTrackDialog(
            name = track.name,
            archiving = state.archiving,
            onConfirm = { if (online) viewModel.archive() else offlineToast() },
            onDismiss = { showArchive = false },
        )
    }
    if (showPicker) {
        val close = { scope.launch { pickerState.hide() }.invokeOnCompletion { showPicker = false } }
        EmojiPickerSheet(
            sheetState = pickerState,
            onPick = {
                viewModel.setEmoji(it)
                close()
            },
            onDismiss = { showPicker = false },
        )
    }
    if (showHelp) {
        TracksHelpSheet(archiveSupported = state.archiveSupported, onDismiss = { showHelp = false })
    }
}

/**
 * The track's name with the rename pencil right after it: the name gives way (ellipsized), so the
 * pencil follows a short name and stays visible after a long one.
 */
@Composable
internal fun TrackTitle(
    name: String,
    showRename: Boolean,
    online: Boolean,
    renameEnabled: Boolean,
    onRename: () -> Unit,
    onOfflineTap: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (showRename) {
            OfflineGuard(online = online, onBlockedTap = onOfflineTap) { enabled ->
                IconButton(
                    onClick = onRename,
                    enabled = enabled && renameEnabled,
                    colors = IconButtonDefaults.iconButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Icon(
                        Icons.Outlined.Edit,
                        contentDescription = "Rename track",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun TrackDetailContent(
    track: Track,
    prefs: TrackPrefs,
    online: Boolean,
    serverEditable: Boolean,
    pendingPrivate: Boolean?,
    onPrivateChange: (Boolean) -> Unit,
    onColorKeyChange: (String?) -> Unit,
    onEmojiChange: (String?) -> Unit,
    onMoreEmojis: () -> Unit,
    onDelete: () -> Unit,
    onOfflineTap: () -> Unit,
    archiveSupported: Boolean = false,
    onArchive: () -> Unit = {},
    typeSettings: TypeSettingsState = TypeSettingsState(),
    typeActions: TypeSettingsActions = TypeSettingsActions(),
    goal: GoalStatus? = null,
    onOpenGoal: () -> Unit = {},
) {
    val unsynced = track.serverId == null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        TrackPreviewHeader(track = track, prefs = prefs)
        Spacer(Modifier.height(24.dp))

        if (unsynced) {
            Text(
                text = "This track hasn't synced with the server yet. Customizations are disabled until it does.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(16.dp))
        }

        // Saves straight away: the switch moves at once and stays disabled until the server
        // answers; on failure it moves back (Room still has the old value).
        OfflineGuard(online = online, onBlockedTap = onOfflineTap) { enabled ->
            ToggleRow(
                label = "Private",
                checked = pendingPrivate ?: track.private,
                onCheckedChange = onPrivateChange,
                enabled = enabled && serverEditable && pendingPrivate == null,
            )
        }
        Spacer(Modifier.height(24.dp))

        if (track.entersValue && !track.awaitingSync) {
            TypeSettingsSection(
                track = track,
                prefs = prefs,
                online = online,
                serverEditable = serverEditable,
                pending = typeSettings,
                actions = typeActions,
                onOfflineTap = onOfflineTap,
            )
            Spacer(Modifier.height(24.dp))
        }

        SectionLabel(label = "Custom colour", subtitle = "Set custom track colour. Scroll for more options.")
        Spacer(Modifier.height(12.dp))
        ColorPicker(
            selected = TrackColor.fromKey(prefs.colorKey),
            enabled = !unsynced,
            defaultColor = "Default",
            onSelect = { onColorKeyChange(it?.key) },
        )
        Spacer(Modifier.height(24.dp))

        SectionLabel(label = "Icon", subtitle = "Set icon for the track. Scroll for presets or select your own.")
        Spacer(Modifier.height(12.dp))
        TrackIconRow(
            trackName = track.name,
            current = prefs.emoji,
            enabled = !unsynced,
            onSelect = onEmojiChange,
            onMore = onMoreEmojis,
        )
        Spacer(Modifier.height(24.dp))

        // After the phone-only colour and icon, just above Archive and Delete, as the web's tab
        // order (Details, then Goal; 13 Dec). Also while the track awaits its first sync
        // (decision 10l), and offline: the screen shows the goal, greyed changes.
        if (goal != null) {
            GoalRow(track = track, status = goal, onClick = onOpenGoal)
        }
        Spacer(Modifier.height(24.dp))

        if (archiveSupported) {
            // The same full-width shape as Delete, in the theme's neutral tonal colours: nothing
            // is lost by archiving.
            OfflineGuard(
                online = online,
                onBlockedTap = onOfflineTap,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = MaxContentWidth)
                    .fillMaxWidth(),
            ) { enabled ->
                FilledTonalButton(
                    onClick = onArchive,
                    enabled = enabled && serverEditable,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Archive track")
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        // Styled like Account's "Log out".
        OfflineGuard(
            online = online,
            onBlockedTap = onOfflineTap,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = MaxContentWidth)
                .fillMaxWidth(),
        ) { enabled ->
            Button(
                onClick = onDelete,
                enabled = enabled && serverEditable,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Delete track")
            }
        }
    }
}

/**
 * "Goal" with the goal under it (figure D, G1): the target and the sentence, "No goal yet", "No
 * active goal" or "Goal: Tickdroid update required", and a chevron. Opens the Goal screen.
 */
@Composable
private fun GoalRow(track: Track, status: GoalStatus, onClick: () -> Unit) {
    val goalText = rememberGoalText()
    val words = goalRowText(status, track, goalText)
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .widthIn(max = MaxContentWidth)
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = "$GOAL_LABEL, $words"
                role = Role.Button
                onClick(label = "open the goal") { onClick(); true }
                // Inside: clearAndSetSemantics would clear a testTag that came after it.
                testTag = "goalRow"
            }
            .padding(vertical = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(GOAL_LABEL, style = MaterialTheme.typography.bodyLarge)
            val line = goalLineText(status, track, goalText)
            if (line != null) {
                Text(
                    line,
                    inlineContent = goalTargetInlineContent(variant),
                    style = MaterialTheme.typography.bodyMedium,
                    color = variant,
                )
            } else {
                Text(words, style = MaterialTheme.typography.bodyMedium, color = variant)
            }
        }
        Spacer(Modifier.width(16.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = variant,
        )
    }
}

@Composable
private fun TrackPreviewHeader(track: Track, prefs: TrackPrefs) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PreviewBadge(track = track, prefs = prefs)
        Text(
            text = trackTypeLabel(track.type),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PreviewBadge(track: Track, prefs: TrackPrefs) {
    val customColor = TrackColor.fromKey(prefs.colorKey)
    val container = customColor?.container ?: MaterialTheme.colorScheme.primaryContainer
    val onContainer = customColor?.onContainer ?: MaterialTheme.colorScheme.onPrimaryContainer
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        if (prefs.emoji != null) {
            Text(
                text = prefs.emoji,
                style = MaterialTheme.typography.headlineSmall,
            )
        } else {
            Text(
                text = track.name.take(2).uppercase(),
                color = onContainer,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ColorPicker(
    selected: TrackColor?,
    enabled: Boolean,
    defaultColor: String,
    onSelect: (TrackColor?) -> Unit,
) {
    val state = rememberLazyListState()
    val colors = TrackColor.values().toList()
    OpeningScroll(
        state = state,
        selected = selected?.let { colors.indexOf(it) + 1 } ?: 0,
        itemSize = IconCircleSize,
        gap = IconCircleGap,
    )
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().edgeFade(state),
        horizontalArrangement = Arrangement.spacedBy(IconCircleGap),
    ) {
        item {
            DefaultSwatch(
                label = defaultColor,
                isSelected = selected == null,
                enabled = enabled,
                onClick = { onSelect(null) },
            )
        }
        items(items = colors, key = { it.key }) { color ->
            ColorSwatch(
                color = color,
                isSelected = selected == color,
                enabled = enabled,
                onClick = { onSelect(color) },
            )
        }
    }
}

@Composable
private fun ColorSwatch(
    color: TrackColor,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val ringColor = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(color.container)
            .let { if (isSelected) it.border(2.dp, ringColor, CircleShape) else it }
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (isSelected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = color.onContainer,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun DefaultSwatch(
    label: String,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val ringColor = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .let { if (isSelected) it.border(2.dp, ringColor, CircleShape) else it }
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (isSelected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        } else {
            Text(
                text = "—",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
