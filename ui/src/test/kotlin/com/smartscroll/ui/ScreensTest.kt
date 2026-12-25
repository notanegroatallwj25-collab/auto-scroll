package com.smartscroll.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.smartscroll.accessibility.Decision
import com.smartscroll.accessibility.LiveStatus
import com.smartscroll.accessibility.RunState
import com.smartscroll.detection.ContentType
import com.smartscroll.platform.Platform
import com.smartscroll.scrolling.Phase
import com.smartscroll.settings.UserSettings
import com.smartscroll.statistics.Statistics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** Writes a picture for manual review to ui/build/screens. */
    private fun shot(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream()
            .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun homeFirstRun() {
        var access = 0
        rule.setContent {
            SmartScrollTheme(dark = false) {
                Shell(Tab.HOME, {}) {
                    HomeScreen(RunState.STOPPED, LiveStatus(), UserSettings(), AccessState.OFF, Platform.entries.toSet(), {}, {}, { access++ }, {})
                }
            }
        }
        rule.onNodeWithText("Start Auto Scroll").assertIsDisplayed()
        rule.onNodeWithText("Set up access").performClick()
        assertEquals(1, access)
        shot("home_light")
    }

    @Test fun homeRunning() {
        val live = LiveStatus(Phase.VIEWING_PHOTO, Platform.TIKTOK, ContentType.SINGLE_IMAGE, 78, 3_200, 5_000)
        rule.setContent {
            SmartScrollTheme(dark = true) {
                Shell(Tab.HOME, {}) { HomeScreen(RunState.RUNNING, live, UserSettings(), AccessState.ON, setOf(Platform.TIKTOK), {}, {}, {}, {}) }
            }
        }
        rule.onNodeWithText("Showing a photo").assertIsDisplayed()
        shot("home_dark")
    }

    @Test fun settingsEdits() {
        var s by mutableStateOf(UserSettings())
        rule.setContent { SmartScrollTheme(dark = true) { Shell(Tab.SETTINGS, {}) { SettingsScreen(s) { s = it(s) } } } }
        shot("settings_dark")
        rule.onNodeWithText("10 s").performClick()
        assertEquals(10, s.photoSeconds)
        val field = rule.onAllNodes(hasSetTextAction()).onFirst()
        field.performTextReplacement("12")
        assertEquals(12, s.photoSeconds)
        field.performTextReplacement("0")
        assertEquals("invalid input is not saved", 12, s.photoSeconds)
        rule.onNodeWithText("Skip ads").performScrollTo().performClick()
        assertFalse(s.skipAds)
        rule.onNodeWithText("TikTok").performScrollTo().performClick()
        assertFalse(Platform.TIKTOK in s.platforms)
    }

    @Test fun statistics() {
        var reset = 0
        val decisions = listOf(
            Decision(0, Platform.INSTAGRAM_REELS, ContentType.MULTI_IMAGE, 97, listOf("page counter", "photo pager")),
            Decision(0, Platform.TIKTOK, ContentType.ADVERTISEMENT, 90, listOf("sponsored label")),
        )
        rule.setContent {
            SmartScrollTheme(dark = false) {
                Shell(Tab.STATISTICS, {}) { StatisticsScreen(Statistics(1284, 97, 2210, 143, 861, 9_840_000), decisions, true, { reset++ }, {}) }
            }
        }
        shot("statistics_light")
        rule.onNodeWithText("Reset statistics").performScrollTo().performClick()
        assertEquals(0, reset)
        rule.onNodeWithText("Reset").performClick()
        assertEquals(1, reset)
    }

    @Test fun stoppedServiceIsNotReportedAsMissingPermission() {
        var opened = 0
        rule.setContent { SmartScrollTheme(dark = true) { Shell(Tab.ACCESS, {}) { AccessScreen(AccessState.STOPPED, true, true, true, false, { opened++ }, {}) } } }
        rule.onNodeWithText("The phone stopped SmartScroll").assertIsDisplayed()
        rule.onNodeWithText("Accessibility access is off").assertDoesNotExist()
        rule.onNodeWithText("Open Accessibility settings").performClick()
        assertEquals(1, opened)
        shot("access_stopped")
    }

    @Test fun access() {
        rule.setContent { SmartScrollTheme(dark = true) { Shell(Tab.ACCESS, {}) { AccessScreen(AccessState.OFF, false, false, true, false, {}, {}) } } }
        rule.onNodeWithText("Agree and open Accessibility settings").performScrollTo().assertIsDisplayed()
        shot("access_dark")
    }

    @Test fun storyButtonsStartTheChosenApp() {
        val chosen = mutableListOf<Platform>()
        rule.setContent {
            SmartScrollTheme(dark = false) {
                Shell(Tab.HOME, {}) {
                    HomeScreen(RunState.STOPPED, LiveStatus(), UserSettings(), AccessState.ON, Platform.entries.toSet(), {}, {}, {}, {}, { chosen += it })
                }
            }
        }
        rule.onNodeWithText("TikTok stories").performScrollTo()
        shot("home_stories")
        rule.onNodeWithText("Instagram stories").performScrollTo().performClick()
        rule.onNodeWithText("TikTok stories").performScrollTo().performClick()
        assertEquals(listOf(Platform.INSTAGRAM_REELS, Platform.TIKTOK), chosen)
    }

    @Test fun exactEndingsAreOfferedUntilTurnedOn() {
        var settings by mutableStateOf(UserSettings())
        rule.setContent {
            SmartScrollTheme(dark = false) {
                Shell(Tab.HOME, {}) {
                    HomeScreen(RunState.STOPPED, LiveStatus(), settings, AccessState.ON, Platform.entries.toSet(), {}, {}, {}, {}, {}, { settings = settings.copy(exactEndings = true) })
                }
            }
        }
        rule.onNodeWithText("Turn on exact endings").performScrollTo()
        shot("home_exact")
        rule.onNodeWithText("Turn on exact endings").performClick()
        rule.onNodeWithText("Turn on exact endings").assertDoesNotExist()
    }
}
