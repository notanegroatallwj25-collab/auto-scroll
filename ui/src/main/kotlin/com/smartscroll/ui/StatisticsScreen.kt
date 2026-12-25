package com.smartscroll.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.smartscroll.accessibility.Decision
import com.smartscroll.statistics.Statistics

@Composable
internal fun StatisticsScreen(
    stats: Statistics,
    decisions: List<Decision>,
    hasLayoutReport: Boolean,
    onReset: () -> Unit,
    onCopyLayout: () -> Unit,
) = Page("Statistics") {
    var confirm by rememberSaveable { mutableStateOf(false) }

    Group {
        Text(durationLabel(stats.activeMs), style = MaterialTheme.typography.displaySmall)
        Hint("Total scrolling time")
        HorizontalDivider()
        Count("Posts detected", stats.posts)
        Count("Photos viewed", stats.photos)
        Count("Carousels detected", stats.carousels)
        Count("Videos detected", stats.videos)
        Count("Ads skipped", stats.adsSkipped)
        if (stats != Statistics()) TextButton({ confirm = true }, contentPadding = PaddingValues(0.dp)) { Text("Reset statistics") }
    }
    Group("Recent decisions") {
        if (decisions.isEmpty()) Hint("After you start auto scroll, you'll see here how each post was recognised and why.")
        decisions.take(10).forEach { d ->
            Column {
                Text("${d.type.label()}, ${d.confidence}% sure", style = MaterialTheme.typography.bodyLarge)
                Hint("${d.platform.displayName}: ${d.reasons.joinToString()}")
            }
        }
    }
    Group("Posts recognised wrongly?") {
        Hint("Copy the layout of the last video screen to help tune detection. It contains element types and positions, but none of the text.")
        OutlinedButton(onCopyLayout, enabled = hasLayoutReport) { Text("Copy layout report") }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Reset statistics?") },
        text = { Text("All counters go back to zero. This can't be undone.") },
        confirmButton = { TextButton({ confirm = false; onReset() }) { Text("Reset") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Count(name: String, value: Long) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(name)
        Text("%,d".format(value), style = MaterialTheme.typography.titleLarge)
    }
}
