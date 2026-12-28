package com.smartscroll.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun AccessScreen(
    access: AccessState,
    isXiaomi: Boolean,
    accepted: Boolean,
    showRestrictedHelp: Boolean,
    showScreenshotNote: Boolean,
    onAcceptAndOpen: () -> Unit,
    onOpenAppInfo: () -> Unit,
    canRepair: Boolean = false,
) = Page("Access") {
    val enabled = access != AccessState.OFF
    if (access == AccessState.STOPPED) Group("The phone stopped SmartScroll") {
        Text("Your permission is still on, but the service behind it was closed. To restart it, open Accessibility settings, turn SmartScroll off, then on again.")
        Button(onAcceptAndOpen) { Text("Open Accessibility settings") }
    } else Group(if (enabled) "Accessibility access is on" else "Accessibility access is off") {
        Hint(
            if (enabled) "SmartScroll is ready. You can turn access off at any time in Android settings."
            else "SmartScroll uses Android's Accessibility Service to recognise posts and swipe for you. There is no other way for an app to do this.",
        )
    }
    if (isXiaomi) Group("Keep it running on Xiaomi phones") {
        Hint("Xiaomi closes apps you swipe away from recent apps, and SmartScroll stops with them.")
        Text("In App info, turn on Autostart and set Battery saver to No restrictions.")
        Text("In recent apps, hold SmartScroll and tap the lock. Don't swipe it away.")
        OutlinedButton(onOpenAppInfo) { Text("Open App info") }
    }
    if (enabled && !canRepair) Group("Restart it automatically (optional)") {
        Hint("If your phone keeps closing SmartScroll, it can switch itself off and on for you. Android allows this only after you run this command once from a computer connected by USB:")
        SelectionContainer { Text("adb shell pm grant com.smartscroll.app android.permission.WRITE_SECURE_SETTINGS") }
        Hint("The permission covers more system settings, but SmartScroll uses it only for its own Accessibility switch, and only while that is on.")
        if (isXiaomi) Hint("On Xiaomi, first turn on “USB debugging (Security settings)” in Developer options.")
    }
    Group("What SmartScroll does with it") {
        Text("Reads the labels on TikTok, YouTube Shorts and Instagram Reels screens, only while auto scroll is on.")
        Text("Takes temporary screenshots to tell photos from videos. They are analysed on this phone and discarded at once.")
        Text("Swipes to the next photo or post, and goes back if a swipe opens a profile by mistake.")
        Text("If you turn on exact video endings, watches the screen continuously while auto scroll runs. Only the newest tiny picture is kept, in memory.")
        Text("Opens and taps through Instagram or TikTok stories, only when you start the story watcher.")
    }
    Group("What it never does") {
        Text("Send anything anywhere. The app has no internet permission.")
        Text("Read passwords or anything you type.")
        Text("Work in any other app, or start by itself. If the phone closes it during a run, it only continues that run, within two minutes.")
    }
    if (access != AccessState.STOPPED) Button(onAcceptAndOpen, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(if (enabled || accepted) "Open Accessibility settings" else "Agree and open Accessibility settings")
    }
    if (!enabled) {
        Hint("In Android settings, choose SmartScroll under installed or downloaded apps, then turn it on.")
        if (showRestrictedHelp) Group("If Android says “Restricted setting”") {
            Hint("This happens when the app wasn't installed from a store. Open App info, tap the three-dot menu, choose “Allow restricted settings”, then try again.")
            OutlinedButton(onOpenAppInfo) { Text("Open App info") }
        }
    }
    if (showScreenshotNote) Text(
        "This phone runs Android 10 or older, which doesn't let SmartScroll compare pictures. Posts without clear labels will show as “Not sure”.",
        color = MaterialTheme.colorScheme.error,
    )
}
