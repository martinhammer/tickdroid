package com.martinhammer.tickdroid.ui.common

import android.icu.text.DateFormat
import android.icu.util.TimeZone
import android.text.format.DateFormat as AndroidDateFormat
import com.martinhammer.tickdroid.domain.DateParts
import com.martinhammer.tickdroid.domain.GoalFormat
import com.martinhammer.tickdroid.domain.Width
import com.martinhammer.tickdroid.domain.formatNumber
import java.text.FieldPosition
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale

/**
 * Goal texts' numbers and dates in the phone's language (decision 10h): numbers through
 * [formatNumber] with grouping, dates through ICU skeletons (the phone's own order and month
 * names), each without the comma right after its weekday, as the web's `format` does. Held to the
 * shared fixture in British and US English by `GoalTextIcuTest`.
 */
class IcuGoalFormat(private val locale: Locale) : GoalFormat {

    override fun number(milli: Long, places: Int): String = formatNumber(milli, places, locale, grouping = true)

    override fun count(n: Long): String = NumberFormat.getIntegerInstance(locale).format(n)

    override fun date(day: LocalDate, parts: DateParts): String {
        val skeleton = buildString {
            when (parts.weekday) {
                Width.Short -> append("EEE")
                Width.Long -> append("EEEE")
                null -> {}
            }
            if (parts.day) append("d")
            when (parts.month) {
                Width.Short -> append("MMM")
                Width.Long -> append("MMMM")
                null -> {}
            }
            if (parts.year) append("y")
        }
        val formatter = DateFormat.getInstanceForSkeleton(skeleton, locale).apply { timeZone = TimeZone.GMT_ZONE }
        val weekday = FieldPosition(DateFormat.Field.DAY_OF_WEEK)
        val text = formatter.format(Date.from(day.atStartOfDay().toInstant(ZoneOffset.UTC)), StringBuffer(), weekday)
        // Both ends stay 0 when there is no weekday
        if (weekday.endIndex > 0 && text.getOrNull(weekday.endIndex) == ',') text.deleteCharAt(weekday.endIndex)
        return text.toString()
    }

    override val dayBeforeMonth: Boolean by lazy {
        // Without quoted words, whose letters aren't fields ("d 'de' MMM")
        val fields = AndroidDateFormat.getBestDateTimePattern(locale, "dMMM").replace(Regex("'[^']*'"), "")
        // A month standing alone is written L
        fields.indexOf('d') < fields.indexOfFirst { it == 'M' || it == 'L' }
    }
}
