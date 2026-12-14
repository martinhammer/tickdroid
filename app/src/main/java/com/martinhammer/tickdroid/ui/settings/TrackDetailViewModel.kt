package com.martinhammer.tickdroid.ui.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.martinhammer.tickdroid.data.network.NetworkMonitor
import com.martinhammer.tickdroid.data.repository.GoalRepository
import com.martinhammer.tickdroid.data.repository.TrackPrefsRepository
import com.martinhammer.tickdroid.data.repository.TrackRepository
import com.martinhammer.tickdroid.data.sync.ServerFeatures
import com.martinhammer.tickdroid.data.sync.TrackChange
import com.martinhammer.tickdroid.data.sync.TrackEditor
import com.martinhammer.tickdroid.data.sync.cleanUnit
import com.martinhammer.tickdroid.data.time.Clock
import com.martinhammer.tickdroid.domain.CellLabel
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackPrefs
import com.martinhammer.tickdroid.domain.cleanTrackName
import com.martinhammer.tickdroid.ui.common.GoalStatus
import com.martinhammer.tickdroid.ui.common.goalStatusOf
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

data class TrackDetailUiState(
    val track: Track? = null,
    val prefs: TrackPrefs = TrackPrefs(),
    val loaded: Boolean = false,
    /** The Private switch's position while a change is out; null when none is. */
    val pendingPrivate: Boolean? = null,
    val renaming: Boolean = false,
    val deleting: Boolean = false,
    /** An archive is on its way (or done and the screen is leaving). */
    val archiving: Boolean = false,
    /** The server can archive: "Archive track" and "Archive instead" are offered. */
    val archiveSupported: Boolean = false,
    /** A Number's or Choice's settings while a change is out (each null when none is). */
    val typeSettings: TypeSettingsState = TypeSettingsState(),
    /** "Change unit" is saving: its Save shows a spinner. */
    val savingUnit: Boolean = false,
    /** The option whose rename is saving, by place. */
    val renamingOption: Int? = null,
    /** The track's goal for the Goal row; null without the server's `goals` flag (no row). */
    val goal: GoalStatus? = null,
)

/** What the Number or Choice settings show while a change is on its way (as `pendingPrivate`). */
data class TypeSettingsState(
    val pendingDecimalPlaces: Int? = null,
    val pendingAllowNegative: Boolean? = null,
    val pendingOrderedScale: Boolean? = null,
)

sealed interface TrackDetailEvent {
    /** The rename dialog closes. */
    data object RenameDone : TrackDetailEvent

    /** The screen goes back to the list. */
    data object Deleted : TrackDetailEvent

    /** The delete dialog closes and the toast shows. */
    data class DeleteFailed(val text: String) : TrackDetailEvent

    /** The screen goes back to the list, which opens its Archived row and scrolls to the track. */
    data class Archived(val serverId: Long) : TrackDetailEvent

    /** Whichever dialog archived (the archive confirm, or the delete confirm) closes; toast. */
    data class ArchiveFailed(val text: String) : TrackDetailEvent

    /** "Change unit" closes. */
    data object UnitDone : TrackDetailEvent

    /** "Rename option" closes. */
    data object OptionRenamed : TrackDetailEvent
    data class Toast(val text: String) : TrackDetailEvent
}

