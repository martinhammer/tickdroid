package com.martinhammer.tickdroid.data.sync

import com.martinhammer.tickdroid.data.remote.OcsBody
import com.martinhammer.tickdroid.data.remote.OcsEnvelope
import com.martinhammer.tickdroid.data.remote.OcsMeta
import com.martinhammer.tickdroid.data.remote.TickbuddyApi
import com.martinhammer.tickdroid.data.remote.dto.GoalDto
import com.martinhammer.tickdroid.data.remote.dto.PreferencesDto
import com.martinhammer.tickdroid.data.time.Clock
import com.martinhammer.tickdroid.domain.Aggregate
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalFields
import com.martinhammer.tickdroid.domain.GoalPeriod
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.PeriodType
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.time.LocalDate
import javax.net.ssl.SSLHandshakeException

class GoalEditorTest {

    private val api = mockk<TickbuddyApi>(relaxed = true)
    private val syncManager = mockk<SyncManager>()
    private val idempotency = MutableStateFlow(true)
    private val untilMet = MutableStateFlow(false)
    private val storedWeekStart = MutableStateFlow<Int?>(null)
    private val features = mockk<ServerFeatures>(relaxed = true) {
        every { idempotencyKey } returns idempotency
        every { goalsUntilMet } returns untilMet
        every { firstDayOfWeek } returns storedWeekStart
    }
    private val today = LocalDate.of(2026, 12, 9)
    private val clock = object : Clock {
        override fun today(): LocalDate = this@GoalEditorTest.today
        override fun nowMillis() = 0L
    }
    private val editor = GoalEditor(syncManager, api, features, Json { ignoreUnknownKeys = true }, clock)

    private val yesNo = Track(1, 10, "Run", TrackType.YesNo, 0, false)
    private val number = Track(2, 11, "Weight", TrackType.Number, 1, false, decimalPlaces = 1)
    private val choice = Track(3, 12, "Mood", TrackType.Choice, 2, false, options = listOf("a", "b", "c"))
    private val weekly = GoalFields(Comparison.AtLeast, 3, null, null, GoalPeriod.of(PeriodUnit.Week, 1))
    private val current = GoalVersion(
        41, Comparison.AtLeast, 3, null, null, GoalPeriod.of(PeriodUnit.Week, 1), emptyList(), LocalDate.of(2026, 11, 30), null,
    )
    private val goal = Goal(12, 1, listOf(current))

    @Before fun setUp() {
        coEvery { syncManager.changeGoals<Any?>(any()) } coAnswers {
            firstArg<suspend (TickbuddyApi) -> Any?>().invoke(api)
        }
        coEvery { api.deleteGoal(any()) } returns Response.success(204, Unit)
        coEvery { api.deleteGoalVersion(any(), any()) } returns Response.success(204, Unit)
    }

    private fun httpError(code: Int, body: String = ""): HttpException =
        HttpException(Response.error<Any>(code, body.toResponseBody("application/json".toMediaType())))

    private fun ocsError(message: String) =
        """{"ocs":{"meta":{"status":"failure","statuscode":409,"message":""},"data":{"message":"$message","reason":"goalExists"}}}"""

    @Test fun `create on a track that never had a goal posts the goal with a quoted key`() = runTest {
        assertEquals(GoalChange.Done, editor.create(yesNo, null, weekly, today, "k1"))
        coVerify {
            api.createGoal(10, "atLeast", "3", null, null, null, "week", 1, null, "2026-12-09", "\"k1\"")
        }
    }

    @Test fun `create after End goal adds a version from the date picked`() = runTest {
        val ended = goal.copy(versions = listOf(current.copy(until = LocalDate.of(2026, 12, 2))))
        editor.create(yesNo, ended, weekly, LocalDate.of(2026, 12, 4), "k1")
        coVerify { api.addGoalVersion(12, "atLeast", "3", null, null, null, "week", 1, null, "2026-12-04", "\"k1\"") }
    }

    @Test fun `no key without the idempotencyKey flag`() = runTest {
        idempotency.value = false
        editor.create(yesNo, null, weekly, today, "k1")
        coVerify { api.createGoal(10, "atLeast", "3", null, null, null, "week", 1, null, "2026-12-09", null) }
    }

