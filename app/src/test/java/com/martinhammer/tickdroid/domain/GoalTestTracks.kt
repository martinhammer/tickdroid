package com.martinhammer.tickdroid.domain

import java.time.LocalDate

// The web's test tracks and helpers (goals.test.ts), for GoalTextTest and GoalDraftTest.

internal val yesNoTrack = Track(1, 3, "Exercise", TrackType.YesNo, 1, false)
internal val counterTrack = yesNoTrack.copy(type = TrackType.Counter)
internal val kmTrack = yesNoTrack.copy(type = TrackType.Number, unit = "km", decimalPlaces = 0, allowNegative = false)
internal val kgTrack = yesNoTrack.copy(type = TrackType.Number, unit = "kg", decimalPlaces = 1, allowNegative = false)
internal val moodTrack = yesNoTrack.copy(
    type = TrackType.Choice,
    options = listOf("Awful", "Bad", "OK", "Good", "Great", "Excellent"),
    orderedScale = true,
)

internal val WEEK = GoalPeriod.of(PeriodUnit.Week, 1)
internal fun period(unit: PeriodUnit, count: Int) = GoalPeriod.of(unit, count)
internal fun untilMet(unit: PeriodUnit, count: Int) = GoalPeriod(PeriodType.UntilMet, unit, count)
internal fun d(text: String): LocalDate = LocalDate.parse(text)

internal fun goal(
    comparison: Comparison = Comparison.AtLeast,
    value: Long = 3,
    value2: Long? = null,
    aggregate: Aggregate? = null,
    period: GoalPeriod = WEEK,
    options: List<Int> = emptyList(),
) = GoalFields(comparison, value, value2, aggregate, period, options)

internal const val MONDAY = 1
