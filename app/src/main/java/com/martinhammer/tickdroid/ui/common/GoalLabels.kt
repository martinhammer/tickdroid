package com.martinhammer.tickdroid.ui.common

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em
import com.martinhammer.tickdroid.R
import com.martinhammer.tickdroid.domain.Goal
import com.martinhammer.tickdroid.domain.GoalFields
import com.martinhammer.tickdroid.domain.GoalText
import com.martinhammer.tickdroid.domain.GoalVersion
import com.martinhammer.tickdroid.domain.Track
import java.time.LocalDate
import java.util.Locale

// Goal texts that aren't worked out from a goal (the labels table G1 to G13 and figure H), in one
// place as ValueLabels. The worded ones (sentences, dates, hints) are GoalText's.

// G1, G3
internal const val GOAL_LABEL = "Goal"
internal const val NO_GOAL_YET = "No goal yet"
internal const val NO_ACTIVE_GOAL = "No active goal"
internal const val GOAL_HELP =
    "A goal is an ongoing target or expectation, with a period (day, week or month), a value and a comparison " +
        "such as “at least” or “exactly”. On the Today screen, a ring around the track's badge shows the progress."
internal const val NO_GOAL_YET_EMPTY = "No goal yet. Tap + to add one."
internal const val NO_ACTIVE_GOAL_EMPTY = "No active goal. Tap + to add one."
internal const val EARLIER_GOALS = "Earlier goals"
internal const val CHANGE_GOAL = "Change goal"
internal const val END_GOAL = "End goal"
internal const val DELETE_GOAL = "Delete goal"
internal const val NEW_GOAL = "New goal"
internal const val DELETE_THIS_GOAL = "Delete this goal"

// G4, G5
internal const val ADD_GOAL = "Add goal"
internal const val CURRENT_GOAL = "Current goal"
internal const val ENTER_A_NUMBER = "Enter a number"
internal const val FIX_THIS_GOAL = "Fix this goal"

// G14
internal const val NEXT_PERIOD_STARTS = "Next period starts"
internal const val ON_A_FIXED_SCHEDULE = "On a fixed schedule"
internal const val ON_A_FIXED_SCHEDULE_TEXT = "When the period ends"
internal const val WHEN_THE_GOAL_IS_MET = "When the goal is met"
internal const val WHEN_THE_GOAL_IS_MET_TEXT = "The day after the goal is met"

// G7
internal const val DELETE_GOAL_TITLE = "Delete goal?"
internal const val END_INSTEAD_TEXT = "To keep its results, end it instead."
internal const val DELETE_EARLIER_GOAL_TITLE = "Delete earlier goal?"

// G9
internal const val GOAL_UPDATE_REQUIRED = "Goal: $UPDATE_REQUIRED"
internal const val GOAL_UPDATE_REQUIRED_TEXT =
    "This goal uses a setting this version of Tickdroid doesn't support. Update Tickdroid to see or change it."

// G10
internal const val ABOUT_GOALS = "About goals"

// G12 and the Today line
internal const val NEEDED_TODAY = "Needed today"

/** What the target icon reads as in TalkBack where it starts a sentence (decision 10j). */
internal const val GOAL_ICON_TEXT = "Goal:"

/** G11, the ring paragraph (row 11, revised 13 Dec): Today's help with `goals`. */
internal const val GOAL_RING_PARAGRAPH =
    "A goal adds a ring around the badge. It fills up and closes when the goal is met; a ring for an " +
        "“at most” goal starts full and empties. Tap the badge for details."

/** The web's line under Fix this goal. */
internal fun fixGoalOptionText(since: String): String =
    "For a mistake. Existing results are discarded and evaluated again with the new goal, from its start date ($since)."

/**
 * About goals (figure I): four paragraphs, lead-ins bold, shortened from the web's (Martin, 14 Dec).
 * [weekday] is the server's week start by name ("(currently Monday)"), left out when unknown.
 * When the next period starts (G16) only with [untilMet], the server's `goalsUntilMet`.
 */
