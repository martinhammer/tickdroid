package com.martinhammer.tickdroid.data.sync

import android.util.Log
import androidx.room.withTransaction
import com.martinhammer.tickdroid.data.auth.AuthRepository
import com.martinhammer.tickdroid.data.auth.AuthState
import com.martinhammer.tickdroid.data.local.GoalDao
import com.martinhammer.tickdroid.data.local.GoalEntity
import com.martinhammer.tickdroid.data.local.GoalStatsDao
import com.martinhammer.tickdroid.data.local.GoalStatsEntity
import com.martinhammer.tickdroid.data.local.GoalVersionEntity
import com.martinhammer.tickdroid.data.local.GoalVersionOptionEntity
import com.martinhammer.tickdroid.data.local.GoalVersionStatsEntity
import com.martinhammer.tickdroid.data.local.NoteDao
import com.martinhammer.tickdroid.data.local.NoteEntity
import com.martinhammer.tickdroid.data.local.TickDao
import com.martinhammer.tickdroid.data.local.TickEntity
import com.martinhammer.tickdroid.data.local.TickdroidDatabase
import com.martinhammer.tickdroid.data.local.TrackDao
import com.martinhammer.tickdroid.data.local.TrackEntity
import com.martinhammer.tickdroid.data.local.TrackOptionDao
import com.martinhammer.tickdroid.data.local.TrackOptionEntity
import com.martinhammer.tickdroid.data.local.TrackPrefsDao
import com.martinhammer.tickdroid.data.local.TrackRunDao
import com.martinhammer.tickdroid.data.local.TrackRunEntity
import com.martinhammer.tickdroid.data.remote.TickbuddyApi
import com.martinhammer.tickdroid.data.remote.dto.GoalDto
import com.martinhammer.tickdroid.data.remote.dto.GoalStatsDto
import com.martinhammer.tickdroid.data.remote.dto.NoteDto
import com.martinhammer.tickdroid.data.remote.dto.StatsDto
import com.martinhammer.tickdroid.data.remote.dto.TickDto
import com.martinhammer.tickdroid.data.remote.dto.TrackDto
import com.martinhammer.tickdroid.data.remote.dto.lenientTickValue
import com.martinhammer.tickdroid.data.repository.parseDateOrNull
import com.martinhammer.tickdroid.data.repository.toDomain
import com.martinhammer.tickdroid.data.time.Clock
import com.martinhammer.tickdroid.domain.Aggregate
import com.martinhammer.tickdroid.domain.GoalMeasure
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.Tick
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackType
import com.martinhammer.tickdroid.domain.numberFromWire
import com.martinhammer.tickdroid.domain.numberFromWireLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.time.LocalDate
import javax.net.ssl.SSLException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/** Categorization of sync failures. The UI combines this with the device's online state. */
enum class SyncErrorKind {
    /** IOException — the request never completed (DNS, timeout, refused, no network). */
    ServerUnreachable,

    /**
     * SSLException — TLS handshake failed (untrusted chain, expired cert, hostname mismatch).
     * Distinct from [ServerUnreachable]: the network is fine, so telling the user to check it
     * sends them the wrong way.
     */
    UntrustedCertificate,

    /** HttpException — the server responded with a non-2xx status. */
    ServerError,
}

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data object Syncing : SyncStatus
    data class Error(val kind: SyncErrorKind, val message: String? = null) : SyncStatus
}

sealed interface PushStatus {
    data object Idle : PushStatus
    data object Pushing : PushStatus
    data class Error(val kind: SyncErrorKind, val message: String? = null) : PushStatus
}

/**
 * Read-only pull for v1: fetches tracks and the requested tick window from the server,
 * and reconciles into Room. Server-authoritative when local rows aren't dirty.
 *
 * Phase 3 will add the push side and conflict logic for dirty rows.
 */
