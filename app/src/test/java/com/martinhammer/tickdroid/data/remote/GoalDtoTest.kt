package com.martinhammer.tickdroid.data.remote

import com.martinhammer.tickdroid.data.remote.dto.GoalDto
import com.martinhammer.tickdroid.data.remote.dto.PreferencesDto
import com.martinhammer.tickdroid.data.remote.dto.StatsDto
import com.martinhammer.tickdroid.data.sync.Amount
import com.martinhammer.tickdroid.data.sync.goalPlaces
import com.martinhammer.tickdroid.data.sync.goalValueFor
import com.martinhammer.tickdroid.data.sync.readAmount
import com.martinhammer.tickdroid.domain.TrackType
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.add
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GoalDtoTest {

    // As NetworkModule's shared Json.
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test fun `the API's example goal decodes`() {
        val goals = json.decodeFromString(
            ListSerializer(GoalDto.serializer()),
            """[{"id":12,"trackId":7,"versions":[
                {"id":30,"goalId":12,"comparison":"atMost","value":72,"value2":null,"aggregate":"average",
                 "period":{"type":"calendar","unit":"week","count":1},"options":null,"since":"2026-10-05","until":"2026-12-02"},
                {"id":41,"goalId":12,"comparison":"between","value":70.5,"value2":72,"aggregate":"average",
                 "period":{"type":"calendar","unit":"week","count":1},"options":[2,1],"since":"2026-12-02","until":null}]}]""",
        )
        val v = goals.single().versions
        assertEquals(2, v.size)
        assertEquals("between", v[1].comparison)
        assertEquals(70_500L, goalValueFor(TrackType.Number, v[1].value))
        assertEquals(72L, goalValueFor(TrackType.Counter, v[0].value))
        assertEquals(listOf(1, 2), goalPlaces(v[1].options))
        assertNull(v[1].until)
    }

    @Test fun `every version field may be missing, and an unknown period type comes without unit`() {
        val goal = json.decodeFromString(
            GoalDto.serializer(),
            """{"id":1,"trackId":2,"versions":[{"id":3},{"id":4,"period":{"type":"rolling","window":"P10D"},"extra":true}]}""",
        )
        assertNull(goal.versions[0].comparison)
        assertNull(goal.versions[0].period)
        assertEquals("rolling", goal.versions[1].period?.type)
        assertNull(goal.versions[1].period?.unit)
        assertNull(goal.versions[1].period?.count)
    }

    @Test fun `values that can't be read are null, never a crash`() {
        assertNull(goalValueFor(TrackType.Counter, JsonPrimitive("3")))
        assertNull(goalValueFor(TrackType.Counter, JsonNull))
        assertNull(goalValueFor(TrackType.Number, JsonPrimitive(1.2345)))
        assertNull(goalValueFor(TrackType.Counter, JsonPrimitive(2.5)))
        assertEquals(emptyList<Int>(), goalPlaces(buildJsonArray { add(1); add("two") }))
        assertEquals(emptyList<Int>(), goalPlaces(JsonPrimitive(1)))
    }

    @Test fun `stats goals decode, progress above 32 bits, an unknown state, an ended goal`() {
        val stats = json.decodeFromString(
            ListSerializer(StatsDto.serializer()),
            """[{"trackId":7,"current":null,"maxValue":0,"goals":[
                {"goalId":12,"versionId":41,"period":{"from":"2026-11-30","to":"2026-12-06"},"progress":6442450941,
                 "state":"almostThere","remaining":2,"daysLeft":2,"neededAtDayStart":true,
                 "current":{"isStreak":true,"length":3,"from":"2026-11-09","to":"2026-11-29"},"longestStreak":null,
                 "periodsMet":9,"periodsEvaluated":11,"versions":[{"id":30,"periodsMet":3,"periodsEvaluated":4}]},
                {"goalId":13,"versionId":null,"period":null,"progress":null,"state":null,"remaining":null,
                 "daysLeft":null,"current":null,"periodsMet":2,"periodsEvaluated":5,"versions":[]}]},
               {"trackId":8,"maxValue":1}]""",
        )
        val g = stats[0].goals
        assertEquals(Amount(6_442_450_941L), readAmount(TrackType.Counter, g[0].progress))
        assertEquals("almostThere", g[0].state)
        assertEquals(3, g[0].current?.length)
        assertEquals(30L, g[0].versions.single().id)
        assertNull(g[1].versionId)
        assertEquals(Amount(null), readAmount(TrackType.YesNo, g[1].progress))
        assertEquals(emptyList<Any>(), stats[1].goals)
    }

    @Test fun `a Number's progress is read in thousandths, an unreadable one is refused`() {
        assertEquals(Amount(70_050L), readAmount(TrackType.Number, JsonPrimitive(70.05)))
        assertNull(readAmount(TrackType.Number, JsonPrimitive("70")))
        assertNull(readAmount(TrackType.Counter, JsonPrimitive(1.5)))
    }

    @Test fun `preferences keep only firstDayOfWeek`() {
        assertEquals(1, json.decodeFromString(PreferencesDto.serializer(), """{"journalLayoutDesktop":"x","firstDayOfWeek":1}""").firstDayOfWeek)
        assertNull(json.decodeFromString(PreferencesDto.serializer(), """{}""").firstDayOfWeek)
    }
}
