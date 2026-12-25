package com.smartscroll.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.smartscroll.accessibility.LiveStatus
import com.smartscroll.accessibility.RunState
import com.smartscroll.platform.Platform
import com.smartscroll.platform.StoryAdapter
import com.smartscroll.scrolling.VideoMode
import com.smartscroll.settings.UserSettings

@Composable
internal fun HomeScreen(
    run: RunState,
    live: LiveStatus,
    settings: UserSettings,
    access: AccessState,
    installed: Set<Platform>,
    onStartStop: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccess: () -> Unit,
    onLaunch: (Platform) -> Unit,
    onWatchStories: (Platform) -> Unit = {},
    onExactEndings: () -> Unit = {},
) = Page("SmartScroll") {
    if (access != AccessState.ON) {
        val stopped = access == AccessState.STOPPED
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (stopped) "SmartScroll was stopped" else "One step before you start", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (stopped) "Your permission is still on, but the phone closed the service. Turn it off and on again."
                    else "SmartScroll needs Accessibility access to see posts and swipe.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onOpenAccess) { Text(if (stopped) "Fix it" else "Set up access") }
            }
        }
    }

    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StartButton(run, live, onStartStop)
        Text(
            statusLabel(run, live),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }

    if (!settings.exactEndings && settings.videoMode != VideoMode.FIXED && access == AccessState.ON) Group("Do short videos repeat?") {
        Hint("TikTok and Instagram hide how long short videos are. With exact endings, SmartScroll sees when one starts over. Android then asks to allow screen capture each time you press Start. Nothing is recorded or sent.")
        Button(onExactEndings) { Text("Turn on exact endings") }
    }

    Group {
        Fact("Photos stay for", "${settings.photoSeconds} s")
        Fact("Videos", if (settings.videoMode == VideoMode.FIXED) "${settings.videoSeconds} s" else "Play to the end")
        Fact("Ads", if (settings.skipAds) "Skipped" else "Shown")
        Fact("Detected app", live.platform?.displayName ?: "None yet")
        TextButton(onOpenSettings, contentPadding = PaddingValues(0.dp)) { Text("Change settings") }
    }

    val storyApps = StoryAdapter.platforms.filter { it in settings.platforms && it in installed }
    if (storyApps.isNotEmpty()) Group("Watch all stories") {
        storyApps.forEach { p ->
            OutlinedButton({ onWatchStories(p) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = run == RunState.STOPPED) {
                Text(if (p == Platform.TIKTOK) "TikTok stories" else "Instagram stories")
            }
        }
        Hint("Taps through stories, about one per second, and stops after the last one. If none opens by itself, open the first story. People can see that you viewed their story.")
    }

    Group("Open an app") {
        val usable = Platform.entries.filter { it in settings.platforms && it in installed }
        if (usable.isEmpty()) Hint("No supported app is installed and turned on in Settings.")
        usable.forEach { p ->
            OutlinedButton({ onLaunch(p) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(p.displayName) }
        }
        Hint("Go to its short-video feed. Pause and stop are on the floating control.")
    }
}

/** The ring is the real countdown of the post on screen, not decoration. */
@Composable
private fun StartButton(run: RunState, live: LiveStatus, onClick: () -> Unit) {
    val on = run != RunState.STOPPED
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (on) colors.surfaceContainerHigh else colors.primary, label = "fill")
    val content = if (on) colors.onSurface else colors.onPrimary
    val total = live.totalMs
    val fraction = if (on && total != null && total > 0) (live.elapsedMs.toFloat() / total).coerceIn(0f, 1f) else 0f

    Box(Modifier.size(232.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val arc = Size(size.width - stroke, size.height - stroke)
            val at = Offset(stroke / 2, stroke / 2)
            drawArc(colors.surfaceVariant, 0f, 360f, false, at, arc, style = Stroke(stroke))
            if (fraction > 0f) drawArc(colors.primary, -90f, 360f * fraction, false, at, arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Surface(onClick, Modifier.size(196.dp), shape = CircleShape, color = fill, contentColor = content) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(painterResource(if (on) R.drawable.ic_stop else R.drawable.ic_play), null, Modifier.size(56.dp))
                Text(if (on) "Stop" else "Start Auto Scroll", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun Fact(name: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
