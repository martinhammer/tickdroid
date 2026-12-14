package com.martinhammer.tickdroid.ui.today

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a press on the goal badge decides whether it opens or closes the tooltip. */
class BadgePressTest {

    @Test fun `closed and not just dismissed - the press opens`() {
        assertFalse(BadgePress().openAtPress(open = false, now = 10_000))
    }

    @Test fun `open when the press began - the press closes`() {
        assertTrue(BadgePress().openAtPress(open = true, now = 10_000))
    }

    @Test fun `dismissed as an outside tap by this same press - still counts as open`() {
        val press = BadgePress().apply { dismissedAt = 10_000 }
        assertTrue(press.openAtPress(open = false, now = 10_005))
    }

    @Test fun `dismissed long before - the press opens`() {
        val press = BadgePress().apply { dismissedAt = 10_000 }
        assertFalse(press.openAtPress(open = false, now = 12_000))
    }
}