    @Test fun `a Number's values go up as decimals, value2 only with between, aggregate on a Number`() = runTest {
        val between = GoalFields(Comparison.Between, 70_000, 72_500, Aggregate.Average, GoalPeriod.of(PeriodUnit.Week, 1))
        editor.fix(number, goal, current, between)
        coVerify { api.fixGoalVersion(12, 41, "between", "70", "72.5", "average", null, "week", 1, null) }
        assertEquals(null, WireFields.of(number, between.copy(comparison = Comparison.AtMost), sendType = false).value2)
        assertEquals(null, WireFields.of(yesNo, between.copy(value = 3, value2 = 5), sendType = false).aggregate)
    }

    @Test fun `a Choice sends its options ascending`() = runTest {
        val fields = weekly.copy(options = listOf(3, 1), period = GoalPeriod.of(PeriodUnit.Day, 3))
        editor.newFromToday(choice, goal, fields, "k2")
        coVerify { api.addGoalVersion(12, "atLeast", "3", null, null, null, "day", 3, listOf(1, 3), "2026-12-09", "\"k2\"") }
    }

    @Test fun `with goalsUntilMet every write says the period's type`() = runTest {
        untilMet.value = true
        editor.create(yesNo, null, weekly, today, "k1")
        coVerify { api.createGoal(10, "atLeast", "3", null, null, "calendar", "week", 1, null, "2026-12-09", "\"k1\"") }
        editor.newFromToday(yesNo, goal, weekly.copy(period = GoalPeriod.of(PeriodUnit.Day, 3)), "k2")
        coVerify { api.addGoalVersion(12, "atLeast", "3", null, null, "fixed", "day", 3, null, "2026-12-09", "\"k2\"") }
        editor.fix(yesNo, goal, current, weekly.copy(period = GoalPeriod(PeriodType.UntilMet, PeriodUnit.Day, 10)))
        coVerify { api.fixGoalVersion(12, 41, "atLeast", "3", null, null, "untilMet", "day", 10, null) }
    }

    @Test fun `end sends until today, or deletes a version that started today`() = runTest {
        editor.end(goal, current)
        coVerify { api.endGoalVersion(12, 41, "2026-12-09") }
        editor.end(goal, current.copy(since = today))
        coVerify { api.deleteGoalVersion(12, 41) }
    }

    @Test fun `deletes`() = runTest {
        assertEquals(GoalChange.Done, editor.delete(goal))
        assertEquals(GoalChange.Done, editor.deleteVersion(goal, current))
        coVerify { api.deleteGoal(12) }
        coVerify { api.deleteGoalVersion(12, 41) }
    }

    @Test fun `errors - the server's message, else the action's fallback`() = runTest {
        coEvery { api.createGoal(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } throws
            httpError(409, ocsError("This track already has a goal"))
        assertEquals(GoalChange.Failed("This track already has a goal"), editor.create(yesNo, null, weekly, today, null))
        coEvery { api.endGoalVersion(any(), any(), any()) } throws httpError(500, "<html>")
        assertEquals(GoalChange.Failed("Could not end the goal"), editor.end(goal, current))
        coEvery { api.deleteGoal(any()) } returns Response.error(423, "".toResponseBody(null))
        assertEquals(GoalChange.Failed("Could not delete the goal"), editor.delete(goal))
    }

    @Test fun `401 signs out, TLS before IO`() = runTest {
        coEvery { api.deleteGoal(any()) } throws httpError(401)
        assertEquals(GoalChange.SignedOut, editor.delete(goal))
        coEvery { api.deleteGoal(any()) } throws SSLHandshakeException("PKIX")
        assertEquals(GoalChange.Failed("Could not delete the goal. The server's certificate isn't trusted."), editor.delete(goal))
        coEvery { api.deleteGoal(any()) } throws IOException("timeout")
        assertEquals(GoalChange.Failed("Could not delete the goal. Check your connection and try again."), editor.delete(goal))
    }

    @Test fun `weekStart stores what it reads, else the value last read`() = runTest {
        coEvery { api.getPreferences() } returns OcsEnvelope(OcsBody(OcsMeta("ok", 200), PreferencesDto(firstDayOfWeek = 1)))
        assertEquals(1, editor.weekStart())
        verify { features.storeFirstDayOfWeek(1) }
        coEvery { api.getPreferences() } throws IOException("offline")
        storedWeekStart.value = 0
        assertEquals(0, editor.weekStart())
        storedWeekStart.value = null
        assertEquals(null, editor.weekStart())
    }

    @Suppress("unused")
    private fun ok(dto: GoalDto) = OcsEnvelope(OcsBody(OcsMeta("ok", 200), dto))
}
