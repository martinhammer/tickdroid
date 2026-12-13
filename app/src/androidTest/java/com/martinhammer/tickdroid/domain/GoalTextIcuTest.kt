package com.martinhammer.tickdroid.domain

import androidx.test.platform.app.InstrumentationRegistry
import com.martinhammer.tickdroid.ui.common.IcuGoalFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Every case of Tickbuddy's `tests/fixtures/goal-texts.json` (main at 4e8f317, the "met when
 * certain" fix after v3.3.0) through the phone's own formatter in British English, so the ICU dates and numbers Tickdroid shows are held to the
 * web's English. `src/androidTest/assets/goal-texts.json` is a copy: replace it from Tickbuddy
 * when the web's texts change, never edit it.
 */
class GoalTextIcuTest {

    @Test fun everyFixtureCasePasses_throughIcu() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val fixture = context.assets.open("goal-texts.json").bufferedReader().use { it.readText() }
        val (cases, mismatches) = GoalTextFixture.run(fixture, IcuGoalFormat(Locale.UK))
        assertEquals(97, cases)
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }
}
