package com.smartscroll.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.smartscroll.platform.Platform
import com.smartscroll.scrolling.VideoMode
import com.smartscroll.settings.ScrollSpeed
import com.smartscroll.settings.UserSettings

@Composable
internal fun SettingsScreen(settings: UserSettings, onChange: ((UserSettings) -> UserSettings) -> Unit) = Page("Settings") {
    Group("Photo posts") {
        Hint("How long a single photo stays on screen, counted from when it has loaded.")
        Chips(UserSettings.PHOTO_PRESETS, settings.photoSeconds, { "$it s" }) { v -> onChange { it.copy(photoSeconds = v) } }
        SecondsField("Custom time in seconds", settings.photoSeconds) { v -> onChange { it.copy(photoSeconds = v) } }
    }
    Group("Carousels") {
        SwitchRow(
            "Swipe through quickly",
            if (settings.fastCarousel) "Every photo is shown briefly, then the next post opens."
            else "Every photo stays for your photo time (${settings.photoSeconds} s).",
            settings.fastCarousel,
        ) { v -> onChange { it.copy(fastCarousel = v) } }
    }
    Group("Videos") {
        Chips(VideoMode.entries, settings.videoMode, { if (it == VideoMode.FIXED) "Fixed time" else "Play to the end" }) { v ->
            onChange { it.copy(videoMode = v) }
        }
        if (settings.videoMode == VideoMode.FIXED) {
            SecondsField("Seconds per video", settings.videoSeconds) { v -> onChange { it.copy(videoSeconds = v) } }
        } else {
            SwitchRow(
                "Exact video endings",
                "Moves on about 3 seconds after a short video starts over. Android asks to allow screen capture each time you press Start. Nothing is recorded or sent.",
                settings.exactEndings,
            ) { v -> onChange { it.copy(exactEndings = v) } }
            SecondsField("Longest time in seconds", settings.videoMaxSeconds) { v -> onChange { it.copy(videoMaxSeconds = v) } }
            Hint("Only a safety limit, for videos whose ending can't be detected. TikTok and Instagram videos that hide their length stay 35 seconds at most.")
        }
    }
    Group("TikTok LIVE") {
        Hint("Live broadcasts never end, so SmartScroll moves on after this time.")
        SecondsField("Seconds per LIVE", settings.liveSeconds) { v -> onChange { it.copy(liveSeconds = v) } }
    }
    Group("Ads") {
        SwitchRow("Skip ads", "Moves on only when a post is clearly labelled as an ad.", settings.skipAds) { v ->
            onChange { it.copy(skipAds = v) }
        }
    }
    Group("Scrolling speed") {
        Chips(ScrollSpeed.entries, settings.speed, { it.label }) { v -> onChange { it.copy(speed = v) } }
        Hint("Swipes take ${settings.speed.gestureMs} ms. Quick carousels show each photo for ${settings.speed.carouselPhotoMs / 1000f} s.")
    }
    Group("When a post isn't recognised") {
        SwitchRow(
            "Move on after ${UserSettings.UNSURE_SECONDS} seconds",
            "Off: stay on the post until you swipe.",
            settings.scrollWhenUnsure,
        ) { v -> onChange { it.copy(scrollWhenUnsure = v) } }
    }
    Group("Use SmartScroll in") {
        Platform.entries.forEach { p ->
            SwitchRow(p.displayName, null, p in settings.platforms) { on ->
                onChange { it.copy(platforms = if (on) it.platforms + p else it.platforms - p) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { FilterChip(it == selected, { onSelect(it) }, { Text(label(it)) }) }
    }
}

/** Saves every valid value while typing and explains invalid ones instead of silently changing them. */
@Composable
private fun SecondsField(label: String, value: Int, onValue: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    val focus = LocalFocusManager.current
    val range = UserSettings.SECONDS_RANGE
    val valid = text.toIntOrNull()?.let { it in range } == true
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            text = input.filter(Char::isDigit).take(3)
            text.toIntOrNull()?.takeIf { it in range && it != value }?.let(onValue)
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        isError = !valid,
        supportingText = if (valid) null else ({ Text("Enter a number from ${range.first} to ${range.last}") }),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
    )
}