@HiltViewModel
class TrackDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    trackRepository: TrackRepository,
    private val prefsRepository: TrackPrefsRepository,
    networkMonitor: NetworkMonitor,
    private val trackEditor: TrackEditor,
    serverFeatures: ServerFeatures,
    goalRepository: GoalRepository,
    private val clock: Clock,
) : ViewModel() {

    private val localId: Long = checkNotNull(savedStateHandle["localId"]) {
        "localId nav arg missing"
    }

    private data class Busy(
        val pendingPrivate: Boolean? = null,
        val renaming: Boolean = false,
        val deleting: Boolean = false,
        val deleted: Boolean = false,
        val archiving: Boolean = false,
        val archived: Boolean = false,
        val type: TypeSettingsState = TypeSettingsState(),
        val savingUnit: Boolean = false,
        val renamingOption: Int? = null,
    ) {
        /** This screen's own delete or archive is running, or done and the screen is leaving. */
        val leaving: Boolean get() = deleting || deleted || archiving || archived
    }

    private val busy = MutableStateFlow(Busy())

    // The last active track (and its prefs) seen in Room. While this screen's own delete or
    // archive runs, and after it until the back navigation, the screen keeps showing them: the
    // re-read removes the row (and sweeps its prefs) or marks it archived before the screen
    // leaves, and must not flash "Track not found." or a colourless badge.
    private var lastTrack: Track? = null
    private var lastPrefs: TrackPrefs = TrackPrefs()

    // Every track, archived included, so the screen still finds its track at the moment it
    // becomes archived and can hold the last active state (above).
    val state: StateFlow<TrackDetailUiState> = combine(
        trackRepository.observeAllTracks(),
        prefsRepository.observeAll(),
        busy,
        serverFeatures.archivedTracks,
        combine(serverFeatures.goals, goalRepository.observeGoals()) { flag, goals -> if (flag) goals else null },
    ) { tracks, prefsByServerId, busy, archiveSupported, goals ->
        val found = tracks.firstOrNull { it.localId == localId }
        // An archived track has no track screen: archived elsewhere, it reads "Track not found.",
        // like a track deleted elsewhere.
        val live = found?.takeUnless { it.archived }
        val keepLast = live == null && busy.leaving
        val track = if (keepLast) lastTrack else live
        val prefs = if (keepLast) lastPrefs else live?.serverId?.let { prefsByServerId[it] } ?: TrackPrefs()
        if (live != null) {
            lastTrack = live
            lastPrefs = prefs
        }
        TrackDetailUiState(
            track = track,
            prefs = prefs,
            loaded = true,
            pendingPrivate = busy.pendingPrivate,
            renaming = busy.renaming,
            deleting = busy.deleting || busy.deleted,
            archiving = busy.archiving || busy.archived,
            archiveSupported = archiveSupported,
            typeSettings = busy.type,
            savingUnit = busy.savingUnit,
            renamingOption = busy.renamingOption,
            goal = if (goals != null && track != null) goalStatusOf(goals[track.localId], track, clock.today()) else null,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TrackDetailUiState(),
    )

    val online: StateFlow<Boolean> = networkMonitor.isOnline
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initialValue = true)

    private val _events = Channel<TrackDetailEvent>(Channel.BUFFERED)
    val events: Flow<TrackDetailEvent> = _events.receiveAsFlow()

    fun setColorKey(colorKey: String?) {
        val serverId = state.value.track?.serverId ?: return
        viewModelScope.launch { prefsRepository.setColorKey(serverId, colorKey) }
    }

    fun setEmoji(emoji: String?) {
        val serverId = state.value.track?.serverId ?: return
        val cleaned = emoji?.takeIf { it.isNotBlank() }
        viewModelScope.launch { prefsRepository.setEmoji(serverId, cleaned) }
    }

    fun rename(name: String) {
        val track = state.value.track ?: return
        val serverId = track.serverId ?: return
        val clean = cleanTrackName(name) ?: return
        if (busy.value.renaming) return
        if (clean == track.name) {
            // Unchanged after trimming: close without a server call, as the web does.
            _events.trySend(TrackDetailEvent.RenameDone)
            return
        }
        if (!online.value) return
        busy.update { it.copy(renaming = true) }
        viewModelScope.launch {
            when (val result = trackEditor.rename(serverId, clean)) {
                is TrackChange.Failed -> _events.send(TrackDetailEvent.Toast(result.message))
                TrackChange.SignedOut -> Unit
                else -> {
                    awaitRoom { it.track?.name == clean }
                    _events.send(TrackDetailEvent.RenameDone)
                }
            }
            busy.update { it.copy(renaming = false) }
        }
    }

    fun setPrivate(private: Boolean) {
        val serverId = state.value.track?.serverId ?: return
        if (busy.value.pendingPrivate != null || !online.value) return
        busy.update { it.copy(pendingPrivate = private) }
        viewModelScope.launch {
            when (val result = trackEditor.setPrivate(serverId, private)) {
                is TrackChange.Failed -> _events.send(TrackDetailEvent.Toast(result.message))
                TrackChange.SignedOut -> Unit
                else -> awaitRoom { it.track?.private == private }
            }
            // On failure the switch moves back, since Room still has the old value.
            busy.update { it.copy(pendingPrivate = null) }
        }
    }

    /** "Journal cells" on a Choice track: kept on this phone, so it works offline (as colour). */
    fun setCellLabel(cellLabel: CellLabel) {
        val serverId = state.value.track?.serverId ?: return
        viewModelScope.launch { prefsRepository.setCellLabel(serverId, cellLabel) }
    }

    /** A Number's unit, from "Change unit"; "" empties it. A failure keeps the dialog open. */
    fun setUnit(unit: String) {
        val track = state.value.track ?: return
        val serverId = track.serverId ?: return
        if (busy.value.savingUnit) return
        val clean = cleanUnit(unit)
        if (clean == track.unit.orEmpty()) {
            _events.trySend(TrackDetailEvent.UnitDone)
            return
        }
        if (!online.value) return
        busy.update { it.copy(savingUnit = true) }
        viewModelScope.launch {
            when (val result = trackEditor.setUnit(serverId, clean)) {
                is TrackChange.Failed -> _events.send(TrackDetailEvent.Toast(result.message))
                TrackChange.SignedOut -> Unit
                else -> {
                    awaitRoom { it.track?.unit.orEmpty() == clean }
                    _events.send(TrackDetailEvent.UnitDone)
                }
            }
            busy.update { it.copy(savingUnit = false) }
        }
    }

    /** Renames a Choice option, from "Rename option". A failure keeps the dialog open. */
    fun renameOption(place: Int, label: String) {
        val track = state.value.track ?: return
        val serverId = track.serverId ?: return
        val clean = cleanTrackName(label) ?: return
        if (busy.value.renamingOption != null) return
        if (clean == track.options.getOrNull(place - 1)) {
            _events.trySend(TrackDetailEvent.OptionRenamed)
            return
        }
        if (!online.value) return
        busy.update { it.copy(renamingOption = place) }
        viewModelScope.launch {
            when (val result = trackEditor.renameOption(serverId, place, clean)) {
                is TrackChange.Failed -> _events.send(TrackDetailEvent.Toast(result.message))
                TrackChange.SignedOut -> Unit
                else -> {
                    awaitRoom { it.track?.options?.getOrNull(place - 1) == clean }
                    _events.send(TrackDetailEvent.OptionRenamed)
                }
            }
            busy.update { it.copy(renamingOption = null) }
        }
    }

    fun setDecimalPlaces(places: Int) = changeSetting(
        pending = { it.pendingDecimalPlaces },
        mark = { it.copy(pendingDecimalPlaces = places) },
        clear = { it.copy(pendingDecimalPlaces = null) },
        change = { trackEditor.setDecimalPlaces(it, places) },
        caughtUp = { it.decimalPlaces == places },
    )

    fun setAllowNegative(allow: Boolean) = changeSetting(
        pending = { it.pendingAllowNegative },
        mark = { it.copy(pendingAllowNegative = allow) },
        clear = { it.copy(pendingAllowNegative = null) },
        change = { trackEditor.setAllowNegative(it, allow) },
        caughtUp = { it.allowNegative == allow },
    )

    fun setOrderedScale(ordered: Boolean) = changeSetting(
        pending = { it.pendingOrderedScale },
        mark = { it.copy(pendingOrderedScale = ordered) },
        clear = { it.copy(pendingOrderedScale = null) },
        change = { trackEditor.setOrderedScale(it, ordered) },
        caughtUp = { it.orderedScale == ordered },
    )

    /**
     * A setting saved at once, as Private: the new state shows straight away, disabled, until the
     * server answers; on failure the old one comes back (Room still has it) with the toast. One
     * change at a time per setting.
     */
    private fun changeSetting(
        pending: (TypeSettingsState) -> Any?,
        mark: (TypeSettingsState) -> TypeSettingsState,
        clear: (TypeSettingsState) -> TypeSettingsState,
        change: suspend (serverId: Long) -> TrackChange,
        caughtUp: (Track) -> Boolean,
    ) {
        val serverId = state.value.track?.serverId ?: return
        if (pending(busy.value.type) != null || !online.value) return
        busy.update { it.copy(type = mark(it.type)) }
        viewModelScope.launch {
            when (val result = change(serverId)) {
                is TrackChange.Failed -> _events.send(TrackDetailEvent.Toast(result.message))
                TrackChange.SignedOut -> Unit
                else -> awaitRoom { s -> s.track?.let(caughtUp) == true }
            }
            busy.update { it.copy(type = clear(it.type)) }
        }
    }

    fun delete() {
        val serverId = state.value.track?.serverId ?: return
        if (busy.value.leaving || !online.value) return
        busy.update { it.copy(deleting = true) }
        viewModelScope.launch {
            when (val result = trackEditor.delete(serverId)) {
                is TrackChange.Failed -> {
                    busy.update { it.copy(deleting = false) }
                    _events.send(TrackDetailEvent.DeleteFailed(result.message))
                }
                TrackChange.SignedOut -> busy.update { it.copy(deleting = false) }
                else -> {
                    busy.update { it.copy(deleting = false, deleted = true) }
                    _events.send(TrackDetailEvent.Deleted)
                }
            }
        }
    }

    /** "Archive track" (after its confirm) and "Archive instead" on the delete confirm. */
    fun archive() {
        val serverId = state.value.track?.serverId ?: return
        if (busy.value.leaving || !online.value) return
        busy.update { it.copy(archiving = true) }
        viewModelScope.launch {
            when (val result = trackEditor.archive(serverId)) {
                is TrackChange.Failed -> {
                    busy.update { it.copy(archiving = false) }
                    _events.send(TrackDetailEvent.ArchiveFailed(result.message))
                }
                TrackChange.SignedOut -> busy.update { it.copy(archiving = false) }
                else -> {
                    busy.update { it.copy(archiving = false, archived = true) }
                    _events.send(TrackDetailEvent.Archived(serverId))
                }
            }
        }
    }

    /**
     * After a successful change, waits (briefly) until Room's re-read has reached [state], so a
     * control doesn't flick back to the old value for a frame. The re-read itself already ran
     * before the change returned; only the Flow emission can lag.
     */
    private suspend fun awaitRoom(caughtUp: (TrackDetailUiState) -> Boolean) {
        withTimeoutOrNull(ROOM_CATCH_UP_MS) { state.first(caughtUp) }
    }

    private companion object {
        const val ROOM_CATCH_UP_MS = 1_000L
    }
}