internal fun aboutGoalsParagraphs(weekday: String?, untilMet: Boolean): List<HelpParagraph> = listOfNotNull(
    HelpParagraph(
        lead = "Periods.",
        text = "A goal is evaluated per day, week or month, or per 2 or more of them, counted from its start date. " +
            "Weeks start on the first day of the week in your Nextcloud settings" +
            (if (weekday != null) " (currently $weekday)" else "") +
            ". Changing the period resets the goal streak.",
    ),
    HelpParagraph(
        lead = "When the next period starts.",
        text = "Normally when the period ends. “At least” and “exactly” goals can instead start it the day after " +
            "the goal is met. A period that runs late shows as overdue until the goal is met, and counts as missed.",
    ).takeIf { untilMet },
    HelpParagraph(
        lead = "What counts.",
        text = "Yes/No: the days ticked. Counter: the values added up. Number: the values added up (“in total”) " +
            "or averaged (“on average”). Choice: the days with one of the goal's options.",
    ),
    HelpParagraph(
        lead = "Comparisons.",
        text = "“At least”, “at most”, “exactly”, or “between”, which includes both numbers.",
    ),
    HelpParagraph(
        lead = "Goal streak.",
        text = "The periods in a row in which the goal was met; a goal break counts the periods missed in a row.",
    ),
)

/** A track's goal as the Goal row, Tracks settings and the Goal screen show it. */
sealed interface GoalStatus {
    /** The track never had a goal. */
    data object NoGoalYet : GoalStatus

    /** The goal has versions but none is in force (it ended). */
    data object NoActiveGoal : GoalStatus

    /** The current version uses something this Tickdroid can't read (G9): read-only. */
    data class UpdateRequired(val version: GoalVersion) : GoalStatus

    data class Current(val version: GoalVersion, val fields: GoalFields) : GoalStatus
}

/** [goal] (the track's, or null) as of [today]. */
internal fun goalStatusOf(goal: Goal?, track: Track, today: LocalDate): GoalStatus {
    if (goal == null || goal.versions.isEmpty()) return GoalStatus.NoGoalYet
    val current = goal.currentVersion(today) ?: return GoalStatus.NoActiveGoal
    val fields = current.fields(track) ?: return GoalStatus.UpdateRequired(current)
    return GoalStatus.Current(current, fields)
}

/** The Goal row's second line (G1), without the target: the sentence or the status's words. */
internal fun goalRowText(status: GoalStatus, track: Track, text: GoalText): String = when (status) {
    GoalStatus.NoGoalYet -> NO_GOAL_YET
    GoalStatus.NoActiveGoal -> NO_ACTIVE_GOAL
    is GoalStatus.UpdateRequired -> GOAL_UPDATE_REQUIRED
    is GoalStatus.Current -> text.goalSentence(status.fields, track)
}

/** Whether [status] draws the target before its words (a goal, readable or not). */
internal val GoalStatus.hasTarget: Boolean
    get() = this is GoalStatus.Current || this is GoalStatus.UpdateRequired

/** The phone language's first day of the week, 0 Sunday to 6 Saturday (decision 10b's fallback). */
internal fun localeFirstDay(locale: Locale): Int =
    android.icu.util.Calendar.getInstance(locale).firstDayOfWeek - 1

/** Goal texts in the phone's language (decision 10h). */
@Composable
internal fun rememberGoalText(): GoalText {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { GoalText(IcuGoalFormat(locale)) }
}

/** The phone's own first day of the week, for when the server's isn't known. */
@Composable
internal fun rememberLocaleFirstDay(): Int {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { localeFirstDay(locale) }
}

private const val TARGET_ID = "goalTarget"

/**
 * [prefix] ("Yes/No · Private · "), the target and [text], the target an inline icon read as
 * [iconText] by TalkBack ("Goal:" before a sentence; a space before "Goal: Tickdroid update
 * required", which says it already: Compose refuses an empty alternate text). Use with [goalTargetInlineContent].
 */
internal fun goalTargetText(text: String, prefix: String = "", iconText: String = GOAL_ICON_TEXT): AnnotatedString =
    buildAnnotatedString {
        append(prefix)
        appendInlineContent(TARGET_ID, iconText)
        append(" ")
        append(text)
    }

/** The target's inline content for [goalTargetText], drawn at the text's size in [tint]. */
@Composable
internal fun goalTargetInlineContent(tint: Color): Map<String, InlineTextContent> = mapOf(
    TARGET_ID to InlineTextContent(Placeholder(1.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
        Icon(painterResource(R.drawable.ic_goal), contentDescription = null, tint = tint, modifier = Modifier.fillMaxSize())
    },
)

/** [status]'s text for a line that names the goal ([goalTargetText]), or null for none. */
internal fun goalLineText(status: GoalStatus?, track: Track, text: GoalText, prefix: String = ""): AnnotatedString? =
    when (status) {
        is GoalStatus.Current -> goalTargetText(text.goalSentence(status.fields, track), prefix)
        is GoalStatus.UpdateRequired -> goalTargetText(GOAL_UPDATE_REQUIRED, prefix, iconText = " ")
        else -> null
    }
