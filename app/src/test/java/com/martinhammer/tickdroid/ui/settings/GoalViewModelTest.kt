package com.martinhammer.tickdroid.ui.settings

import androidx.lifecycle.SavedStateHandle
import com.martinhammer.tickdroid.data.network.NetworkMonitor
import com.martinhammer.tickdroid.data.repository.GoalRepository
import com.martinhammer.tickdroid.data.repository.TrackRepository
import com.martinhammer.tickdroid.data.sync.GoalChange
import com.martinhammer.tickdroid.data.sync.GoalEditor
import com.martinhammer.tickdroid.data.sync.ServerFeatures
import com.martinhammer.tickdroid.data.time.Clock
import com.martinhammer.tickdroid.domain.Aggregate
import com.martinhammer.tickdroid.domain.Comparison
import com.martinhammer.tickdroid.domain.FixtureGoalFormat
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalDraft
import com.martinhammer.tickdroid.domain.GoalDraftField
import com.martinhammer.tickdroid.domain.GoalFields
import com.martinhammer.tickdroid.domain.GoalPeriod
import com.martinhammer.tickdroid.domain.GoalStanding
import com.martinhammer.tickdroid.domain.GoalText
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.GoalVersionResult
import com.martinhammer.tickdroid.domain.PeriodType
import com.martinhammer.tickdroid.domain.PeriodUnit
import com.martinhammer.tickdroid.domain.Track
import com.martinhammer.tickdroid.domain.TrackType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class GoalViewModelTest {

    private val today = LocalDate.of(2026, 12, 9) // a Wednesday
    private val track = Track(1, serverId = 10, name = "Exercise", type = TrackType.YesNo, sortOrder = 1, private = false)
    private val week = GoalPeriod.of(PeriodUnit.Week, 1)

    private fun version(id: Long = 70, since: LocalDate = LocalDate.of(2026, 11, 30), until: LocalDate? = null, value: Long = 5) =
        GoalVersion(id, Comparison.AtLeast, value, null, null, week, emptyList(), since, until)

    private val tracks = MutableStateFlow(listOf(track))
    private val goals = MutableStateFlow<Map<Long, Goal>>(emptyMap())
    private val standings = MutableStateFlow<Map<Long, GoalStanding>>(emptyMap())
    private val results = MutableStateFlow(mapOf(60L to GoalVersionResult(7, 8)))
    private val online = MutableStateFlow(true)
    private val goalsFlag = MutableStateFlow(true)
    private val trackRepository = mockk<TrackRepository> { every { observeAllTracks() } returns tracks }
    private val goalRepository = mockk<GoalRepository> {
        every { observeGoals() } returns goals
        every { observeStandings() } returns standings
        every { observeVersionResults(any()) } returns results
    }
    private val networkMonitor = mockk<NetworkMonitor> { every { isOnline } returns online }
    private val serverFeatures = mockk<ServerFeatures> {
        every { firstDayOfWeek } returns MutableStateFlow(null)
        every { goals } returns goalsFlag
        every { goalsUntilMet } returns MutableStateFlow(true)
    }
    private val editor = mockk<GoalEditor> { coEvery { weekStart() } returns 1 }
    private val clock = mockk<Clock> { every { today() } returns today }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private class Harness(val vm: GoalViewModel, val events: List<GoalEvent>, val handle: SavedStateHandle)

    private fun TestScope.harness(handle: SavedStateHandle = SavedStateHandle(mapOf("localId" to 1L))): Harness {
        val vm = GoalViewModel(handle, trackRepository, goalRepository, networkMonitor, editor, serverFeatures, clock)
        val events = mutableListOf<GoalEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.online.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.toList(events) }
        return Harness(vm, events, handle)
    }

    // --- Opens by itself (D3) ---

    @Test fun `New goal opens by itself for a track that never had a goal`() = runTest {
        val h = harness()
        assertEquals(GoalFormMode.New, h.vm.state.value.form?.mode)
        assertEquals(today, h.vm.state.value.form?.since)
        assertEquals(1, h.vm.state.value.weekStart)
    }

    @Test fun `it doesn't open offline, after End goal, or a second time`() = runTest {
        online.value = false
        assertNull(harness().vm.state.value.form)

        online.value = true
        goals.value = mapOf(1L to Goal(7, 1, listOf(version(until = LocalDate.of(2026, 12, 7)))))
        assertNull(harness().vm.state.value.form)

        goals.value = emptyMap()
        val handle = SavedStateHandle(mapOf("localId" to 1L, "goal.autoOpened" to true))
        assertNull(harness(handle).vm.state.value.form)
    }

    // --- Save ---

    @Test fun `a failed check shows the messages and moves focus, with no request`() = runTest {
        val h = harness()
        h.vm.updateDraft(GoalDraft(value = "9"))
        h.vm.save(firstDay = 1)
        assertEquals(
            "Yes/No and Choice goals take a whole number of days, 0 to 7 per week",
            h.vm.state.value.errors[GoalDraftField.Value],
        )
        assertEquals(listOf<GoalEvent>(GoalEvent.FocusField(GoalDraftField.Value)), h.events)
        // From then on every change is checked again.
        h.vm.updateDraft(GoalDraft(value = "5"))
        assertTrue(h.vm.state.value.errors.isEmpty())
        coVerify(exactly = 0) { editor.create(any(), any(), any(), any(), any()) }
    }

    @Test fun `Add goal sends the start date and the same key on a second press`() = runTest {
        val keys = mutableListOf<String?>()
        coEvery { editor.create(track, null, any(), LocalDate.of(2026, 12, 1), captureNullable(keys)) } returnsMany
            listOf(GoalChange.Failed("Could not save the goal. Check your connection and try again."), GoalChange.Done)
        val h = harness()
        h.vm.updateDraft(GoalDraft(value = "5"))
        h.vm.setSince(LocalDate.of(2026, 12, 1))
        h.vm.save(firstDay = 1)
        assertNotNull(h.vm.state.value.form)
        assertEquals(false, h.vm.state.value.saving)
        h.vm.save(firstDay = 1)
        assertEquals(2, keys.size)
        assertEquals(keys[0], keys[1])
        assertEquals(
            listOf(GoalEvent.Toast("Could not save the goal. Check your connection and try again."), GoalEvent.FormDone),
            h.events,
        )
        // Saving until the sheet has gone, then the form goes.
        assertEquals(true, h.vm.state.value.saving)
        h.vm.closeForm()
        assertNull(h.vm.state.value.form)
        assertEquals(false, h.vm.state.value.saving)
    }

    @Test fun `a start date after today is never sent`() = runTest {
        val h = harness()
        h.vm.updateDraft(GoalDraft(value = "5"))
        h.vm.setSince(today.plusDays(1))
        h.vm.save(firstDay = 1)
        coVerify(exactly = 0) { editor.create(any(), any(), any(), any(), any()) }
    }

    @Test fun `an unchanged Change goal closes with no request`() = runTest {
        goals.value = mapOf(1L to Goal(7, 1, listOf(version())))
        val h = harness()
        h.vm.openChange(GoalDraft(value = "5"))
        h.vm.save(firstDay = 1)
        assertEquals(listOf<GoalEvent>(GoalEvent.FormDone), h.events)
        coVerify(exactly = 0) { editor.fix(any(), any(), any(), any()) }
    }

    @Test fun `after a finished period Save makes a new goal from today, or fixes when chosen`() = runTest {
        val goal = Goal(7, 1, listOf(version()))
        goals.value = mapOf(1L to goal)
        val fields = slot<GoalFields>()
        coEvery { editor.newFromToday(track, goal, capture(fields), any()) } returns GoalChange.Done
        coEvery { editor.fix(track, goal, goal.versions[0], any()) } returns GoalChange.Done
        val h = harness()
        h.vm.openChange(GoalDraft(value = "4"))
        h.vm.save(firstDay = 1)
        assertEquals(4L, fields.captured.value)
        h.vm.closeForm()

        h.vm.openChange(GoalDraft(value = "3"))
        h.vm.setFix(true)
        h.vm.save(firstDay = 1)
        coVerify { editor.fix(track, goal, goal.versions[0], match { it.value == 3L }) }
    }

    @Test fun `within the goal's first period Save fixes it`() = runTest {
        val goal = Goal(7, 1, listOf(version(since = LocalDate.of(2026, 12, 7))))
        goals.value = mapOf(1L to goal)
        coEvery { editor.fix(track, goal, goal.versions[0], any()) } returns GoalChange.Done
        val h = harness()
        h.vm.openChange(GoalDraft(value = "4"))
        h.vm.save(firstDay = 1)
        coVerify { editor.fix(track, goal, goal.versions[0], match { it.value == 4L }) }
        coVerify(exactly = 0) { editor.newFromToday(any(), any(), any(), any()) }
    }

    @Test fun `an untilMet goal is fixed until the stats counted a period, then a new goal from today`() = runTest {
        val ten = GoalPeriod(PeriodType.UntilMet, PeriodUnit.Day, 10)
        val goal = Goal(7, 1, listOf(version().copy(period = ten)))
        goals.value = mapOf(1L to goal)
        coEvery { editor.fix(track, goal, goal.versions[0], any()) } returns GoalChange.Done
        coEvery { editor.newFromToday(track, goal, any(), any()) } returns GoalChange.Done
        val h = harness()
        val off = GoalDraft(value = "5", unit = PeriodUnit.Day, count = "10")
        h.vm.openChange(off)
        h.vm.save(firstDay = 1)
        // The setting turned off is a change, and says so.
        coVerify { editor.fix(track, goal, goal.versions[0], match { it.period.type == PeriodType.Fixed }) }
        h.vm.closeForm()

        results.value = mapOf(70L to GoalVersionResult(0, 1))
        h.vm.openChange(off)
        h.vm.save(firstDay = 1)
        coVerify { editor.newFromToday(track, goal, match { it.period.type == PeriodType.Fixed }, any()) }
    }

    @Test fun `an unchanged 1-day goal in total closes with no request`() = runTest {
        val km = track.copy(type = TrackType.Number, decimalPlaces = 0, allowNegative = false)
        tracks.value = listOf(km)
        val stored = version(value = 10_000).copy(aggregate = Aggregate.Sum, period = GoalPeriod.of(PeriodUnit.Day, 1))
        goals.value = mapOf(1L to Goal(7, 1, listOf(stored)))
        val h = harness()
        h.vm.openChange(GoalText(FixtureGoalFormat).draftFrom(stored.fields(km), km) { milli, _ -> (milli / 1000).toString() })
        h.vm.save(firstDay = 1)
        assertEquals(listOf<GoalEvent>(GoalEvent.FormDone), h.events)
    }

    @Test fun `offline nothing is sent`() = runTest {
        val h = harness()
        h.vm.updateDraft(GoalDraft(value = "5"))
        online.value = false
        h.vm.save(firstDay = 1)
        coVerify(exactly = 0) { editor.create(any(), any(), any(), any(), any()) }
    }

    @Test fun `the form survives being recreated`() = runTest {
        val h = harness()
        h.vm.updateDraft(GoalDraft(comparison = Comparison.Between, value = "2", value2 = "4", unit = PeriodUnit.Month, count = "2"))
        h.vm.setSince(LocalDate.of(2026, 11, 1))
        val key = h.vm.state.value.form?.key
        val again = harness(h.handle).vm.state.value.form
        assertEquals(GoalDraft(comparison = Comparison.Between, value = "2", value2 = "4", unit = PeriodUnit.Month, count = "2"), again?.draft)
        assertEquals(LocalDate.of(2026, 11, 1), again?.since)
        assertEquals(key, again?.key)
    }

    @Test fun `Next period starts and a day's own aggregate survive being recreated`() = runTest {
        val h = harness()
        val draft = GoalDraft(value = "2", oneDayAggregate = Aggregate.Sum, unit = PeriodUnit.Day, count = "10", untilMet = true)
        h.vm.updateDraft(draft)
        assertEquals(draft, harness(h.handle).vm.state.value.form?.draft)
    }

    // --- Confirms ---

    @Test fun `a failed end closes the dialogs and toasts`() = runTest {
        val goal = Goal(7, 1, listOf(version()))
        goals.value = mapOf(1L to goal)
        coEvery { editor.end(goal, goal.versions[0]) } returns GoalChange.Failed("Could not end the goal")
        val h = harness()
        h.vm.end()
        assertEquals(listOf(GoalEvent.DialogsClose, GoalEvent.Toast("Could not end the goal")), h.events)
        assertEquals(false, h.vm.state.value.ending)
    }

    @Test fun `deleting an earlier version, and its counts`() = runTest {
        val goal = Goal(7, 1, listOf(version(60, LocalDate.of(2026, 10, 5), LocalDate.of(2026, 11, 30)), version()))
        goals.value = mapOf(1L to goal)
        coEvery { editor.deleteVersion(goal, goal.versions[0]) } returns GoalChange.Done
        val h = harness()
        assertEquals(listOf(goal.versions[0]), h.vm.state.value.earlier)
        assertEquals(GoalVersionResult(7, 8), h.vm.state.value.results[60L])
        h.vm.deleteVersion(60)
        assertEquals(listOf<GoalEvent>(GoalEvent.DialogsClose), h.events)
    }

    @Test fun `the standing is used only for the current version`() = runTest {
        goals.value = mapOf(1L to Goal(7, 1, listOf(version())))
        val standing = GoalStanding(7, today, 99, null, 3, null, null, null, null, 0, 0, null, null)
        standings.value = mapOf(1L to standing)
        val h = harness()
        assertNull(h.vm.state.value.standing)
        standings.value = mapOf(1L to standing.copy(versionId = 70))
        assertEquals(70L, h.vm.state.value.standing?.versionId)
    }

    @Test fun `an archived track is not found`() = runTest {
        tracks.value = listOf(track.copy(archivedAt = LocalDate.of(2026, 12, 1)))
        val h = harness()
        assertNull(h.vm.state.value.track)
        assertNull(h.vm.state.value.form)
    }
}
