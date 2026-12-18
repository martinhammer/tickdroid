package com.martinhammer.tickdroid.data.sync

import com.martinhammer.tickdroid.data.repository.GoalRepository
import com.martinhammer.tickdroid.data.repository.TrackRepository
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalFields
import com.martinhammer.tickdroid.domain.GoalPeriod
import com.martinhammer.tickdroid.domain.PeriodType
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Track
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder
import java.time.LocalDate

/**
 * Goal changes end to end: the requests [GoalEditor] sends (form-encoded, as the web sends them),
 * the re-read of tracks, goals and stats that follows in the same lock hold, and what lands in Room.
 */
class GoalChangesTest {

    private lateinit var rig: SyncTestRig
    private lateinit var editor: GoalEditor
    private val today = LocalDate.parse("2026-10-28")

    @Before fun setUp() {
        rig = SyncTestRig().also { it.assertSignedIn() }
        rig.today = today
        rig.goals = true
        rig.stats = true
        rig.seedServerFeatures()
        editor = GoalEditor(rig.syncManager, rig.api, rig.serverFeatures, rig.json, rig.clock)
    }

    @After fun tearDown() {
        rig.shutdown()
    }

    private fun ok(data: String) = """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":$data}}"""
    private fun error(code: Int, reason: String, message: String) =
        """{"ocs":{"meta":{"status":"failure","statuscode":$code,"message":""},"data":{"reason":"$reason","message":"$message"}}}"""

    private fun tracks(archivedAt: String? = null) = ok(
        """[{"id":30,"name":"Run","type":"boolean","sortOrder":1,"private":false,""" +
            """"archivedAt":${archivedAt?.let { "\"$it\"" } ?: "null"}}]""",
    )
    private val goal = """{"id":1,"trackId":30,"versions":[{"id":11,"goalId":1,"comparison":"atLeast","value":3,""" +
        """"period":{"type":"calendar","unit":"week","count":1},"since":"2026-10-05","until":null}]}"""
    private val stats = ok("""[{"trackId":30,"maxValue":1,"goals":[]}]""")

    private val weekly = GoalFields(Comparison.AtLeast, 3, null, null, GoalPeriod.of(PeriodUnit.Week, 1))

    /** The re-read every change ends with: tracks, goals, stats. */
    private fun enqueueReRead(goals: String = "[$goal]", tracksJson: String = tracks()) {
        rig.enqueueJson(tracksJson)
        rig.enqueueJson(ok(goals))
        rig.enqueueJson(stats)
    }

    private suspend fun seed(goals: String = "[]"): Track {
        rig.enqueueJson(tracks())
        rig.enqueueJson(ok("[]"))
        rig.enqueueJson(ok(goals))
        rig.enqueueJson(stats)
        rig.syncManager.pull(today.minusDays(30), today)
        repeat(4) { rig.takeApiRequest() }
        return TrackRepository(rig.db.trackDao(), rig.db.trackOptionDao()).observeAllTracks().first().single()
    }

    private suspend fun storedGoal(track: Track): Goal? =
        GoalRepository(rig.db.goalDao(), rig.db.goalStatsDao()).observeGoals().first()[track.localId]

    private fun form(body: String): Map<String, List<String>> =
        body.split("&").filter { it.isNotEmpty() }.map { it.split("=", limit = 2) }
            .groupBy({ URLDecoder.decode(it[0], "UTF-8") }, { URLDecoder.decode(it.getOrElse(1) { "" }, "UTF-8") })

    private fun assertReRead() {
        assertTrue(rig.takeApiRequest().path!!.startsWith("/ocs/v2.php/apps/tickbuddy/api/tracks"))
        assertEquals("/ocs/v2.php/apps/tickbuddy/api/goals", rig.takeApiRequest().path)
        assertTrue(rig.takeApiRequest().path!!.contains("/stats?today=$today"))
    }

    @Test fun create_postsTheFormWithoutPeriodType_withTheKey_thenReReads() = runTest {
        rig.idempotencyKey = true
        rig.seedServerFeatures()
        val track = seed()
        rig.enqueueJson(ok(goal), code = 201)
        enqueueReRead()

        assertEquals(GoalChange.Done, editor.create(track, null, weekly, today, "8e03978e-40d5-43e8-bc93-6894a57f9324"))

        val post = rig.takeApiRequest()
        assertEquals("POST", post.method)
        assertEquals("/ocs/v2.php/apps/tickbuddy/api/goals", post.path)
        assertEquals("\"8e03978e-40d5-43e8-bc93-6894a57f9324\"", post.getHeader("Idempotency-Key"))
        val fields = form(post.body.readUtf8())
        assertEquals(listOf("30"), fields["trackId"])
        assertEquals(listOf("atLeast"), fields["comparison"])
        assertEquals(listOf("3"), fields["value"])
        assertEquals(listOf("week"), fields["period[unit]"])
        assertEquals(listOf("1"), fields["period[count]"])
        assertEquals(listOf(today.toString()), fields["since"])
        assertFalse("no period[type] without goalsUntilMet", "period[type]" in fields)
        assertFalse("value2" in fields || "aggregate" in fields || "options[]" in fields)
        assertReRead()
        assertEquals(11L, storedGoal(track)?.currentVersion(today)?.serverId)
    }