@Singleton
class SyncManager @Inject constructor(
    private val api: TickbuddyApi,
    private val db: TickdroidDatabase,
    private val trackDao: TrackDao,
    private val tickDao: TickDao,
    private val trackPrefsDao: TrackPrefsDao,
    private val authRepository: AuthRepository,
    private val serverFeatures: ServerFeatures,
    private val noteDao: NoteDao,
    private val trackRunDao: TrackRunDao,
    private val clock: Clock,
    private val trackOptionDao: TrackOptionDao,
    private val goalDao: GoalDao,
    private val goalStatsDao: GoalStatsDao,
) {
    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private val _pushStatus = MutableStateFlow<PushStatus>(PushStatus.Idle)
    val pushStatus: StateFlow<PushStatus> = _pushStatus.asStateFlow()

    /** Worker entry point: PushWorker reports its lifecycle here. */
    fun reportPushStatus(status: PushStatus) {
        _pushStatus.value = status
    }

    /**
     * Serializes pull and push so reconcile snapshots and dirty-row drains never interleave.
     * Held by [pull] here and by `PushWorker` via [runExclusive].
     */
    private val mutex = Mutex()

    /** Run [block] under the same lock that pull uses. PushWorker calls this. */
    suspend fun <T> runExclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Application-lifetime scope for fire-and-forget syncs. Outlives any ViewModel. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Fire-and-forget pull. **UI callers must use this rather than launching [pull] in a
     * `viewModelScope`.**
     *
     * A sync is application work, not UI work. Tying it to a ViewModel means navigation can
     * cancel it mid-transaction, and Room tears the connection down on cancellation while the
     * transaction block is still executing on its own executor thread — the resulting
     * `SQLITE_MISUSE` ("connection is closed") escapes there as an uncaught fatal rather than
     * being absorbed as a `CancellationException`. That crashed the app on every first sign-in.
     *
     * `PushWorker` still awaits [pull] directly: it has to, to report its `Result`.
     */
    fun schedulePull(from: LocalDate, to: LocalDate) {
        scope.launch { pull(from, to) }
    }

    suspend fun pull(from: LocalDate, to: LocalDate) = withContext(Dispatchers.IO) {
        if (authRepository.state.value !is AuthState.SignedIn) return@withContext
        val before = _status.value
        _status.value = SyncStatus.Syncing
        try {
            mutex.withLock {
                // First, so the track read below matches what the server offers.
                refreshServerFeatures()
                val tracks = fetchTracks()
                val ticks = api.getTicks(from.toString(), to.toString(), includeAllTypes = true).ocs.data
                // Without the flag nothing is read and the notes table is left as it is (a
                // server rolled back keeps the phone's notes, and unsent ones stay queued).
                val notes = if (serverFeatures.notes.value) {
                    api.getNotes(from.toString(), to.toString(), includeAllTypes = true).ocs.data
                } else {
                    null
                }
                // Read before the transaction, as notes are. Null without the flag (the tables are
                // left as they are) or when the read failed (the stored goals stand).
                val goals = if (serverFeatures.goals.value) fetchGoalsOrNull() else null
                // Never abandon a half-applied reconcile: see schedulePull's note on what
                // Room does to the connection when a transaction's caller is cancelled.
                withContext(NonCancellable) {
                    db.withTransaction {
                        // Order matters: ticks dropped by applyTracks get the server's value
                        // back from reconcileTicks.
                        applyTracks(tracks)
                        reconcileTicks(ticks, from.toString(), to.toString())
                        if (notes != null) reconcileNotes(notes, from.toString(), to.toString())
                        if (goals != null) reconcileGoals(goals)
                        // The first pull after the update has brought these tracks' values, so
                        // they can be written again (MIGRATION_5_6). Only here: changeTracks'
                        // re-read reads no ticks.
                        trackDao.clearAwaitingSync(tracks.map { it.id })
                    }
                }
                if (serverFeatures.stats.value) refreshRuns()
            }
            _status.value = SyncStatus.Idle
        } catch (e: SSLException) {
            _status.value = SyncStatus.Error(SyncErrorKind.UntrustedCertificate, e.message)
        } catch (e: IOException) {
            _status.value = SyncStatus.Error(SyncErrorKind.ServerUnreachable, e.message)
        } catch (e: retrofit2.HttpException) {
            _status.value = SyncStatus.Error(SyncErrorKind.ServerError, "HTTP ${e.code()}")
        } catch (e: CancellationException) {
            // A cancelled pull (PushWorker stopped by WorkManager, say) must not leave the
            // status at Syncing for good: the journal's spinner and the widgets' faded refresh
            // icon would never clear. It learned nothing, so put back what we knew before it.
            _status.value = before.takeUnless { it is SyncStatus.Syncing } ?: SyncStatus.Idle
            throw e
        }
    }

    /**
     * Runs a track change (create, rename, privacy, reorder, delete) against the server under the
     * sync lock, then re-reads the track list into Room under the same hold, so a pull can never
     * reconcile half-way through a change. Track changes are online only: there is no queue.
     *
     * Runs on this class's application scope, like [schedulePull]: a ViewModel cancelled
     * mid-change (Back pressed while saving) must not cancel a Room transaction (see
     * schedulePull's note). The caller just awaits the result.
     *
     * Doesn't call [pull] for the re-read: it takes [mutex] itself and `Mutex` isn't reentrant.
     * Only tracks are re-read; a track change never changes ticks on the server, except delete,
     * whose local ticks go with the track through the `ON DELETE CASCADE` foreign key.
     *
     * Leaves [status] / [pushStatus] alone: a track change is not a sync, and the journal's chip
     * and spinner shouldn't react to it.
     */
    suspend fun <T> changeTracks(change: suspend (TickbuddyApi) -> T): T = scope.async {
        mutex.withLock {
            val outcome = try {
                Result.success(change(api))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            // The server's answer decides: re-read even after a failure (a timed-out create may
            // have landed). A failed re-read never hides the change's own outcome; Room is then
            // stale until the next pull (journal resume, pull-to-refresh, the 15-minute worker).
            // Skipped after a 401 sign-out: there are no credentials left to read with.
            if (authRepository.state.value is AuthState.SignedIn) {
                try {
                    // No capabilities call here: the flag is whatever the last pull saw, and
                    // Tracks settings is always reached after one.
                    val tracks = fetchTracks()
                    withContext(NonCancellable) { db.withTransaction { applyTracks(tracks) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            outcome.getOrThrow()
        }
    }.await()

    /**
     * Runs a goal change (create, new version, fix, end, delete) under the sync lock, then, in the
     * same hold, re-reads the tracks, the goals and the stats into Room, so the Goal screen and
     * Today's ring show the server's answer. Everything else as [changeTracks]: on the application
     * scope, the re-read also after a failure (a timed-out create may have landed), skipped after
     * a 401, never hiding the change's own outcome, and [status] / [pushStatus] left alone.
     *
     * The tracks are re-read too: a goal write refused because the track was archived or deleted
     * elsewhere (423, 404) then takes it off the active list at once.
     */
    suspend fun <T> changeGoals(change: suspend (TickbuddyApi) -> T): T = scope.async {
        mutex.withLock {
            val outcome = try {
                Result.success(change(api))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (authRepository.state.value is AuthState.SignedIn) {
                try {
                    val tracks = fetchTracks()
                    val goals = api.getGoals().ocs.data
                    withContext(NonCancellable) {
                        db.withTransaction {
                            applyTracks(tracks)
                            reconcileGoals(goals)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                if (serverFeatures.stats.value) refreshRuns()
            }
            outcome.getOrThrow()
        }
    }.await()

    /**
     * `GET /api/goals`, or null on any failure but cancellation: the stored goals stand and the
     * pull carries on, as for [refreshServerFeatures], so goals can never stop ticks syncing.
     */
    private suspend fun fetchGoalsOrNull(): List<GoalDto>? = try {
        api.getGoals().ocs.data
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Goals read failed; the stored goals stand", e)
        null
    }

    /**
     * Replaces the goal tables with [remote] (every track's goals, so a goal deleted elsewhere
     * leaves with its versions). Goals of tracks not in Room are skipped. Inside a transaction.
     */
    private suspend fun reconcileGoals(remote: List<GoalDto>) {
        val tracksByServerId = trackDao.getAll().associateBy { it.serverId }
        val goals = mutableListOf<GoalEntity>()
        val versions = mutableListOf<GoalVersionEntity>()
        val options = mutableListOf<GoalVersionOptionEntity>()
        for (dto in remote.distinctBy { it.id }) {
            val track = tracksByServerId[dto.trackId] ?: continue
            val type = TrackType.fromWire(track.type)
            goals += GoalEntity(serverId = dto.id, trackLocalId = track.localId)
            for (v in dto.versions) {
                if (versions.any { it.serverId == v.id }) continue
                versions += GoalVersionEntity(
                    serverId = v.id,
                    goalServerId = dto.id,
                    comparison = v.comparison,
                    value = goalValueFor(type, v.value),
                    value2 = goalValueFor(type, v.value2),
                    aggregate = v.aggregate,
                    periodType = v.period?.type,
                    periodUnit = v.period?.unit,
                    periodCount = (v.period?.count as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull,
                    since = v.since,
                    until = v.until,
                )
                options += goalPlaces(v.options).map { GoalVersionOptionEntity(versionServerId = v.id, place = it) }
            }
        }
        goalDao.replaceAll(goals, versions, options)
    }

    /**
     * Reads the capabilities into [ServerFeatures]. On any failure but cancellation the stored
     * value stands and the pull carries on: an IO failure fails the track read straight after
     * anyway, and a broken capabilities reply (another Nextcloud app can cause one) must not stop
     * the pull.
     */
    private suspend fun refreshServerFeatures() {
        try {
            serverFeatures.update(api.getCapabilities().ocs.data.capabilities?.tickbuddy)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /**
     * Reads `GET /api/stats` as of the phone's today into `track_runs`, one row per track the
     * phone knows. On any failure but cancellation the stored runs stand and the pull carries on,
     * as in [refreshServerFeatures]: a broken stats answer must never stop ticks syncing.
     */
    private suspend fun refreshRuns() {
        val today = clock.today().toString()
        val stats = try {
            api.getStats(today, includeAllTypes = true).ocs.data
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        withContext(NonCancellable) {
            db.withTransaction {
                val tracksByServerId = trackDao.getAll().associateBy { it.serverId }
                val rows = stats.mapNotNull { dto ->
                    val track = tracksByServerId[dto.trackId] ?: return@mapNotNull null
                    val (max, min) = statsRange(TrackType.fromWire(track.type), dto)
                    TrackRunEntity(
                        trackLocalId = track.localId,
                        asOf = today,
                        isStreak = dto.current?.isStreak,
                        length = dto.current?.length,
                        upToYesterday = dto.upToYesterday,
                        maxValue = max,
                        minValue = min,
                    )
                }.distinctBy { it.trackLocalId }
                trackRunDao.replaceAll(rows)
                if (serverFeatures.goals.value) storeGoalStats(stats.flatMap { dto -> dto.goals.map { dto.trackId to it } })
            }
        }
    }

    /**
     * Replaces `goal_stats` and `goal_version_stats` with what [entries] (track server id and its
     * goal's stats) say, with the phone's snapshot for each (decision 3). Inside refreshRuns'
     * transaction, right after the pull's reconcile, so the snapshot sees the ticks the stats
     * counted. An entry whose `progress` or `remaining` can't be read is left out (its ring waits
     * for the next read).
     */
    private suspend fun storeGoalStats(entries: List<Pair<Long, GoalStatsDto>>) {
        val today = clock.today()
        val tracksByServerId = trackDao.getAll().associateBy { it.serverId }
        val placesByVersion = goalDao.getOptions().groupBy { it.versionServerId }
            .mapValues { (_, rows) -> rows.map { it.place }.sorted() }
        val versions = goalDao.getVersions().associateBy { it.serverId }
        val stats = mutableListOf<GoalStatsEntity>()
        val versionStats = mutableListOf<GoalVersionStatsEntity>()
        for ((trackServerId, dto) in entries.distinctBy { it.second.goalId }) {
            val trackEntity = tracksByServerId[trackServerId] ?: continue
            val track = trackEntity.toDomain()
            val progress = readAmount(track.type, dto.progress)
            val remaining = readAmount(track.type, dto.remaining)
            if (progress == null || remaining == null) {
                Log.w(TAG, "Skipping goal ${dto.goalId}'s stats: progress or remaining can't be read")
                continue
            }
            val from = dto.period?.from?.let(::parseDateOrNull)
            val to = dto.period?.to?.let(::parseDateOrNull)
            val version = dto.versionId?.let { versions[it] }?.toDomain(placesByVersion[dto.versionId].orEmpty())
            val snapshot = if (version != null && from != null && to != null && version.isReadable(track)) {
                goalSnapshot(track, version, from, to, progress.value, today, trackEntity.localId)
            } else {
                null
            }
            stats += GoalStatsEntity(
                goalServerId = dto.goalId,
                trackLocalId = trackEntity.localId,
                asOf = today.toString(),
                versionServerId = dto.versionId,
                periodFrom = from?.toString(),
                periodTo = to?.toString(),
                progress = progress.value,
                state = dto.state,
                remaining = remaining.value,
                daysLeft = dto.daysLeft,
                runIsStreak = dto.current?.isStreak,
                runLength = dto.current?.length,
                periodsMet = dto.periodsMet,
                periodsEvaluated = dto.periodsEvaluated,
                windowFrom = snapshot?.first?.toString(),
                base = snapshot?.second,
            )
            dto.versions.forEach {
                versionStats += GoalVersionStatsEntity(it.id, dto.goalId, it.periodsMet, it.periodsEvaluated)
            }
        }
        goalStatsDao.replaceAll(stats, versionStats.distinctBy { it.versionServerId })
    }

    /**
     * The phone's snapshot of an open period (decision 3): the first of the phone's days in it,
     * `max(from, today − 30)`, and `base = progress − the phone's measure over those days`, so the
     * ring can show `base + the measure now` as entries are made offline. Null (the ring follows
     * `progress` as last read) when:
     * - an average, or a Number allowing negative values, starts before the phone's days;
     * - a day in the window holds a change the server hasn't confirmed and whose server value is
     *   unknown (any dirty row but a counter's with `pendingDelta`): the measure would then not be
     *   the server's, and `base` would hide that entry until the next sync.
     * A Number average wholly in the phone's days returns its first day with a null `base`: the
     * ring works its average out live.
     */
    private suspend fun goalSnapshot(
        track: Track,
        version: GoalVersion,
        from: LocalDate,
        to: LocalDate,
        progress: Long?,
        today: LocalDate,
        trackLocalId: Long,
    ): Pair<LocalDate, Long?>? {
        // An untilMet period's `to` is only when it is expected to be met: overdue, it runs on.
        if (today.isBefore(from) || (today.isAfter(to) && version.period?.isUntilMet != true)) return null
        val windowFrom = maxOf(from, today.minusDays(SYNC_WINDOW_DAYS))
        val whollyInside = windowFrom == from
        val average = track.type == TrackType.Number && version.aggregate == Aggregate.Average
        if (average) return if (whollyInside) windowFrom to null else null
        if (!whollyInside && track.type == TrackType.Number && track.allowNegative == true) return null
        val rows = tickDao.getRange(windowFrom.toString(), today.toString()).filter { it.trackLocalId == trackLocalId }
        val serverTicks = mutableListOf<Tick>()
        for (row in rows) {
            val serverValue = when {
                !row.dirty -> if (row.deleted) null else row.value
                track.type == TrackType.Counter && row.pendingDelta != null -> row.value - row.pendingDelta
                else -> return null
            }
            if (serverValue != null && serverValue != 0) serverTicks += Tick(trackLocalId, LocalDate.parse(row.date), serverValue)
        }
        val measure = GoalMeasure.measure(track, version, serverTicks) ?: return null
        return windowFrom to (progress ?: 0L) - measure
    }

    /** Every track the phone should keep: archived ones too when the server offers them. */
    private suspend fun fetchTracks(): List<TrackDto> =
        api.getTracks(
            includeArchived = if (serverFeatures.archivedTracks.value) true else null,
            includeAllTypes = true,
        ).ocs.data

    /**
     * Applies a track list, then drops unsent ticks of archived tracks. Inside a transaction.
     *
     * The drop is not optional. An older server (or one sent no `Prefer: handling=strict`)
     * answers a tick on an archived track with a quiet 200 and the unchanged state, so the toggle
     * fallback in `PushWorker.pushBoolean` sees a mismatch and leaves a yes/no tick dirty. Archived tracks stay in Room, so without this the row would stay dirty for
     * good: re-sent on every push, never overwritten by a pull (dirty rows are skipped), the
     * "unsaved changes" chip and the widgets' offline symbol stuck on while offline, and the old
     * tick finally applied if the track is ever restored.
     */
    private suspend fun applyTracks(tracks: List<TrackDto>) {
        reconcileTracks(tracks)
        tickDao.deleteDirtyOfArchivedTracks()
    }

    private suspend fun reconcileTracks(remote: List<TrackDto>) {
        val local = trackDao.getAll().associateBy { it.serverId }
        val remoteIds = remote.map { it.id }.toSet()

        for (dto in remote) {
            val existing = local[dto.id] ?: trackDao.findUnsyncedByName(dto.name)
            // Never sets awaitingSync: a track first seen here arrives with its ticks in the same
            // pull (or, from a track change's re-read, was just created and has none).
            val localId = if (existing == null) {
                trackDao.insert(
                    TrackEntity(
                        serverId = dto.id,
                        name = dto.name,
                        type = dto.type,
                        sortOrder = dto.sortOrder,
                        private = dto.private,
                        archivedAt = dto.archivedAt,
                        unit = dto.unit,
                        decimalPlaces = dto.decimalPlaces,
                        allowNegative = dto.allowNegative,
                        orderedScale = dto.orderedScale,
                    )
                )
            } else if (!existing.dirty) {
                trackDao.update(
                    existing.copy(
                        serverId = dto.id,
                        name = dto.name,
                        type = dto.type,
                        sortOrder = dto.sortOrder,
                        private = dto.private,
                        archivedAt = dto.archivedAt,
                        unit = dto.unit,
                        decimalPlaces = dto.decimalPlaces,
                        allowNegative = dto.allowNegative,
                        orderedScale = dto.orderedScale,
                    )
                )
                existing.localId
            } else {
                continue
            }
            reconcileOptions(localId, dto)
        }

        // Tracks present locally but missing from server → drop unless dirty (Phase 3 handles push).
        for (entity in local.values) {
            val sid = entity.serverId ?: continue
            if (sid !in remoteIds && !entity.dirty) {
                trackDao.deleteById(entity.localId)
            }
        }

        // Sweep orphan track_prefs rows: any pref keyed on a serverId the server no longer
        // returns (track was deleted in Tickbuddy) is dead weight. track_prefs is local-only
        // so there's nothing to push — just delete.
        for (prefs in trackPrefsDao.getAll()) {
            if (prefs.serverId !in remoteIds) {
                trackPrefsDao.deleteByServerId(prefs.serverId)
            }
        }
    }

    /** Replaces a track's options when the server's list differs (a rename changes one label). */
    private suspend fun reconcileOptions(trackLocalId: Long, dto: TrackDto) {
        val wanted = dto.options.orEmpty().map { TrackOptionEntity(trackLocalId, it.value, it.label) }.sortedBy { it.place }
        val current = trackOptionDao.getForTrack(trackLocalId)
        if (current == wanted) return
        trackOptionDao.deleteForTrack(trackLocalId)
        if (wanted.isNotEmpty()) trackOptionDao.insertAll(wanted.distinctBy { it.place })
    }

    private suspend fun reconcileTicks(remote: List<TickDto>, from: String, to: String) {
        val tracksByServerId = trackDao.getAll().associateBy { it.serverId }
        // Includes rows marked deleted, so a queued untick is seen and skipped as dirty.
        val localInRange = tickDao.getRange(from, to).associateBy { it.trackLocalId to it.date }
        val seenKeys = mutableSetOf<Pair<Long, String>>()

        for (dto in remote) {
            val track = tracksByServerId[dto.trackId] ?: continue
            val key = track.localId to dto.date
            seenKeys += key
            // Per type: a Number's 10.4 is 10400 thousandths, not a marker. A value that can't be
            // read is skipped (the local row, if any, left as it is) rather than stored wrong.
            val value = tickValueFor(TrackType.fromWire(track.type), dto.value)
            if (value == null) {
                Log.w(TAG, "Skipping a ${track.type} tick whose value can't be read")
                continue
            }
            val existing = localInRange[key]
            if (existing == null) {
                tickDao.upsert(
                    TickEntity(
                        serverId = dto.id,
                        trackLocalId = track.localId,
                        date = dto.date,
                        value = value,
                    )
                )
            } else if (!existing.dirty) {
                tickDao.update(
                    existing.copy(
                        serverId = dto.id,
                        value = value,
                        deleted = false,
                    )
                )
            }
        }

        // Local ticks in range that the server didn't return → server says "no tick here".
        // Drop unless dirty (Phase 3 will push them).
        for ((key, entity) in localInRange) {
            if (key !in seenKeys && !entity.dirty) {
                tickDao.deleteById(entity.localId)
            }
        }
    }

    /**
     * Mirrors [reconcileTicks]: a server note with no local row is inserted clean, a clean row
     * takes the server's text, a dirty row is left alone (its `baseText` too), and a clean row in
     * the range the server didn't return is deleted. Notes of a track not in Room are skipped.
     */
    private suspend fun reconcileNotes(remote: List<NoteDto>, from: String, to: String) {
        val tracksByServerId = trackDao.getAll().associateBy { it.serverId }
        // Includes dirty "" rows, so a queued deletion is seen and skipped as dirty.
        val localInRange = noteDao.getRange(from, to).associateBy { it.trackLocalId to it.date }
        val seenKeys = mutableSetOf<Pair<Long, String>>()

        for (dto in remote) {
            val track = tracksByServerId[dto.trackId] ?: continue
            if (dto.text.isEmpty()) continue
            val key = track.localId to dto.date
            seenKeys += key
            val existing = localInRange[key]
            if (existing == null) {
                noteDao.upsert(NoteEntity(trackLocalId = track.localId, date = dto.date, text = dto.text))
            } else if (!existing.dirty && existing.text != dto.text) {
                noteDao.update(existing.copy(text = dto.text, baseText = null))
            }
        }

        for ((key, entity) in localInRange) {
            if (key !in seenKeys && !entity.dirty) {
                noteDao.deleteById(entity.localId)
            }
        }
    }
}

private const val TAG = "SyncManager"

/**
 * The days the phone keeps in step with the server after every push: today and the 30 before it
 * (`PushWorker`'s pull). Goal snapshots measure over the same days.
 */
const val SYNC_WINDOW_DAYS = 30L

/** A raw goal amount read, or not: `value` null is a JSON null (no entries), which is fine. */
@JvmInline
internal value class Amount(val value: Long?)

/**
 * A goal's `progress` or `remaining` in tick units for a track of [type]: a count or Counter sum
 * as a whole number, a Number in thousandths ([numberFromWireLong]); both may pass 32 bits.
 * `Amount(null)` for a missing or null value, null when present but unreadable.
 */
internal fun readAmount(type: TrackType, raw: JsonElement?): Amount? {
    if (raw == null || raw is JsonNull) return Amount(null)
    val p = raw as? JsonPrimitive ?: return null
    if (p.isString) return null
    return when (type) {
        TrackType.Number -> numberFromWireLong(p)?.let(::Amount)
        else -> p.longOrNull?.let(::Amount)
    }
}

/**
 * A goal version's `value` or `value2` in tick units for a track of [type]: a Number in
 * thousandths ([numberFromWire]: a goal value never passes the tick limit), days or a Counter
 * value as a whole number. Null when missing or unreadable (the version is then read-only).
 */
internal fun goalValueFor(type: TrackType, raw: JsonElement?): Long? {
    val p = (raw as? JsonPrimitive)?.takeUnless { it is JsonNull || it.isString } ?: return null
    return when (type) {
        TrackType.Number -> numberFromWire(p)?.toLong()
        else -> p.longOrNull
    }
}

/** A Choice goal's places, ascending; empty when missing or not all whole numbers (read-only). */
internal fun goalPlaces(raw: JsonElement?): List<Int> {
    val array = raw as? JsonArray ?: return emptyList()
    val places = array.map { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull ?: return emptyList() }
    return places.distinct().sorted()
}

/**
 * A tick's value as Room stores it for a track of [type]: yes/no and counter as an integer, a
 * Number in whole thousandths ([numberFromWire], from the number's own text), a Choice as its
 * place, and a type this Tickdroid doesn't know as the lenient 1/0 marker. Null when a Number or
 * Choice value can't be read; the caller skips it. Shared by the pull and the push's settle.
 */
internal fun tickValueFor(type: TrackType, raw: JsonElement?): Int? = when (type) {
    TrackType.Number -> (raw as? JsonPrimitive)?.takeUnless { it is JsonNull || it.isString }?.let(::numberFromWire)
    TrackType.Choice -> (raw as? JsonPrimitive)?.takeUnless { it is JsonNull || it.isString }?.intOrNull?.takeIf { it > 0 }
    TrackType.YesNo, TrackType.Counter, is TrackType.Unknown -> lenientTickValue(raw ?: JsonNull)
}

/**
 * The stats answer's `maxValue` and `minValue` as `track_runs` stores them, per type: a counter's
 * maximum as an integer; a Number's both in thousandths (0 and null with no entries); an ordered
 * scale's as places (null, so 0, on a plain list).
 */
internal fun statsRange(type: TrackType, dto: StatsDto): Pair<Int, Int?> = when (type) {
    TrackType.Number -> (tickValueFor(type, dto.maxValue) ?: 0) to tickValueFor(type, dto.minValue)
    TrackType.Choice -> (tickValueFor(type, dto.maxValue) ?: 0) to tickValueFor(type, dto.minValue)
    else -> ((dto.maxValue as? JsonPrimitive)?.takeUnless { it is JsonNull }?.intOrNull ?: 0) to null
}
