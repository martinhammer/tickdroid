package com.martinhammer.tickdroid.data.sync

import com.martinhammer.tickdroid.data.local.NoteEntity
import com.martinhammer.tickdroid.data.local.TickEntity
import com.martinhammer.tickdroid.data.local.TrackRunEntity
import com.martinhammer.tickdroid.data.local.TrackEntity
import com.martinhammer.tickdroid.data.local.TrackPrefsEntity
import com.martinhammer.tickdroid.data.repository.TrackRepository
import com.martinhammer.tickdroid.domain.TrackType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class SyncManagerPullTest {

    private lateinit var rig: SyncTestRig
    private val from = LocalDate.parse("2026-04-01")
    private val to = LocalDate.parse("2026-04-30")

    @Before fun setUp() {
        rig = SyncTestRig().also { it.assertSignedIn() }
    }

    @After fun tearDown() {
        rig.shutdown()
    }

    @Test fun cleanPull_populatesTracksAndTicks() = runTest {
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/ticks_ok.json")

        rig.syncManager.pull(from, to)

        val tracks = rig.db.trackDao().getAll()
        assertEquals(setOf(10L, 11L, 12L), tracks.mapNotNull { it.serverId }.toSet())
        val ticks = rig.db.tickDao().getRange(from.toString(), to.toString())
        assertEquals(3, ticks.size)
        assertEquals(SyncStatus.Idle, rig.syncManager.status.value)
    }

    @Test fun pull_overwritesNonDirtyLocalTick() = runTest {
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/ticks_ok.json")

        // First pull seeds local rows.
        rig.syncManager.pull(from, to)

        // Server now reports a different value for the counter on 2026-04-30.
        val updated = """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"id":102,"trackId":11,"date":"2026-04-30","value":99}
            ]}}
        """.trimIndent()
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueJson(updated)

        rig.syncManager.pull(from, to)

        val track = rig.db.trackDao().getAll().first { it.serverId == 11L }
        val tick = rig.db.tickDao().find(track.localId, "2026-04-30")!!
        assertEquals(99, tick.value)
        assertEquals(false, tick.dirty)
    }

    @Test fun pull_doesNotOverwriteDirtyLocalTick() = runTest {
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/ticks_ok.json")
        rig.syncManager.pull(from, to)

        // User taps the counter locally before next pull → row is dirty=1, value=42.
        val track = rig.db.trackDao().getAll().first { it.serverId == 11L }
        val baseline = rig.db.tickDao().find(track.localId, "2026-04-30")!!
        rig.db.tickDao().update(baseline.copy(value = 42, dirty = true))

        // Server returns its own (different) value — should be ignored for dirty rows.
        val server = """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"id":102,"trackId":11,"date":"2026-04-30","value":99}
            ]}}
        """.trimIndent()
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueJson(server)
        rig.syncManager.pull(from, to)

        val tick = rig.db.tickDao().find(track.localId, "2026-04-30")!!
        assertEquals(42, tick.value)
        assertTrue(tick.dirty)
    }

    @Test fun pull_dropsLocalTicksMissingFromServer() = runTest {
        // Seed a track + tick locally that the server will not return.
        val trackId = rig.db.trackDao().insert(
            TrackEntity(serverId = 10L, name = "Meditate", type = "boolean", sortOrder = 0, private = false),
        )
        rig.db.tickDao().upsert(
            TickEntity(serverId = 999L, trackLocalId = trackId, date = "2026-04-15", value = 1),
        )

        rig.enqueueAsset("ocs/tracks_ok.json")
        // Empty ticks payload — server says "nothing in range".
        rig.enqueueAsset("ocs/empty.json")

        rig.syncManager.pull(from, to)

        assertNull(rig.db.tickDao().find(trackId, "2026-04-15"))
    }

    @Test fun pull_keepsDirtyLocalTickWhenServerEmpty() = runTest {
        val trackId = rig.db.trackDao().insert(
            TrackEntity(serverId = 10L, name = "Meditate", type = "boolean", sortOrder = 0, private = false),
        )
        rig.db.tickDao().upsert(
            TickEntity(
                serverId = null, trackLocalId = trackId, date = "2026-04-15",
                value = 1, dirty = true,
            ),
        )

        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")

        rig.syncManager.pull(from, to)

        val tick = rig.db.tickDao().find(trackId, "2026-04-15")
        assertNotNull(tick)
        assertTrue(tick!!.dirty)
    }

    @Test fun queuedUntick_survivesAPullThatStillHasTheTick() = runTest {
        val trackId = rig.db.trackDao().insert(
            TrackEntity(serverId = 10L, name = "Meditate", type = "boolean", sortOrder = 0, private = false),
        )
        rig.db.tickDao().upsert(
            TickEntity(serverId = 100L, trackLocalId = trackId, date = "2026-04-29", value = 0, dirty = true, deleted = true),
        )
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/ticks_ok.json") // the server still has the tick

        rig.syncManager.pull(from, to)

        val tick = rig.db.tickDao().find(trackId, "2026-04-29")!!
        assertTrue("the untick is still queued", tick.deleted)
        assertTrue(tick.dirty)
        assertEquals(0, tick.value)
    }

    @Test fun cleanRowMarkedDeleted_isReplacedByTheServersTick() = runTest {
        // None should exist now, but an older version could leave one.
        val trackId = rig.db.trackDao().insert(
            TrackEntity(serverId = 10L, name = "Meditate", type = "boolean", sortOrder = 0, private = false),
        )
        rig.db.tickDao().upsert(
            TickEntity(serverId = 100L, trackLocalId = trackId, date = "2026-04-29", value = 0, deleted = true),
        )
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/ticks_ok.json")

        rig.syncManager.pull(from, to)

        val tick = rig.db.tickDao().find(trackId, "2026-04-29")!!
        assertEquals(1, tick.value)
        assertFalse(tick.deleted)
        assertFalse(tick.dirty)
    }

    @Test fun pull_sweepsOrphanTrackPrefs_whenTrackDeletedServerSide() = runTest {
        // Seed orphan prefs for a serverId no longer in the server's response.
        rig.db.trackPrefsDao().upsert(TrackPrefsEntity(serverId = 999L, colorKey = "blue", emoji = "✨"))

        rig.enqueueAsset("ocs/tracks_ok.json") // ids 10, 11, 12 — no 999
        rig.enqueueAsset("ocs/empty.json")

        rig.syncManager.pull(from, to)

        assertNull(rig.db.trackPrefsDao().findByServerId(999L))
    }

    @Test fun pull_keepsTrackPrefs_whenTrackStillPresent() = runTest {
        rig.db.trackPrefsDao().upsert(TrackPrefsEntity(serverId = 10L, colorKey = "blue"))

        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")

        rig.syncManager.pull(from, to)

        val prefs = rig.db.trackPrefsDao().findByServerId(10L)
        assertNotNull(prefs)
        assertEquals("blue", prefs!!.colorKey)
    }

    @Test fun pull_outsideRange_doesNotTouchUnrelatedRows() = runTest {
        // Seed a row well outside the pull window — server only returns ticks for the window.
        val trackId = rig.db.trackDao().insert(
            TrackEntity(serverId = 10L, name = "Meditate", type = "boolean", sortOrder = 0, private = false),
        )
        rig.db.tickDao().upsert(
            TickEntity(serverId = 7L, trackLocalId = trackId, date = "2024-01-01", value = 1),
        )

        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")
        rig.syncManager.pull(from, to)

        // Out-of-range row must remain untouched.
        assertNotNull(rig.db.tickDao().find(trackId, "2024-01-01"))
    }

    @Test fun pull_serverError_setsStatusError() = runTest {
        rig.enqueueStatus(500)

        rig.syncManager.pull(from, to)

        val status = rig.syncManager.status.value
        assertTrue("expected Error, was $status", status is SyncStatus.Error)
        assertEquals(SyncErrorKind.ServerError, (status as SyncStatus.Error).kind)
    }

    // --- Archived tracks ---

    private fun tracksJson(smokingArchivedAt: String?) = """
        {"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
          {"id":10,"name":"Meditate","type":"boolean","sortOrder":0,"private":false,"archivedAt":null},
          {"id":11,"name":"Pages read","type":"counter","sortOrder":1,"private":false,"archivedAt":null},
          {"id":13,"name":"Smoking","type":"boolean","sortOrder":2,"private":false,"archivedAt":${smokingArchivedAt?.let { "\"$it\"" } ?: "null"}}
        ]}}
    """.trimIndent()

    private val smokingTicks = """
        {"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
          {"id":200,"trackId":13,"date":"2026-04-10","value":1}
        ]}}
    """.trimIndent()

    @Test fun withFlag_readsArchived_keepsDatePrefsAndTicks() = runTest {
        rig.archivedTracks = true
        rig.db.trackPrefsDao().upsert(TrackPrefsEntity(serverId = 13, colorKey = "red"))
        rig.enqueueJson(tracksJson("2026-08-14"))
        rig.enqueueJson(smokingTicks)

        rig.syncManager.pull(from, to)

        assertEquals("/ocs/v2.php/cloud/capabilities", rig.server.takeRequest().path)
        assertEquals("/ocs/v2.php/apps/tickbuddy/api/tracks?includeArchived=true&includeAllTypes=true", rig.takeApiRequest().path)
        val smoking = rig.db.trackDao().findByServerId(13)!!
        assertEquals("2026-08-14", smoking.archivedAt)
        assertEquals("red", rig.db.trackPrefsDao().findByServerId(13)?.colorKey)
        assertNotNull(rig.db.tickDao().find(smoking.localId, "2026-04-10"))
    }

    @Test fun withoutFlag_noParameter_allActive() = runTest {
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")

        rig.syncManager.pull(from, to)

        assertEquals("/ocs/v2.php/apps/tickbuddy/api/tracks?includeAllTypes=true", rig.takeApiRequest().path)
        assertTrue(rig.db.trackDao().getAll().all { it.archivedAt == null })
        assertFalse(rig.serverFeatures.archivedTracks.value)
    }

    @Test fun flagFlipsBetweenPulls_secondPullAlreadyAsksForArchived() = runTest {
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")
        rig.syncManager.pull(from, to)
        assertEquals("/ocs/v2.php/apps/tickbuddy/api/tracks?includeAllTypes=true", rig.takeApiRequest().path)
        rig.takeApiRequest()

        rig.archivedTracks = true
        rig.enqueueJson(tracksJson("2026-08-14"))
        rig.enqueueAsset("ocs/empty.json")
        rig.syncManager.pull(from, to)

        assertEquals("/ocs/v2.php/apps/tickbuddy/api/tracks?includeArchived=true&includeAllTypes=true", rig.takeApiRequest().path)
        assertTrue(rig.serverFeatures.archivedTracks.value)
    }

    @Test fun brokenCapabilities_storedValueStands_pullSucceeds() = runTest {
        rig.archivedTracks = true
        rig.enqueueJson(tracksJson("2026-08-14"))
        rig.enqueueAsset("ocs/empty.json")
        rig.syncManager.pull(from, to)
        repeat(2) { rig.takeApiRequest() }

        for (broken in listOf(
            MockResponse().setResponseCode(500),
            MockResponse().setResponseCode(200).setBody("<html>not json</html>"),
        )) {
            rig.capabilitiesOverride = broken
            rig.enqueueJson(tracksJson("2026-08-14"))
            rig.enqueueAsset("ocs/empty.json")

            rig.syncManager.pull(from, to)

            assertEquals(SyncStatus.Idle, rig.syncManager.status.value)
            assertTrue(rig.serverFeatures.archivedTracks.value)
            assertEquals("/ocs/v2.php/apps/tickbuddy/api/tracks?includeArchived=true&includeAllTypes=true", rig.takeApiRequest().path)
            rig.takeApiRequest()
        }
    }

    @Test fun dirtyTickOnATrackThePullArchives_isDropped_andTheServerValueIsBack() = runTest {
        rig.archivedTracks = true
        rig.enqueueJson(tracksJson(null))
        rig.enqueueJson(smokingTicks)
        rig.syncManager.pull(from, to)
        val smoking = rig.db.trackDao().findByServerId(13)!!
        // Unticked offline, not yet pushed.
        rig.db.tickDao().update(rig.db.tickDao().find(smoking.localId, "2026-04-10")!!.copy(value = 0, dirty = true, deleted = true))

        rig.enqueueJson(tracksJson("2026-08-14"))
        rig.enqueueJson(smokingTicks)
        rig.syncManager.pull(from, to)

        val tick = rig.db.tickDao().find(smoking.localId, "2026-04-10")!!
        assertFalse(tick.dirty)
        assertFalse(tick.deleted)
        assertEquals(1, tick.value)
        assertTrue(rig.db.tickDao().getDirty().isEmpty())
    }

    // --- A track of a type this Tickdroid doesn't know ---

    @Test fun unknownType_isStored_readsAsUnknown_oddValuesBecomeMarkers_othersUnaffected() = runTest {
        rig.enqueueJson(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"id":10,"name":"Meditate","type":"boolean","sortOrder":0,"private":false},
              {"id":11,"name":"Pages","type":"counter","sortOrder":1,"private":false},
              {"id":14,"name":"Mood","type":"future","sortOrder":2,"private":false}
            ]}}""",
        )
        rig.enqueueJson(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"id":1,"trackId":10,"date":"2026-04-10","value":1},
              {"id":2,"trackId":11,"date":"2026-04-10","value":4},
              {"id":3,"trackId":14,"date":"2026-04-10","value":7},
              {"id":4,"trackId":14,"date":"2026-04-11","value":7.5},
              {"id":5,"trackId":14,"date":"2026-04-12","value":"red"}
            ]}}""",
        )

        rig.syncManager.pull(from, to)

        assertEquals(SyncStatus.Idle, rig.syncManager.status.value)
        assertEquals("/ocs/v2.php/apps/tickbuddy/api/tracks?includeAllTypes=true", rig.takeApiRequest().path)
        assertEquals(
            "/ocs/v2.php/apps/tickbuddy/api/ticks?from=$from&to=$to&includeAllTypes=true",
            rig.takeApiRequest().path,
        )
        val mood = rig.db.trackDao().findByServerId(14)!!
        assertEquals("future", mood.type)
        val moodTicks = listOf("2026-04-10", "2026-04-11", "2026-04-12").map { rig.db.tickDao().find(mood.localId, it)?.value }
        assertEquals(listOf(7, 1, 1), moodTicks)
        assertEquals(1, rig.db.tickDao().find(rig.db.trackDao().findByServerId(10)!!.localId, "2026-04-10")?.value)
        assertEquals(4, rig.db.tickDao().find(rig.db.trackDao().findByServerId(11)!!.localId, "2026-04-10")?.value)

        // Mapping no longer throws: the track reaches the app as Unknown.
        val tracks = TrackRepository(rig.db.trackDao(), rig.db.trackOptionDao()).observeTracks().first()
        assertEquals(
            listOf(TrackType.YesNo, TrackType.Counter, TrackType.Unknown("future")),
            tracks.map { it.type },
        )
    }
    // Notes (capability `notes`) and stats (capability `stats`).

    private fun notesJson(vararg notes: String) =
        """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[${notes.joinToString(",")}]}}"""

    private fun note(trackId: Long, date: String, text: String) = """{"trackId":$trackId,"date":"$date","text":"$text"}"""

    private suspend fun localIdOf(serverId: Long) = rig.db.trackDao().getAll().single { it.serverId == serverId }.localId

    @Test fun withNotes_readsTheRange_notesLandClean_unknownTrackSkipped() = runTest {
        rig.notes = true
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")
        rig.enqueueJson(notesJson(note(10, "2026-04-30", "hello"), note(999, "2026-04-30", "nobody's")))

        rig.syncManager.pull(from, to)

        rig.takeApiRequest(); rig.takeApiRequest()
        val read = rig.takeApiRequest()
        assertTrue(read.path!!, read.path!!.contains("/notes?from=$from&to=$to&includeAllTypes=true"))
        val notes = rig.db.noteDao().getRange(from.toString(), to.toString())
        assertEquals(1, notes.size)
        assertEquals("hello", notes[0].text)
        assertEquals(localIdOf(10), notes[0].trackLocalId)
        assertFalse(notes[0].dirty)
        assertEquals(SyncStatus.Idle, rig.syncManager.status.value)
    }

    @Test fun withNotes_dirtyNoteSurvives_cleanNoteGoneFromServerIsDeleted() = runTest {
        rig.notes = true
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")
        rig.enqueueJson(notesJson())
        rig.syncManager.pull(from, to)
        val meditate = localIdOf(10)
        val pages = localIdOf(11)
        rig.db.noteDao().upsert(NoteEntity(trackLocalId = meditate, date = "2026-04-29", text = "mine", dirty = true, baseText = "old"))
        rig.db.noteDao().upsert(NoteEntity(trackLocalId = pages, date = "2026-04-29", text = "stale"))

        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")
        rig.enqueueJson(notesJson(note(10, "2026-04-29", "theirs")))
        rig.syncManager.pull(from, to)

        val dirty = rig.db.noteDao().find(meditate, "2026-04-29")!!
        assertEquals("mine", dirty.text)
        assertTrue(dirty.dirty)
        assertEquals("old", dirty.baseText)
        assertNull(rig.db.noteDao().find(pages, "2026-04-29"))
    }

    @Test fun withoutNotes_noNotesRequest() = runTest {
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")

        rig.syncManager.pull(from, to)

        assertEquals("capabilities, tracks, ticks", 3, rig.server.requestCount)
        assertEquals(SyncStatus.Idle, rig.syncManager.status.value)
    }

    private val statsJson = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
        {"trackId":10,"total":5,"current":{"isStreak":true,"length":3,"from":"2026-10-26","to":"2026-10-28"},
         "upToYesterday":true,"maxValue":1,"minValue":1},
        {"trackId":11,"total":0,"current":null,"upToYesterday":false,"maxValue":7,"minValue":0}]}}"""

    @Test fun withStats_asksAsOfThePhonesToday_runsLand() = runTest {
        rig.stats = true
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")
        rig.enqueueJson(statsJson)

        rig.syncManager.pull(from, to)

        rig.takeApiRequest(); rig.takeApiRequest()
        val stats = rig.takeApiRequest()
        assertTrue(stats.path!!, stats.path!!.contains("/stats?today=${rig.today}"))
        val runs = rig.db.trackRunDao().getAll().associateBy { it.trackLocalId }
        assertEquals(2, runs.size)
        val meditate = runs.getValue(localIdOf(10))
        assertEquals(true, meditate.isStreak)
        assertEquals(3, meditate.length)
        assertTrue(meditate.upToYesterday)
        assertEquals(rig.today.toString(), meditate.asOf)
        val pages = runs.getValue(localIdOf(11))
        assertNull(pages.isStreak)
        assertNull(pages.length)
        assertEquals(7, pages.maxValue)
    }

    @Test fun brokenStats_storedRunsStand_pullStillSucceeds() = runTest {
        rig.stats = true
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")
        rig.enqueueJson(statsJson)
        rig.syncManager.pull(from, to)
        val before = rig.db.trackRunDao().getAll().toSet()

        for (broken in listOf(MockResponse().setResponseCode(500), MockResponse().setResponseCode(200).setBody("<html>oops</html>"))) {
            rig.enqueueAsset("ocs/tracks_ok.json")
            rig.enqueueAsset("ocs/ticks_ok.json")
            rig.enqueue(broken)
            rig.syncManager.pull(from, to)

            assertEquals(SyncStatus.Idle, rig.syncManager.status.value)
            assertEquals(before, rig.db.trackRunDao().getAll().toSet())
            assertEquals("ticks still synced", 3, rig.db.tickDao().getRange(from.toString(), to.toString()).size)
        }
    }

    @Test fun deletingATrack_cascadesToItsNotesAndRun() = runTest {
        rig.enqueueAsset("ocs/tracks_ok.json")
        rig.enqueueAsset("ocs/empty.json")
        rig.syncManager.pull(from, to)
        val meditate = localIdOf(10)
        rig.db.noteDao().upsert(NoteEntity(trackLocalId = meditate, date = "2026-04-29", text = "x"))
        rig.db.trackRunDao().replaceAll(
            listOf(TrackRunEntity(meditate, "2026-04-30", isStreak = true, length = 1, upToYesterday = false, maxValue = 1)),
        )
        rig.db.trackDao().deleteById(meditate)
        assertNull(rig.db.noteDao().find(meditate, "2026-04-29"))
        assertTrue(rig.db.trackRunDao().getAll().isEmpty())
    }

    // Number and Choice tracks (Tickbuddy 3.2.0).

    private val numberChoiceTracks = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
        {"id":20,"name":"Run","type":"number","sortOrder":1,"private":false,"unit":"km","decimalPlaces":1,"allowNegative":true},
        {"id":21,"name":"Mood","type":"choice","sortOrder":2,"private":false,
         "options":[{"value":1,"label":"Happy"},{"value":2,"label":"Normal"},{"value":3,"label":"Sad"}],"orderedScale":true}]}}"""

    private val numberChoiceTicks = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
        {"id":1,"trackId":20,"date":"2026-04-10","value":10.4},
        {"id":2,"trackId":20,"date":"2026-04-11","value":0},
        {"id":3,"trackId":20,"date":"2026-04-12","value":-1.5},
        {"id":4,"trackId":21,"date":"2026-04-10","value":2}]}}"""

    /** A Number and a Choice track as MIGRATION_5_6 leaves them: no ticks, waiting for a pull. */
    private suspend fun seedAwaiting() {
        rig.db.trackDao().insert(TrackEntity(serverId = 20, name = "Run", type = "number", sortOrder = 1, private = false, awaitingSync = true))
        rig.db.trackDao().insert(TrackEntity(serverId = 21, name = "Mood", type = "choice", sortOrder = 2, private = false, awaitingSync = true))
    }

    @Test fun numberAndChoice_valuesExactInThousandths_optionsInOrder_awaitingSyncCleared() = runTest {
        seedAwaiting()
        rig.enqueueJson(numberChoiceTracks)
        rig.enqueueJson(numberChoiceTicks)

        rig.syncManager.pull(from, to)

        val run = localIdOf(20)
        val mood = localIdOf(21)
        val runValues = listOf("2026-04-10", "2026-04-11", "2026-04-12").map { rig.db.tickDao().find(run, it)?.value }
        assertEquals(listOf(10400, 0, -1500), runValues)
        assertEquals(2, rig.db.tickDao().find(mood, "2026-04-10")?.value)
        val tracks = TrackRepository(rig.db.trackDao(), rig.db.trackOptionDao()).observeAllTracks().first().associateBy { it.serverId }
        assertEquals(listOf("Happy", "Normal", "Sad"), tracks.getValue(21).options)
        assertEquals(true, tracks.getValue(21).orderedScale)
        assertEquals("km", tracks.getValue(20).unit)
        assertEquals(1, tracks.getValue(20).decimalPlaces)
        assertEquals(true, tracks.getValue(20).allowNegative)
        assertFalse(tracks.getValue(20).awaitingSync)
        assertFalse(tracks.getValue(21).awaitingSync)
    }

    @Test fun numberAndChoice_aDirtyRowIsLeftAlone_aRenamedOptionIsReplaced() = runTest {
        rig.enqueueJson(numberChoiceTracks)
        rig.enqueueJson(numberChoiceTicks)
        rig.syncManager.pull(from, to)
        val run = localIdOf(20)
        val row = rig.db.tickDao().find(run, "2026-04-10")!!
        rig.db.tickDao().update(row.copy(value = 12000, dirty = true))

        rig.enqueueJson(numberChoiceTracks.replace("Normal", "Fine"))
        rig.enqueueJson(numberChoiceTicks)
        rig.syncManager.pull(from, to)

        assertEquals(12000, rig.db.tickDao().find(run, "2026-04-10")?.value)
        assertEquals(listOf("Happy", "Fine", "Sad"), rig.db.trackOptionDao().getForTrack(localIdOf(21)).map { it.label })
    }

    @Test fun numberAndChoice_aFailedPullOrATrackReReadLeavesAwaitingSync() = runTest {
        seedAwaiting()
        rig.enqueueStatus(500)
        rig.syncManager.pull(from, to)
        assertTrue(rig.db.trackDao().getAll().all { it.awaitingSync })

        rig.enqueueJson(numberChoiceTracks)
        rig.syncManager.changeTracks { }
        assertTrue(rig.db.trackDao().getAll().all { it.awaitingSync })
    }

    @Test fun withStats_sendsIncludeAllTypes_storesANumbersRange() = runTest {
        rig.stats = true
        rig.enqueueJson(numberChoiceTracks)
        rig.enqueueJson(numberChoiceTicks)
        rig.enqueueJson(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"trackId":20,"current":{"isStreak":true,"length":3},"upToYesterday":false,"maxValue":10.4,"minValue":-1.5},
              {"trackId":21,"current":null,"upToYesterday":false,"maxValue":null,"minValue":null}]}}""",
        )

        rig.syncManager.pull(from, to)

        rig.takeApiRequest(); rig.takeApiRequest()
        val stats = rig.takeApiRequest()
        assertTrue(stats.path!!, stats.path!!.contains("includeAllTypes=true"))
        val runs = rig.db.trackRunDao().getAll().associateBy { it.trackLocalId }
        assertEquals(10400, runs.getValue(localIdOf(20)).maxValue)
        assertEquals(-1500, runs.getValue(localIdOf(20)).minValue)
        assertEquals(0, runs.getValue(localIdOf(21)).maxValue)
        assertNull(runs.getValue(localIdOf(21)).minValue)
    }

    // Goals (Tickbuddy 3.3.0). rig.today is 2026-10-28, a Wednesday.

    private val goalTracks = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
        {"id":30,"name":"Run","type":"boolean","sortOrder":1,"private":false},
        {"id":31,"name":"Coffee","type":"counter","sortOrder":2,"private":false},
        {"id":32,"name":"Read","type":"boolean","sortOrder":3,"private":false}]}}"""

    private fun goalVersion(id: Long, goalId: Long, comparison: String, value: Int, unit: String, since: String, until: String? = null) =
        """{"id":$id,"goalId":$goalId,"comparison":"$comparison","value":$value,"value2":null,"aggregate":null,""" +
            """"period":{"type":"calendar","unit":"$unit","count":1},"options":null,"since":"$since",""" +
            """"until":${until?.let { "\"$it\"" } ?: "null"}}"""

    private val goalsJson = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
        {"id":1,"trackId":30,"versions":[${goalVersion(10, 1, "atMost", 5, "week", "2026-09-01", "2026-10-05")},
                                          ${goalVersion(11, 1, "atLeast", 3, "week", "2026-10-05")}]},
        {"id":2,"trackId":31,"versions":[${goalVersion(20, 2, "atMost", 100, "month", "2026-10-01")}]},
        {"id":3,"trackId":32,"versions":[${goalVersion(30, 3, "atLeast", 2, "week", "2026-10-01")}]},
        {"id":4,"trackId":99,"versions":[${goalVersion(40, 4, "atLeast", 1, "week", "2026-10-01")}]}]}}"""

    private fun goalStats(trackId: Long, goalId: Long, versionId: Long, from: String, to: String, progress: Long, state: String) =
        """{"trackId":$trackId,"current":null,"maxValue":0,"goals":[{"goalId":$goalId,"versionId":$versionId,""" +
            """"period":{"from":"$from","to":"$to"},"progress":$progress,"state":"$state","remaining":1,"daysLeft":5,""" +
            """"current":{"isStreak":true,"length":4},"periodsMet":9,"periodsEvaluated":11,""" +
            """"versions":[{"id":$versionId,"periodsMet":9,"periodsEvaluated":11}]}]}"""

    private val goalStatsJson = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
        ${goalStats(30, 1, 11, "2026-10-26", "2026-11-01", 2, "onTrack")},
        ${goalStats(31, 2, 20, "2026-10-01", "2026-10-31", 50, "onTrack")},
        ${goalStats(32, 3, 30, "2026-10-26", "2026-11-01", 1, "neededToday")}]}}"""

    private val goalTicks = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
        {"id":1,"trackId":30,"date":"2026-10-26","value":1},
        {"id":2,"trackId":30,"date":"2026-10-27","value":1},
        {"id":3,"trackId":30,"date":"2026-10-20","value":1},
        {"id":4,"trackId":31,"date":"2026-10-20","value":5},
        {"id":5,"trackId":31,"date":"2026-10-27","value":3},
        {"id":6,"trackId":32,"date":"2026-10-27","value":1}]}}"""

    private val window get() = rig.today.minusDays(30) to rig.today

    @Test fun withGoals_goalsReadAndStored_unknownTrackSkipped_aDeletedGoalLeaves() = runTest {
        rig.goals = true
        rig.enqueueJson(goalTracks)
        rig.enqueueAsset("ocs/empty.json")
        rig.enqueueJson(goalsJson)

        rig.syncManager.pull(window.first, window.second)

        rig.takeApiRequest(); rig.takeApiRequest()
        assertEquals("/ocs/v2.php/apps/tickbuddy/api/goals", rig.takeApiRequest().path)
        val goals = rig.db.goalDao().getGoals()
        assertEquals(listOf(1L, 2L, 3L), goals.map { it.serverId }.sorted())
        assertEquals(localIdOf(30), goals.single { it.serverId == 1L }.trackLocalId)
        val versions = rig.db.goalDao().getVersions().associateBy { it.serverId }
        assertEquals(setOf(10L, 11L, 20L, 30L), versions.keys)
        assertEquals("2026-10-05", versions.getValue(10).until)
        assertEquals("calendar", versions.getValue(11).periodType)
        assertEquals(1, versions.getValue(11).periodCount)

        // The next read has no goal on Coffee: it leaves with its version.
        rig.enqueueJson(goalTracks)
        rig.enqueueAsset("ocs/empty.json")
        rig.enqueueJson("""{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[{"id":1,"trackId":30,"versions":[]}]}}""")
        rig.syncManager.pull(window.first, window.second)
        assertEquals(listOf(1L), rig.db.goalDao().getGoals().map { it.serverId })
        assertTrue(rig.db.goalDao().getVersions().isEmpty())
    }

    @Test fun withGoals_aFailedGoalsReadKeepsTheStoredGoals_andThePullCarriesOn() = runTest {
        rig.goals = true
        rig.stats = true
        rig.enqueueJson(goalTracks)
        rig.enqueueAsset("ocs/empty.json")
        rig.enqueueJson(goalsJson)
        rig.enqueueJson(goalStatsJson)
        rig.syncManager.pull(window.first, window.second)
        val before = rig.db.goalDao().getVersions().toSet()

        rig.enqueueJson(goalTracks)
        rig.enqueueJson(goalTicks)
        rig.enqueue(MockResponse().setResponseCode(200).setBody("<html>proxy</html>"))
        rig.enqueueJson(goalStatsJson)
        rig.syncManager.pull(window.first, window.second)

        assertEquals(SyncStatus.Idle, rig.syncManager.status.value)
        assertEquals(before, rig.db.goalDao().getVersions().toSet())
        assertEquals("ticks still synced", 6, rig.db.tickDao().getRange(window.first.toString(), window.second.toString()).size)
        assertEquals("stats still read", 3, rig.db.goalStatsDao().getStats().size)
    }

    @Test fun withoutGoals_noGoalsRequest_tablesLeftAlone() = runTest {
        rig.stats = true
        rig.enqueueJson(goalTracks)
        rig.enqueueAsset("ocs/empty.json")
        rig.enqueueJson(goalStatsJson)

        rig.syncManager.pull(window.first, window.second)

        rig.takeApiRequest(); rig.takeApiRequest()
        assertTrue(rig.takeApiRequest().path!!.contains("/stats?"))
        assertTrue(rig.db.goalDao().getGoals().isEmpty())
        assertTrue("no goal stats stored without the flag", rig.db.goalStatsDao().getStats().isEmpty())
    }

    @Test fun withGoals_statsStoredWithTheSnapshot() = runTest {
        rig.goals = true
        rig.stats = true
        rig.db.trackDao().insert(TrackEntity(serverId = 31, name = "Coffee", type = "counter", sortOrder = 2, private = false))
        rig.db.trackDao().insert(TrackEntity(serverId = 32, name = "Read", type = "boolean", sortOrder = 3, private = false))
        // An increment not yet confirmed: the server has 0 for today, the phone 4.
        rig.db.tickDao().upsert(
            TickEntity(serverId = null, trackLocalId = localIdOf(31), date = "2026-10-28", value = 4, dirty = true, pendingDelta = 4),
        )
        // A yes/no tick not yet confirmed: the server's value for the day is unknown.
        rig.db.tickDao().upsert(TickEntity(serverId = null, trackLocalId = localIdOf(32), date = "2026-10-28", value = 1, dirty = true))
        rig.enqueueJson(goalTracks)
        rig.enqueueJson(goalTicks)
        rig.enqueueJson(goalsJson)
        rig.enqueueJson(goalStatsJson)

        rig.syncManager.pull(window.first, window.second)

        val stats = rig.db.goalStatsDao().getStats().associateBy { it.goalServerId }
        val run = stats.getValue(1)
        assertEquals(localIdOf(30), run.trackLocalId)
        assertEquals(rig.today.toString(), run.asOf)
        assertEquals(11L, run.versionServerId)
        assertEquals("onTrack", run.state)
        assertEquals(4, run.runLength)
        assertEquals(true, run.runIsStreak)
        assertEquals("2026-10-26", run.windowFrom)
        assertEquals("progress 2, the phone's 2 days in the week", 0L, run.base)

        // The whole month is in the phone's days: 50 − (5 + 3 + the server's 0 for today).
        val coffee = stats.getValue(2)
        assertEquals("2026-10-01", coffee.windowFrom)
        assertEquals(42L, coffee.base)

        val read = stats.getValue(3)
        assertNull("a dirty yes/no day leaves no snapshot", read.windowFrom)
        assertNull(read.base)
        assertEquals(1L, read.progress)

        assertEquals(9, rig.db.goalStatsDao().getVersionStats().single { it.versionServerId == 11L }.periodsMet)
    }

    /** An untilMet period runs on past its expected last day, so its ring still needs the snapshot. */
    @Test fun withGoals_anOverdueUntilMetPeriodHasItsSnapshot_aCalendarOneThatEndedHasNone() = runTest {
        rig.goals = true
        rig.stats = true
        rig.enqueueJson(goalTracks)
        rig.enqueueJson(goalTicks)
        rig.enqueueJson(
            goalsJson.replaceFirst(
                goalVersion(11, 1, "atLeast", 3, "week", "2026-10-05"),
                goalVersion(11, 1, "atLeast", 4, "day", "2026-10-05")
                    .replace(""""type":"calendar","unit":"day","count":1""", """"type":"untilMet","unit":"day","count":10"""),
            ),
        )
        rig.enqueueJson(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
            ${goalStats(30, 1, 11, "2026-10-16", "2026-10-25", 3, "overdue")},
            ${goalStats(31, 2, 20, "2026-09-01", "2026-09-30", 50, "onTrack")}]}}""",
        )

        rig.syncManager.pull(window.first, window.second)

        assertEquals("untilMet", rig.db.goalDao().getVersions().single { it.serverId == 11L }.periodType)
        val stats = rig.db.goalStatsDao().getStats().associateBy { it.goalServerId }
        val run = stats.getValue(1)
        assertEquals("overdue", run.state)
        assertEquals("2026-10-16", run.windowFrom)
        assertEquals("progress 3, the phone's 3 days since 16 Oct", 0L, run.base)
        assertNull(stats.getValue(2).windowFrom)
    }

    @Test fun withGoals_progressAbove32Bits_unknownState_andAnUnreadableEntryIsLeftOut() = runTest {
        rig.goals = true
        rig.stats = true
        rig.enqueueJson(goalTracks)
        rig.enqueueAsset("ocs/empty.json")
        rig.enqueueJson(goalsJson)
        rig.enqueueJson(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
            ${goalStats(31, 2, 20, "2026-10-01", "2026-10-31", 6442450941, "somethingNew")},
            {"trackId":30,"current":null,"maxValue":0,"goals":[{"goalId":1,"versionId":11,"progress":"lots","periodsMet":0,"periodsEvaluated":0}]}]}}""",
        )

        rig.syncManager.pull(window.first, window.second)

        val stats = rig.db.goalStatsDao().getStats()
        assertEquals(listOf(2L), stats.map { it.goalServerId })
        assertEquals(6_442_450_941L, stats.single().progress)
        assertEquals("somethingNew", stats.single().state)
    }
}
