# SmartScroll

Android app that scrolls TikTok, YouTube Shorts and Instagram Reels automatically, with different behaviour for photos, carousels, videos and ads. Kotlin, Jetpack Compose, Accessibility Service. Android 8.0+ (picture analysis needs Android 11+).

## Build

Needs JDK 17+ and an Android SDK with platform 36 and build-tools 36.0.0. `local.properties` holds the SDK path (`sdk.dir`).

```powershell
$env:JAVA_HOME = "<path to JDK 17>"
.\gradlew.bat :app:assembleDebug                 # app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat test :app:lintDebug                # unit, simulation and screen tests, lint
```

If your user folder contains a space, set `robolectric.repo` in `local.properties` to a space-free path of `~/.m2/repository`; the `ui` tests need it.

## Install and use

Signed APKs are on the repository's Releases page.

1. Install over USB: `adb install -r SmartScroll-1.7.0.apk`. Opening the file on the phone can work too, but Google Play Protect may block it, because it blocks many apps that use Accessibility when they are opened as a file.
2. In SmartScroll open **Access** and turn the service on. If Android 13+ shows "Restricted setting": App info > three-dot menu > Allow restricted settings.
3. Press **Start Auto Scroll**, open a supported app and go to its short-video feed. Pause and stop are on the floating control.
4. If short videos repeat before SmartScroll moves on, tap **Turn on exact endings** on the Home screen, then allow screen capture when Android asks after **Start Auto Scroll**.
5. To go through all stories, press **Instagram stories** or **TikTok stories** on the Home screen. If no story opens by itself, open the first one. People can see that you viewed their story.

**Xiaomi:** in Developer options also turn on "Install via USB", and confirm the prompt within about 10 seconds. Turn on Autostart, set Battery saver to No restrictions, and don't swipe SmartScroll away from recent apps: that stops its service.

**If the phone keeps closing SmartScroll:** normally you must turn its Accessibility switch off and on by hand. To let SmartScroll do that itself, run this once with the phone connected (on Xiaomi, first turn on "USB debugging (Security settings)" in Developer options):

```
adb shell pm grant com.smartscroll.app android.permission.WRITE_SECURE_SETTINGS
```

This permission covers more system settings; SmartScroll uses it only for its own switch, and only while that switch is on. Undo it with `pm revoke` instead of `pm grant`.

## Privacy

Everything runs on the phone. The app has no internet permission, reads only the three supported apps and only while running, and never stores screenshots. The optional **Exact video endings** use Android's screen capture, which Android asks about on every start; only the newest tiny picture is kept, in memory.

## Release signing

`assembleRelease` signs the APK when `keystore.properties` (`storeFile`, `keyAlias`, `password`) exists in the project folder. That file and the key are git-ignored; keep them private.

## Modules

| Module | Contents | Android? |
|---|---|---|
| `platform` | Node model, localised lexicon, one adapter per app | no |
| `detection` | `SmartDetectionEngine`, motion analysis, post tracking, OCR interpretation | no |
| `scrolling` | `AutoScrollEngine` state machine | no |
| `settings`, `statistics` | DataStore repositories | yes |
| `accessibility` | Service, tree reader, gestures, screenshots, floating control | yes |
| `ui` | Compose screens | yes |
| `app` | Manifest, activity, icon | yes |

See [docs/DESIGN.md](docs/DESIGN.md) for how each feature works and where it is limited, and [docs/DEVICE_TESTS.md](docs/DEVICE_TESTS.md) for the on-device checklist.

## License

[MIT](LICENSE)
