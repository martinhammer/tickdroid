package com.martinhammer.tickdroid.ui.settings

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.viewinterop.AndroidView
import com.martinhammer.tickdroid.ui.common.ABOUT_GOALS
import com.martinhammer.tickdroid.ui.common.HelpSheet
import com.martinhammer.tickdroid.ui.common.aboutGoalsParagraphs
import com.martinhammer.tickdroid.ui.theme.TickdroidTheme
import org.junit.Rule
import org.junit.Test

/**
 * Help sheets scroll (§6.4, Martin 14 Dec): at a large font size About goals runs past the bottom
 * of the screen, and its last paragraph must still be reachable.
 */
class HelpSheetScrollTest {

    @get:Rule val rule = createComposeRule()

    @Test fun aboutGoals_lastParagraph_scrollsIntoView_atLargeFontScale() {
        rule.setContent {
            // ModalBottomSheet opens its own window, whose density comes from the hosting view's
            // Context, not from LocalDensity: so the font scale goes in through a wrapped Context.
            // 3x, beyond Android's 2x maximum: shortened (14 Dec), About goals fits a tall phone
            // screen at 2x, and the test needs a sheet longer than the screen it runs on.
            AndroidView(factory = { context ->
                val config = Configuration(context.resources.configuration).apply { fontScale = 3f }
                val scaled = ContextThemeWrapper(context, 0).apply { applyOverrideConfiguration(config) }
                ComposeView(scaled).apply {
                    setContent {
                        TickdroidTheme {
                            HelpSheet(title = ABOUT_GOALS, paragraphs = aboutGoalsParagraphs("Monday", untilMet = true), onDismiss = {})
                        }
                    }
                }
            })
        }
        val last = rule.onNodeWithText(aboutGoalsParagraphs("Monday", untilMet = true).last().text, substring = true)
        // Proves the scale reached the sheet: the paragraph starts off screen.
        last.assertIsNotDisplayed()
        last.performScrollTo().assertIsDisplayed()
    }
}
