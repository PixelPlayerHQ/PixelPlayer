package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.backup.model.RestoreIssue

/** One restore notice: the module and how many of its entries are affected, then the problem. */
@Composable
internal fun RestoreIssueText(
    issue: RestoreIssue,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        issue.section?.let { section ->
            val label = if (issue.entryCount > 0) {
                section.label + " • " + pluralStringResource(
                    R.plurals.backup_issue_entries,
                    issue.entryCount,
                    issue.entryCount
                )
            } else {
                section.label
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = color
            )
        }
        Text(
            text = issue.message,
            style = MaterialTheme.typography.bodySmall,
            color = color
        )
    }
}
