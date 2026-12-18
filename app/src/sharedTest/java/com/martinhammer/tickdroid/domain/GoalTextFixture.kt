package com.martinhammer.tickdroid.domain

import com.martinhammer.tickdroid.data.sync.goalPlaces
import com.martinhammer.tickdroid.data.sync.goalValueFor
import com.martinhammer.tickdroid.data.sync.readAmount
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.time.LocalDate
import java.util.Locale

/**
 * Runs Tickbuddy's shared goal-text fixture (`tests/fixtures/goal-texts.json`, copied unchanged)
 * through [GoalText]: the sentence and a version's dates, and with stats the open period, progress,
 * state, goal streak, Today's line and the summary, built with the web's own joins. Shared by GoalTextFixtureTest (JVM) and
 * GoalTextIcuTest (the phone's ICU).
 */
object GoalTextFixture {

    /** One expectation that didn't hold: "case name: field: wanted ≠ got". */
    data class Mismatch(val case: String, val field: String, val want: String, val got: String) {
        override fun toString() = "$case: $field: \"$want\" ≠ \"$got\""
    }

    /**
     * The mismatches, and how many cases ran. [formatFor] gives the formatter for a case's `locale`
     * (en-GB when the case has none), or null to skip the case.
     */
    fun run(fixture: String, formatFor: (locale: Locale) -> GoalFormat?): Pair<Int, List<Mismatch>> {
        val cases = Json.parseToJsonElement(fixture).jsonObject.getValue("cases").jsonArray
        val mismatches = mutableListOf<Mismatch>()
        var ran = 0
        for (element in cases) {
            val case = element.jsonObject
            val text = GoalText(formatFor(Locale.forLanguageTag(case.str("locale") ?: "en-GB")) ?: continue)
            ran++
            val name = case.str("name")!!
            val today = LocalDate.parse(case.str("today"))
            val track = track(case.getValue("track").jsonObject)
            val version = case.getValue("version").jsonObject
            val fields = fields(version, track)
            val expect = case.getValue("expect").jsonObject
            fun check(field: String, got: () -> String) {
                val want = expect.str(field) ?: return
                val value = got()
                if (value != want) mismatches += Mismatch(name, field, want, value)
            }
            check("sentence") { text.goalSentence(fields, track) }
            check("dates") { text.versionDatesText(LocalDate.parse(version.str("since")), version.str("until")?.let(LocalDate::parse)) }
            val stats = case["stats"]?.takeUnless { it is JsonNull }?.jsonObject ?: continue
            val standing = standing(stats, track, today)
            val parts = text.goalLineParts(standing, fields, track, today)
            check("thisPeriod") { text.thisPeriodText(fields.period, standing.period, today) }
            check("progress") { parts.progress }
            check("state") { parts.state }
            check("streak") { parts.streak }
            check("line") { parts.text }
            check("summary") { text.goalSummary(standing, fields, track, today) }
        }
        return ran to mismatches
    }

    private fun track(json: JsonObject): Track {
        val options = (json["options"] as? kotlinx.serialization.json.JsonArray).orEmpty()
            .map { it.jsonObject }
            .sortedBy { it.getValue("value").jsonPrimitive.int }
            .map { it.str("label")!! }
        return Track(
            localId = 1,
            serverId = 3,
            name = "Exercise",
            type = TrackType.fromWire(json.str("type")!!),
            sortOrder = 1,
            private = false,
            unit = json.str("unit"),
            decimalPlaces = json["decimalPlaces"]?.jsonPrimitive?.intOrNull,
            options = options,
        )
    }

    private fun fields(json: JsonObject, track: Track): GoalFields {
        val period = json.getValue("period").jsonObject
        return GoalFields(
            comparison = Comparison.fromWire(json.str("comparison"))!!,
            value = goalValueFor(track.type, json["value"])!!,
            value2 = goalValueFor(track.type, json["value2"]),
            aggregate = Aggregate.fromWire(json.str("aggregate")),
            period = GoalPeriod(
                PeriodType.fromWire(period.str("type"))!!,
                PeriodUnit.fromWire(period.str("unit"))!!,
                period.getValue("count").jsonPrimitive.int,
            ),
            options = goalPlaces(json["options"]),
        )
    }

    private fun standing(json: JsonObject, track: Track, today: LocalDate): GoalStanding {
        val period = json["period"]?.takeUnless { it is JsonNull }?.jsonObject
        val run = json["current"]?.takeUnless { it is JsonNull }?.jsonObject
        return GoalStanding(
            goalId = json.getValue("goalId").jsonPrimitive.long,
            asOf = today,
            versionId = json["versionId"]?.jsonPrimitive?.takeUnless { it is JsonNull }?.long,
            period = period?.let { PeriodRange(LocalDate.parse(it.str("from")), LocalDate.parse(it.str("to"))) },
            progress = readAmount(track.type, json["progress"])!!.value,
            state = json.str("state")?.let(GoalState::fromWire),
            remaining = readAmount(track.type, json["remaining"])!!.value,
            daysLeft = json["daysLeft"]?.jsonPrimitive?.intOrNull,
            run = run?.let { GoalRun(it.getValue("isStreak").jsonPrimitive.boolean, it.getValue("length").jsonPrimitive.int) },
            periodsMet = json["periodsMet"]?.jsonPrimitive?.intOrNull ?: 0,
            periodsEvaluated = json["periodsEvaluated"]?.jsonPrimitive?.intOrNull ?: 0,
            windowFrom = null,
            base = null,
        )
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonElement)?.takeUnless { it is JsonNull }?.jsonPrimitive?.content
}
