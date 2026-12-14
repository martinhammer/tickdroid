package com.martinhammer.tickdroid.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.martinhammer.tickdroid.ui.common.DELETE_EARLIER_GOAL_TITLE
import com.martinhammer.tickdroid.ui.common.DELETE_GOAL_TITLE
import com.martinhammer.tickdroid.ui.common.END_GOAL
import com.martinhammer.tickdroid.ui.common.END_INSTEAD_TEXT

// Figure H's confirms (G6, G7), as TrackDialogs' Archive and Delete track. While a change runs its
// button shows a spinner and every button is disabled; done or failed, the screen closes them.

/** "End goal" (no question mark, nothing is lost): Cancel and End, not in the error colour. */
@Composable
internal fun EndGoalDialog(
    text: String,
    ending: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!ending) onDismiss() },
        title = { Text(END_GOAL) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !ending, modifier = Modifier.testTag("confirmEndGoal")) {
                if (ending) ButtonSpinner() else Text("End")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !ending) { Text("Cancel") }
        },
    )
}

/**
 * "Delete goal?": End instead at the start (ends with no second confirm, as Archive instead),
 * Cancel and Delete (error colour) at the end.
 */
@Composable
internal fun DeleteGoalDialog(
    text: String,
    deleting: Boolean,
    ending: Boolean,
    onConfirm: () -> Unit,
    onEndInstead: () -> Unit,
    onDismiss: () -> Unit,
) {
    val busy = deleting || ending
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(DELETE_GOAL_TITLE) },
        text = {
            Column {
                Text(text)
                Spacer(Modifier.height(12.dp))
                Text(END_INSTEAD_TEXT)
            }
        },
        confirmButton = {
            SplitDialogButtons(
                start = {
                    TextButton(onClick = onEndInstead, enabled = !busy, modifier = Modifier.testTag("endInstead")) {
                        if (ending) ButtonSpinner() else Text("End instead")
                    }
                },
                end = {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
                    TextButton(
                        onClick = onConfirm,
                        enabled = !busy,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("confirmDeleteGoal"),
                    ) {
                        if (deleting) ButtonSpinner() else Text("Delete")
                    }
                },
            )
        },
    )
}

/** "Delete earlier goal?" (D8e): Cancel and Delete (error colour). */
@Composable
internal fun DeleteEarlierGoalDialog(
    text: String,
    deleting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text(DELETE_EARLIER_GOAL_TITLE) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !deleting,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("confirmDeleteVersion"),
            ) {
                if (deleting) ButtonSpinner() else Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !deleting) { Text("Cancel") }
        },
    )
}
