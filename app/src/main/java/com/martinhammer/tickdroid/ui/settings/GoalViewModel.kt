package com.martinhammer.tickdroid.ui.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.martinhammer.tickdroid.data.network.NetworkMonitor
import com.martinhammer.tickdroid.data.repository.GoalRepository
import com.martinhammer.tickdroid.data.repository.TrackRepository
import com.martinhammer.tickdroid.data.sync.GoalChange
import com.martinhammer.tickdroid.data.sync.GoalEditor
import com.martinhammer.tickdroid.data.sync.ServerFeatures
import com.martinhammer.tickdroid.data.time.Clock
import com.martinhammer.tickdroid.domain.Aggregate
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalDraft
import com.martinhammer.tickdroid.domain.GoalDraftField
import com.martinhammer.tickdroid.domain.GoalStanding
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.GoalVersionResult
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.hasFinishedPeriod
import com.martinhammer.tickdroid.domain.readDraft
import com.martinhammer.tickdroid.domain.sameGoal
import com.martinhammer.tickdroid.ui.common.GoalStatus
import com.martinhammer.tickdroid.ui.common.goalStatusOf
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/** New goal or Change goal. */
enum class GoalFormMode { New, Change }

/**
 * The open form (D3), kept in the ViewModel's `SavedStateHandle` so rotation keeps what was typed.
 * [key] is the `Idempotency-Key` of this opening (decision 8), reused when Save is pressed again.
 */
data class GoalFormState(
    val mode: GoalFormMode,
    val draft: GoalDraft,
    /** New goal's Start date. */
    val since: LocalDate,
    /** Change goal: Fix this goal is chosen (else New goal from this period; only once there are radios). */
    val fix: Boolean = false,
    /** A Save failed its checks: from then on every change is checked again (D8d). */
    val checked: Boolean = false,
    val key: String,
)

data class GoalUiState(
    val loaded: Boolean = false,
    /** The track, while active; null reads "Track not found.". */
    val track: Track? = null,
    val goal: Goal? = null,
    val status: GoalStatus = GoalStatus.NoGoalYet,
    /** The stats' standing, only when it is the current version's. */
    val standing: GoalStanding? = null,
    /** Earlier goals' counts, by version id. */
    val results: Map<Long, GoalVersionResult> = emptyMap(),
    val today: LocalDate = LocalDate.MIN,
    /** The server's week start (0 Sunday to 6), as last read; null when never read (decision 10b). */
    val weekStart: Int? = null,
    val form: GoalFormState? = null,
    /** The form's messages per field, once a Save failed its checks. */
    val errors: Map<GoalDraftField, String> = emptyMap(),
    val saving: Boolean = false,
    val ending: Boolean = false,
    val deleting: Boolean = false,
    /** The earlier version whose delete is on its way. */
    val deletingVersionId: Long? = null,
) {
    /** The versions other than the current one, oldest first. */
    val earlier: List<GoalVersion> get() = goal?.earlierVersions(today).orEmpty()

    /** After End goal, a new goal can't start before the last one ended (the web's `minSince`). */
    val minSince: LocalDate? get() = earlier.mapNotNull { it.until }.maxOrNull()
}

sealed interface GoalEvent {
    data class Toast(val text: String) : GoalEvent

    /** A confirm's change has finished, done or failed: every dialog closes. */
    data object DialogsClose : GoalEvent

    /** Saved, or unchanged: the sheet closes (then calls [GoalViewModel.closeForm]). */
    data object FormDone : GoalEvent

    /** A Save failed its checks: focus moves to this field (the first wrong one). */
    data class FocusField(val field: GoalDraftField) : GoalEvent
}

