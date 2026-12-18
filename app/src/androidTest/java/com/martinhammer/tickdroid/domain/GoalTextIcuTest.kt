package com.martinhammer.tickdroid.domain

import androidx.test.platform.app.InstrumentationRegistry
import com.martinhammer.tickdroid.ui.common.IcuGoalFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/**
 * Every case of Tickbuddy's `tests/fixtures/goal-texts.json` (with goals that wait until
 * they're met) through the phone's own formatter in the case's locale (British English, or US
 * English for its dates), so the ICU dates and numbers Tickdroid shows are held to the web's
 * English. `src/androidTest/assets/goal-texts.json` is a copy: replace it from Tickbuddy
 * when the web's texts change, never edit it.
 */
class GoalTextIcuTest {

    @Test fun everyFixtureCasePasses_throughIcu() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = context.assets.open("goal-texts.json").bufferedReader().use { it.readText() }
        val (cases, mismatches) = GoalTextFixture.run(fixture, ::IcuGoalFormat)
        assertEquals(130, cases)
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    @Test fun onlyTheCommaAfterTheWeekdayGoes() {
        val day = LocalDate.of(2026, 12, 16)
        val full = DateParts(weekday = Width.Short, month = Width.Short, year = true)
        assertEquals("Wed Dec 16, 2026", IcuGoalFormat(Locale.US).date(day, full))
        assertEquals("Wednesday Dec 16, 2026", IcuGoalFormat(Locale.US).date(day, full.copy(weekday = Width.Long)))
        assertEquals("Dec 16, 2026", IcuGoalFormat(Locale.US).date(day, full.copy(weekday = null)))
        assertEquals("Wed 16 Dec 2026", IcuGoalFormat(Locale.UK).date(day, full))
    }

    @Test fun dayBeforeMonth_followsTheLocale() {
        listOf("en-GB", "de-DE", "es-ES", "fi-FI").forEach { assertTrue(it, IcuGoalFormat(Locale.forLanguageTag(it)).dayBeforeMonth) }
        listOf("en-US", "hu-HU", "ja-JP").forEach { assertFalse(it, IcuGoalFormat(Locale.forLanguageTag(it)).dayBeforeMonth) }
    }
}
