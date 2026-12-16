package com.martinhammer.tickdroid.domain

import java.time.LocalDate
import java.util.Locale

/**
 * British English as the web's `Intl` (en-GB) writes it, by hand, so goal texts run on the JVM
 * without Android's ICU: "30 Nov 2026", "Mon 7 Dec 2026", "Monday 1 Jun 2026", "December 2026",
 * September as "Sept" (as the fixture's September case has it).
 */
object FixtureGoalFormat : GoalFormat {
    private val shortMonths = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sept", "Oct", "Nov", "Dec")
    private val longMonths = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )
    private val longDays = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    override fun number(milli: Long, places: Int): String = formatNumber(milli, places, Locale.UK, grouping = true)

    override fun count(n: Long): String = String.format(Locale.UK, "%,d", n)

    override val dayBeforeMonth = true

    override fun date(day: LocalDate, parts: DateParts): String = buildList {
        val weekday = longDays[day.dayOfWeek.value - 1]
        when (parts.weekday) {
            Width.Short -> add(weekday.take(3))
            Width.Long -> add(weekday)
            null -> {}
        }
        if (parts.day) add(day.dayOfMonth.toString())
        when (parts.month) {
            Width.Short -> add(shortMonths[day.monthValue - 1])
            Width.Long -> add(longMonths[day.monthValue - 1])
            null -> {}
        }
        if (parts.year) add(day.year.toString())
    }.joinToString(" ")
}