/**
 * The Goal screen (figures E, F, F2, G, H, I). Reads the week start once on open; every change
 * goes through [GoalEditor] (online only); toasts on failure only (decision 9).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class GoalViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    trackRepository: TrackRepository,
    goalRepository: GoalRepository,
    networkMonitor: NetworkMonitor,
    private val goalEditor: GoalEditor,
    private val serverFeatures: ServerFeatures,
    private val clock: Clock,
) : ViewModel() {

    private val localId: Long = checkNotNull(savedStateHandle["localId"]) { "localId nav arg missing" }

    private data class Busy(
        val saving: Boolean = false,
        val ending: Boolean = false,
        val deleting: Boolean = false,
        val deletingVersionId: Long? = null,
    )

    private val busy = MutableStateFlow(Busy())
    private val form = MutableStateFlow(restoreForm())
    private val weekStart = MutableStateFlow(serverFeatures.firstDayOfWeek.value)

    private val goal: Flow<Goal?> = goalRepository.observeGoals().map { it[localId] }.distinctUntilChanged()

    private val results: Flow<Map<Long, GoalVersionResult>> = goal.map { it?.serverId }.distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(emptyMap()) else goalRepository.observeVersionResults(id) }

    private val goalData = combine(goal, goalRepository.observeStandings(), results) { goal, standings, results ->
        Triple(goal, standings[localId], results)
    }

    val state: StateFlow<GoalUiState> = combine(
        trackRepository.observeAllTracks(),
        goalData,
        form,
        busy,
        weekStart,
    ) { tracks, (goal, standing, results), form, busy, weekStart ->
        val today = clock.today()
        val track = tracks.firstOrNull { it.localId == localId }?.takeUnless { it.archived }
        val status = if (track == null) GoalStatus.NoGoalYet else goalStatusOf(goal, track, today)
        val current = (status as? GoalStatus.Current)?.version
        GoalUiState(
            loaded = true,
            track = track,
            goal = goal,
            status = status,
            standing = standing?.takeIf { current != null && it.versionId == current.serverId },
            results = results,
            today = today,
            weekStart = weekStart,
            form = form,
            errors = if (form != null && form.checked && track != null) readDraft(form.draft, track).errors else emptyMap(),
            saving = busy.saving,
            ending = busy.ending,
            deleting = busy.deleting,
            deletingVersionId = busy.deletingVersionId,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalUiState())

    val online: StateFlow<Boolean> = networkMonitor.isOnline
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initialValue = true)

    /** The server's `goalsUntilMet`: the form offers Next period starts, and a 1-day Number goal in total. */
    val goalsUntilMet: StateFlow<Boolean> = serverFeatures.goalsUntilMet

    private val _events = Channel<GoalEvent>(Channel.BUFFERED)
    val events: Flow<GoalEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch { weekStart.value = goalEditor.weekStart() ?: weekStart.value }
        // Opens by itself (D3): once per visit (kept across rotation and coming back), for a track
        // that never had a goal, and only online.
        if (savedStateHandle.get<Boolean>(KEY_AUTO_OPENED) != true) {
            viewModelScope.launch {
                val first = state.first { it.loaded }
                savedStateHandle[KEY_AUTO_OPENED] = true
                val neverHadOne = first.track != null && first.goal == null && first.form == null
                if (neverHadOne && serverFeatures.goals.value && networkMonitor.isOnline.first()) openNew()
            }
        }
    }

    /** New goal: the FAB, or by itself. Start date today. */
    fun openNew() {
        if (form.value != null) return
        setForm(GoalFormState(GoalFormMode.New, GoalDraft(), since = clock.today(), key = newKey()))
    }

    /**
     * Change goal, filled with the current goal as [draft] (`GoalText.draftFrom`, which writes a
     * Number's values in the phone's language).
     */
    fun openChange(draft: GoalDraft) {
        if (state.value.status !is GoalStatus.Current || form.value != null) return
        setForm(GoalFormState(GoalFormMode.Change, draft, since = clock.today(), key = newKey()))
    }

    fun updateDraft(draft: GoalDraft) = form.value?.let { setForm(it.copy(draft = draft)) }

    fun setSince(since: LocalDate) = form.value?.let { setForm(it.copy(since = since)) }

    fun setFix(fix: Boolean) = form.value?.let { setForm(it.copy(fix = fix)) }

    /** The sheet was dismissed, or has gone after a save: what was typed goes. */
    fun closeForm() {
        setForm(null)
        busy.update { it.copy(saving = false) }
    }

    /**
     * Add goal or Save. Checks the draft as the server does (D8d): on a mistake the messages show
     * and focus moves to the first; otherwise the change is sent. [firstDay] is the week start in
     * use (the server's, else the phone's), which decides whether the radios showed.
     */
    fun save(firstDay: Int) {
        val ui = state.value
        val form = ui.form ?: return
        val track = ui.track ?: return
        if (busy.value.saving || !online.value) return
        val read = readDraft(form.draft, track)
        val fields = read.fields
        if (fields == null) {
            setForm(form.copy(checked = true))
            FIELD_ORDER.firstOrNull { it in read.errors }?.let { _events.trySend(GoalEvent.FocusField(it)) }
            return
        }
        val goal = ui.goal
        val today = ui.today
        val change: suspend () -> GoalChange = when (form.mode) {
            GoalFormMode.New -> {
                if (form.since.isAfter(today) || ui.minSince?.let { form.since.isBefore(it) } == true) return
                { goalEditor.create(track, goal, fields, form.since, form.key) }
            }
            GoalFormMode.Change -> {
                val current = ui.status as? GoalStatus.Current ?: return
                if (goal == null) return
                // Unchanged: closes with no request, as the web.
                if (sameGoal(fields, current.fields, track)) {
                    _events.trySend(GoalEvent.FormDone)
                    return
                }
                val since = current.version.since ?: return
                val result = ui.results[current.version.serverId]
                val radios = hasFinishedPeriod(current.fields.period, since, today, firstDay, result)
                if (!radios || form.fix) {
                    { goalEditor.fix(track, goal, current.version, fields) }
                } else {
                    { goalEditor.newFromToday(track, goal, fields, form.key) }
                }
            }
        }
        busy.update { it.copy(saving = true) }
        viewModelScope.launch {
            when (val result = change()) {
                // Stays "saving" until the sheet has gone (closeForm), so it can't be sent twice.
                GoalChange.Done -> _events.send(GoalEvent.FormDone)
                is GoalChange.Failed -> {
                    busy.update { it.copy(saving = false) }
                    _events.send(GoalEvent.Toast(result.message))
                }
                GoalChange.SignedOut -> busy.update { it.copy(saving = false) }
            }
        }
    }

    /** End goal (and End instead on the delete confirm). */
    fun end() {
        val goal = state.value.goal ?: return
        val version = (state.value.status as? GoalStatus.Current)?.version ?: return
        runChange({ copy(ending = true) }) { goalEditor.end(goal, version) }
    }

    /** Delete goal: the goal, every version and their results. */
    fun delete() {
        val goal = state.value.goal ?: return
        runChange({ copy(deleting = true) }) { goalEditor.delete(goal) }
    }

    /** Delete this goal, on an earlier version. */
    fun deleteVersion(versionId: Long) {
        val goal = state.value.goal ?: return
        val version = goal.versions.firstOrNull { it.serverId == versionId } ?: return
        runChange({ copy(deletingVersionId = versionId) }) { goalEditor.deleteVersion(goal, version) }
    }

    /** One confirm's change at a time; done or failed, the dialogs close (a failure toasts). */
    private fun runChange(mark: Busy.() -> Busy, change: suspend () -> GoalChange) {
        val b = busy.value
        if (b.ending || b.deleting || b.deletingVersionId != null || !online.value) return
        busy.update(mark)
        viewModelScope.launch {
            val result = change()
            busy.value = busy.value.copy(ending = false, deleting = false, deletingVersionId = null)
            _events.send(GoalEvent.DialogsClose)
            if (result is GoalChange.Failed) _events.send(GoalEvent.Toast(result.message))
        }
    }

    private fun setForm(value: GoalFormState?) {
        form.value = value
        saveForm(value)
    }

    private fun saveForm(value: GoalFormState?) {
        val h = savedStateHandle
        h[KEY_MODE] = value?.mode?.name
        if (value == null) return
        h[KEY_COMPARISON] = value.draft.comparison.wire
        h[KEY_VALUE] = value.draft.value
        h[KEY_VALUE2] = value.draft.value2
        h[KEY_AGGREGATE] = value.draft.aggregate.wire
        h[KEY_ONE_DAY_AGGREGATE] = value.draft.oneDayAggregate.wire
        h[KEY_UNIT] = value.draft.unit.wire
        h[KEY_COUNT] = value.draft.count
        h[KEY_UNTIL_MET] = value.draft.untilMet
        h[KEY_OPTIONS] = value.draft.options.toIntArray()
        h[KEY_SINCE] = value.since.toEpochDay()
        h[KEY_FIX] = value.fix
        h[KEY_CHECKED] = value.checked
        h[KEY_KEY] = value.key
    }

    private fun restoreForm(): GoalFormState? {
        val h = savedStateHandle
        val mode = h.get<String>(KEY_MODE)?.let { name -> GoalFormMode.entries.firstOrNull { it.name == name } } ?: return null
        val draft = GoalDraft(
            comparison = Comparison.fromWire(h[KEY_COMPARISON]) ?: Comparison.AtLeast,
            value = h[KEY_VALUE] ?: "",
            value2 = h[KEY_VALUE2] ?: "",
            aggregate = Aggregate.fromWire(h[KEY_AGGREGATE]) ?: Aggregate.Sum,
            oneDayAggregate = Aggregate.fromWire(h[KEY_ONE_DAY_AGGREGATE]) ?: Aggregate.Average,
            unit = PeriodUnit.fromWire(h[KEY_UNIT]) ?: PeriodUnit.Week,
            count = h[KEY_COUNT] ?: "1",
            untilMet = h[KEY_UNTIL_MET] ?: false,
            options = h.get<IntArray>(KEY_OPTIONS)?.toList().orEmpty(),
        )
        return GoalFormState(
            mode = mode,
            draft = draft,
            since = h.get<Long>(KEY_SINCE)?.let(LocalDate::ofEpochDay) ?: clock.today(),
            fix = h[KEY_FIX] ?: false,
            checked = h[KEY_CHECKED] ?: false,
            key = h[KEY_KEY] ?: newKey(),
        )
    }

    private companion object {
        /** Where focus goes after a failed Save: the form's order, as the web's. */
        val FIELD_ORDER = listOf(
            GoalDraftField.Options,
            GoalDraftField.Aggregate,
            GoalDraftField.Comparison,
            GoalDraftField.Value,
            GoalDraftField.Value2,
            GoalDraftField.Count,
        )

        const val KEY_AUTO_OPENED = "goal.autoOpened"
        const val KEY_MODE = "goal.form.mode"
        const val KEY_COMPARISON = "goal.form.comparison"
        const val KEY_VALUE = "goal.form.value"
        const val KEY_VALUE2 = "goal.form.value2"
        const val KEY_AGGREGATE = "goal.form.aggregate"
        const val KEY_ONE_DAY_AGGREGATE = "goal.form.oneDayAggregate"
        const val KEY_UNIT = "goal.form.unit"
        const val KEY_COUNT = "goal.form.count"
        const val KEY_UNTIL_MET = "goal.form.untilMet"
        const val KEY_OPTIONS = "goal.form.options"
        const val KEY_SINCE = "goal.form.since"
        const val KEY_FIX = "goal.form.fix"
        const val KEY_CHECKED = "goal.form.checked"
        const val KEY_KEY = "goal.form.key"

        fun newKey(): String = UUID.randomUUID().toString()
    }
}
