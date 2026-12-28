# How it works, and its limits

Every 200 ms while running: read the accessibility tree -> platform adapter -> `SmartDetectionEngine` -> `AutoScrollEngine` -> gesture. When stopped or paused, nothing is read.

## Recognising the feed
- YouTube: a large view whose id starts with `reel_`. Instagram: `clips_`. TikTok obfuscates ids, so its feed is recognised by shape: a full-height scroller with a rail of at least three buttons at one edge, or its `long_press_layout` layer when an ad's end card hides the rail.
- Confirmed on one phone (Android 11) with TikTok 48.3, YouTube 21.51 and Instagram 460.
- **Limit:** an app update can break this. SmartScroll then waits and does not scroll. Correct the rules in `platform/Adapters.kt`, using **Statistics > Copy layout report**.

## Classification
Each clue has a weight; independent clues combine as `1 - product(1 - weight)`. Contradicting evidence lowers the score. Below 60 the answer is `UNKNOWN`.

| Type | Main clues |
|---|---|
| Video | playback bar, playback advancing, continuous motion |
| Photo | still picture for 1.6 s, photo description |
| Carousel | "2/7", "Photo 2 of 7", photo pager, a centred row of page dots |
| Ad | "Sponsored" in many languages, or "Ad" plus a second clue |
| Loading | spinner, loading text, blank picture |

- **Limit:** a video that shows one unmoving image and has no playback bar looks exactly like a photo.
- **Limit:** pictures need Android 11+ and are unavailable for protected windows.
- **Limit:** there is no trained image-classification model. Motion analysis answers photo-or-video more directly; a model would need labelled samples from these apps.
- **Limit:** recognition takes about 2 seconds without text clues, and up to 5 on Android 11, which allows one screenshot per second. Very short photo times can run over.

## Photos
The timer starts when loading ends. It is recomputed every tick, so a changed post, manual touch or app switch cancels it.

## Carousels
Each photo is shown for 0.6, 1.5 or 3 seconds, depending on the speed setting. Pages advance until the counter reads last, as many photos as page dots were seen, the pager reports its end, or swipes stop working (three retries; one tries the opposite direction for right-to-left layouts). If a swipe opens a profile, the engine goes back once and moves on.
- **Limit:** with no counter, photo label or recognisable pager, a carousel is indistinguishable from a single photo.

## Ads
At 80% confidence on two consecutive looks the post is skipped. OCR is capped below that threshold, so text inside a video cannot cause a skip. The bundled OCR reads Latin script only; labels in accessibility text work in all listed languages.
- When a TikTok video ad ends, a "View / Close" card replaces the buttons and exposes no labels. The missing buttons plus OCR of both words identify it.
- "Paid partnership" posts by creators are not treated as ads.

## Videos
"Play to the end" tries, in order:
1. The app's playback position. YouTube speaks it as text. TikTok also keeps bars that never move, so only a moving one is trusted.
2. An estimate from how fast the position moved before the bar was hidden.
3. Loop detection: recent pictures match an earlier stretch, so the clip started over (Android 11+).
4. A configurable safety limit, 90 seconds by default. On TikTok and Instagram it is at most 35 seconds when no bar moves; in our logs only short videos did that.

Optional exact endings replace step 3: screen capture (MediaProjection, confirmed by the user on every start) gives 8 thumbnails a second. A restart repeats the same frames, so it is seen about 3 seconds later, in simulations and for two TikTok videos on one phone (Android 11). One picture a second, the limit on Android 11 without this, often needs two or three repeats of a 7-second video.
- **Limit:** loop detection usually reacts about 5 seconds after the restart, sometimes 15, cannot judge nearly static videos, and could mistake a repetitive scene for a loop.

## TikTok LIVE
A live broadcast never ends, so it gets its own time, 15 seconds by default. It is recognised by labels such as "Tap to watch LIVE", or a LIVE badge outside the top bar and the button rail.
- Seen working on one phone (Android 11).
- **Limit:** unrecognised broadcasts fall back to the video rules.

## Story watcher
Opens the first unseen Instagram story, or waits for you to open one, then taps the "next" side about once a second. When the viewer has been closed for 2 seconds it stops. Touching the screen pauses it, and it never taps while you write a reply.
- Instagram is recognised by its `reel_viewer` ids. TikTok by a story id, or a segmented bar at the top plus a reply box.
- Seen tapping through Instagram and TikTok stories on one phone (Android 11).
- **Limit:** stopping after the last story and opening the first one by itself are not confirmed on a device yet. On a screen it does not recognise it waits and never taps. Live broadcasts in the story row are not opened. A tap can hit a sticker placed at the very edge.

## Scrolling safety
- No new swipe until the post changed. After three failed attempts it waits, then tries a single swipe after 15, 30 and then every 60 seconds.
- A next post that is still loading is waited for, never skipped.
- A touch pauses for 2.5 s after contact. Android reports only that a touch began, so holding a finger still for longer isn't noticed.
- Comment sheets and text fields block scrolling.

## Staying alive
- While running, the service shows a notification (foreground service), so the phone is less likely to close it.
- If it is closed anyway and Android reconnects it within two minutes, the run continues. Not after a stop, a pause or a phone restart. Exact endings do not come back, because Android must ask again.
- `AccessibilityManager` lists only running services, so the switch is read from system settings. That tells "permission missing" from "service closed".
- **Limit:** after a kill Android may refuse to reconnect until the switch is turned off and on. An app can do that itself only with `WRITE_SECURE_SETTINGS`, granted over USB.
- **Limit:** none of this is confirmed on a device yet.

## Privacy
- The app has no `INTERNET` permission; the OCR library's telemetry upload component is removed in `app/AndroidManifest.xml`.
- The tree is read only for enabled supported apps while running. Editable and password fields are never read.
- Screenshots stay in memory and are recycled immediately. Only counters and settings are stored.

## Distribution
Google Play restricts Accessibility use for automation and requires a declaration and prominent disclosure. The platforms' terms may also restrict automated use. Check both before publishing.
