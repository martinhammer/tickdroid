package com.martinhammer.tickdroid.data.sync

import android.content.Context
import android.content.SharedPreferences
import com.martinhammer.tickdroid.data.remote.dto.TickbuddyCapability
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the signed-in server's Tickbuddy offers, as last seen. Refreshed at the start of every
 * pull ([SyncManager.pull], inside the sync lock and before the track read, so the read always
 * matches the flag), and by the Account screen's own fetch. Own SharedPreferences file; cleared
 * on sign-out, because the next account may be on another server.
 *
 * Later feature flags belong here too: one [update] reads every flag the app knows, with one pure
 * `…Flag(capability)` helper and one `StateFlow` per flag, each defaulting to false. Don't add a
 * second capabilities call or a second cache.
 */
@Singleton
class ServerFeatures @Inject constructor(@ApplicationContext context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("tickdroid_server_prefs", Context.MODE_PRIVATE)

    private val _archivedTracks = MutableStateFlow(prefs.getBoolean(KEY_ARCHIVED_TRACKS, false))

    /** Tickbuddy 5a+: archive and restore exist, and `GET /api/tracks` hides archived tracks unless asked. */
    val archivedTracks: StateFlow<Boolean> = _archivedTracks.asStateFlow()

    private val _booleanSet = MutableStateFlow(prefs.getBoolean(KEY_BOOLEAN_SET, false))

    /** Tickbuddy 2.3.0+: `POST /api/ticks/set` takes a yes/no day's state. */
    val booleanSet: StateFlow<Boolean> = _booleanSet.asStateFlow()

    private val _counterIncrement = MutableStateFlow(prefs.getBoolean(KEY_COUNTER_INCREMENT, false))

    /** Tickbuddy 2.3.0+: `POST /api/ticks/increment` exists. Only used together with [idempotencyKey]. */
    val counterIncrement: StateFlow<Boolean> = _counterIncrement.asStateFlow()

    private val _idempotencyKey = MutableStateFlow(prefs.getBoolean(KEY_IDEMPOTENCY_KEY, false))

    /** Tickbuddy 2.3.0+: a write repeated with the same `Idempotency-Key` is answered, not redone. */
    val idempotencyKey: StateFlow<Boolean> = _idempotencyKey.asStateFlow()

    private val _notes = MutableStateFlow(prefs.getBoolean(KEY_NOTES, false))

    /** Notes on a track's day: `GET` / `DELETE /api/notes` and `POST /api/notes/set`. */
    val notes: StateFlow<Boolean> = _notes.asStateFlow()

    private val _notesAppend = MutableStateFlow(prefs.getBoolean(KEY_NOTES_APPEND, false))

    /** `POST /api/notes/append`, which adds lines without removing another writer's. */
    val notesAppend: StateFlow<Boolean> = _notesAppend.asStateFlow()

    private val _stats = MutableStateFlow(prefs.getBoolean(KEY_STATS, false))

    /** `GET /api/stats`: streaks and each track's highest value. */
    val stats: StateFlow<Boolean> = _stats.asStateFlow()

    private val _numberTracks = MutableStateFlow(prefs.getBoolean(KEY_NUMBER_TRACKS, false))

    /** Tickbuddy 3.2.0+: Number tracks can be created. Only decides what New track offers. */
    val numberTracks: StateFlow<Boolean> = _numberTracks.asStateFlow()

    private val _choiceTracks = MutableStateFlow(prefs.getBoolean(KEY_CHOICE_TRACKS, false))

    /** Tickbuddy 3.2.0+: Choice tracks can be created. Only decides what New track offers. */
    val choiceTracks: StateFlow<Boolean> = _choiceTracks.asStateFlow()

    private val _goals = MutableStateFlow(prefs.getBoolean(KEY_GOALS, false))

    /** Tickbuddy 3.3.0+: goals (`/api/goals`, `goals` in stats, `firstDayOfWeek` in preferences). */
    val goals: StateFlow<Boolean> = _goals.asStateFlow()

    private val _goalsUntilMet = MutableStateFlow(prefs.getBoolean(KEY_GOALS_UNTIL_MET, false))

    /**
     * Goals whose next period starts when the goal is met (`period[type]` `untilMet`), and 1-day
     * Number goals in total. Decides what the goal form offers and whether `period[type]` is sent.
     */
    val goalsUntilMet: StateFlow<Boolean> = _goalsUntilMet.asStateFlow()

    private val _firstDayOfWeek = MutableStateFlow(prefs.getInt(KEY_FIRST_DAY_OF_WEEK, -1).takeIf { it in 0..6 })

    /**
     * The user's week start as last read from `GET /api/preferences` (0 Sunday to 6 Saturday), or
     * null when never read. Kept with the flags, so it goes on sign-out too.
     */
    val firstDayOfWeek: StateFlow<Int?> = _firstDayOfWeek.asStateFlow()

    /** Stores a week start just read; anything outside 0 to 6 is ignored. */
    fun storeFirstDayOfWeek(day: Int) {
        if (day !in 0..6 || day == _firstDayOfWeek.value) return
        prefs.edit().putInt(KEY_FIRST_DAY_OF_WEEK, day).apply()
        _firstDayOfWeek.value = day
    }

    /** Stores what [capability] says. A missing capability (or flag) means false. */
    fun update(capability: TickbuddyCapability?) {
        store(_archivedTracks, KEY_ARCHIVED_TRACKS, archivedTracksFlag(capability))
        store(_booleanSet, KEY_BOOLEAN_SET, booleanSetFlag(capability))
        store(_counterIncrement, KEY_COUNTER_INCREMENT, counterIncrementFlag(capability))
        store(_idempotencyKey, KEY_IDEMPOTENCY_KEY, idempotencyKeyFlag(capability))
        store(_notes, KEY_NOTES, notesFlag(capability))
        store(_notesAppend, KEY_NOTES_APPEND, notesAppendFlag(capability))
        store(_stats, KEY_STATS, statsFlag(capability))
        store(_numberTracks, KEY_NUMBER_TRACKS, numberTracksFlag(capability))
        store(_choiceTracks, KEY_CHOICE_TRACKS, choiceTracksFlag(capability))
        store(_goals, KEY_GOALS, goalsFlag(capability))
        store(_goalsUntilMet, KEY_GOALS_UNTIL_MET, goalsUntilMetFlag(capability))
    }

    private fun store(flow: MutableStateFlow<Boolean>, key: String, value: Boolean) {
        if (value != flow.value) {
            prefs.edit().putBoolean(key, value).apply()
            flow.value = value
        }
    }

    fun clear() {
        prefs.edit().clear().apply()
        _archivedTracks.value = false
        _booleanSet.value = false
        _counterIncrement.value = false
        _idempotencyKey.value = false
        _notes.value = false
        _notesAppend.value = false
        _stats.value = false
        _numberTracks.value = false
        _choiceTracks.value = false
        _goals.value = false
        _goalsUntilMet.value = false
        _firstDayOfWeek.value = null
    }

    private companion object {
        const val KEY_ARCHIVED_TRACKS = "archived_tracks"
        const val KEY_BOOLEAN_SET = "boolean_set"
        const val KEY_COUNTER_INCREMENT = "counter_increment"
        const val KEY_IDEMPOTENCY_KEY = "idempotency_key"
        const val KEY_NOTES = "notes"
        const val KEY_NOTES_APPEND = "notes_append"
        const val KEY_STATS = "stats"
        const val KEY_NUMBER_TRACKS = "number_tracks"
        const val KEY_CHOICE_TRACKS = "choice_tracks"
        const val KEY_GOALS = "goals"
        const val KEY_GOALS_UNTIL_MET = "goals_until_met"
        const val KEY_FIRST_DAY_OF_WEEK = "first_day_of_week"
    }
}

/** A missing capability or flag means false. */
internal fun archivedTracksFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("archivedTracks") == true

internal fun booleanSetFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("booleanSet") == true

internal fun counterIncrementFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("counterIncrement") == true

internal fun idempotencyKeyFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("idempotencyKey") == true

internal fun notesFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("notes") == true

internal fun notesAppendFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("notesAppend") == true

internal fun statsFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("stats") == true

internal fun numberTracksFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("numberTracks") == true

internal fun choiceTracksFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("choiceTracks") == true

internal fun goalsFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("goals") == true

internal fun goalsUntilMetFlag(capability: TickbuddyCapability?): Boolean =
    capability?.features?.get("goalsUntilMet") == true