    @Test fun withGoalsUntilMet_everyWriteSendsThePeriodType() = runTest {
        rig.goalsUntilMet = true
        rig.seedServerFeatures()
        val track = seed("[$goal]")
        val stored = storedGoal(track)!!
        val version = stored.versions.single()
        suspend fun typeSent(change: suspend () -> GoalChange): Pair<String, List<String>?> {
            rig.enqueueJson(ok(goal))
            enqueueReRead()
            assertEquals(GoalChange.Done, change())
            val request = rig.takeApiRequest()
            val type = form(request.body.readUtf8())["period[type]"]
            assertReRead()
            return request.method!! to type
        }
        val untilMet = weekly.copy(period = GoalPeriod(PeriodType.UntilMet, PeriodUnit.Day, 10))
        assertEquals("POST" to listOf("untilMet"), typeSent { editor.create(track, null, untilMet, today, null) })
        assertEquals(
            "POST" to listOf("fixed"),
            typeSent { editor.newFromToday(track, stored, weekly.copy(period = GoalPeriod.of(PeriodUnit.Day, 10)), null) },
        )
        // A Fix that turns the setting off says so: without a type the server would keep untilMet.
        assertEquals("PUT" to listOf("calendar"), typeSent { editor.fix(track, stored, version, weekly) })
    }

    @Test fun aLostAnswer_theSecondPressSendsTheSameKey_withoutTheFlagNoKey() = runTest {
        rig.idempotencyKey = true
        rig.seedServerFeatures()
        val track = seed()
        rig.enqueue(MockResponse().setResponseCode(201).setBody(ok(goal)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        enqueueReRead()
        val first = editor.create(track, null, weekly, today, "k-1")
        assertTrue(first is GoalChange.Failed)
        val firstKey = rig.takeApiRequest().getHeader("Idempotency-Key")
        assertReRead()

        rig.enqueueJson(ok(goal), code = 201)
        enqueueReRead()
        editor.create(track, null, weekly, today, "k-1")
        assertEquals(firstKey, rig.takeApiRequest().getHeader("Idempotency-Key"))
        assertReRead()

        rig.idempotencyKey = false
        rig.seedServerFeatures()
        rig.enqueueJson(ok(goal), code = 201)
        enqueueReRead()
        editor.create(track, null, weekly, today, "k-2")
        assertNull(rig.takeApiRequest().getHeader("Idempotency-Key"))
    }

    @Test fun goalExists_showsTheServersMessage_andTheReReadShowsTheGoal() = runTest {
        val track = seed()
        rig.enqueueJson(error(409, "goalExists", "This track already has a goal"), code = 409)
        enqueueReRead()

        assertEquals(GoalChange.Failed("This track already has a goal"), editor.create(track, null, weekly, today, null))
        rig.takeApiRequest()
        assertReRead()
        assertEquals(1L, storedGoal(track)?.serverId)
    }

    @Test fun archivedElsewhere_423_showsTheMessage_andTheReReadArchivesTheTrack() = runTest {
        val track = seed("[$goal]")
        val stored = storedGoal(track)!!
        rig.enqueueJson(error(423, "archived", "This track is archived"), code = 423)
        enqueueReRead(tracksJson = tracks(archivedAt = "2026-10-27"))

        val result = editor.fix(track, stored, stored.versions.single(), weekly.copy(value = 4))

        assertEquals(GoalChange.Failed("This track is archived"), result)
        val put = rig.takeApiRequest()
        assertEquals("PUT", put.method)
        assertEquals("/ocs/v2.php/apps/tickbuddy/api/goals/1/versions/11", put.path)
        assertEquals(listOf("4"), form(put.body.readUtf8())["value"])
        assertReRead()
        assertEquals("2026-10-27", rig.db.trackDao().getAll().single().archivedAt)
    }

    @Test fun end_sendsUntilToday_orDeletesAVersionThatStartedToday() = runTest {
        val track = seed("[$goal]")
        val stored = storedGoal(track)!!
        rig.enqueueJson(ok(goal))
        enqueueReRead()
        editor.end(stored, stored.versions.single())
        val put = rig.takeApiRequest()
        assertEquals("PUT", put.method)
        assertEquals(mapOf("until" to listOf(today.toString())), form(put.body.readUtf8()))
        assertReRead()

        rig.enqueueStatus(204)
        enqueueReRead(goals = "[]")
        assertEquals(GoalChange.Done, editor.end(stored, stored.versions.single().copy(since = today)))
        val delete = rig.takeApiRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/ocs/v2.php/apps/tickbuddy/api/goals/1/versions/11", delete.path)
        assertReRead()
        assertNull("the only version went, and the goal with it", storedGoal(track))
    }

    @Test fun deleteGoal_204_theGoalLeavesRoom() = runTest {
        val track = seed("[$goal]")
        rig.enqueueStatus(204)
        enqueueReRead(goals = "[]")

        assertEquals(GoalChange.Done, editor.delete(storedGoal(track)!!))

        val delete = rig.takeApiRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/ocs/v2.php/apps/tickbuddy/api/goals/1", delete.path)
        assertReRead()
        assertNull(storedGoal(track))
        assertTrue(rig.db.goalDao().getVersions().isEmpty())
    }
}
