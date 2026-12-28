# On-device checklist

Run for each of TikTok, YouTube Shorts and Instagram Reels, in each phone language you support. 

Seen working so far on a Xiaomi MIX Fold (Android 11): YouTube Shorts to the end; on TikTok, videos to the end, a 4-photo carousel, and skipping a labelled ad. Not confirmed yet: carousels and ads on Instagram, the TikTok ad end card, and every other item and device below.

- [ ] Feed is recognised (floating control leaves "Waiting"); home, search, messages and profiles are not
- [ ] Single photo stays for the chosen time; repeat with 2, 5 and 15 s
- [ ] Carousel is browsed to the last photo, then the next post opens; no profile opens
- [ ] Video plays to the end; fixed time works
- [ ] Ad is skipped; 50 regular posts in a row are not
- [ ] Live streams and very short videos behave sensibly
- [ ] Touching, commenting and typing pause scrolling
- [ ] Switching app, locking the screen and calls stop scrolling; returning resumes
- [ ] Slow network and airplane mode: no runaway scrolling
- [ ] Pause, resume, stop and dragging the floating control
- [ ] Service survives an app update and is off after "Stop"
- [ ] Service killed during a run: the run continues, or the app says it was stopped, not that access is missing
- [ ] Start pressed right after opening the app; tapping the floating control does not leave it on "Waiting"
- [ ] Battery use over 30 minutes
- [ ] Android 8-10 (no pictures), 11, 13 (restricted setting), 16

If a feed or post type is not recognised: stay on that post for 5 seconds with auto scroll on, open **Statistics > Copy layout report**, and use it to update `platform/Adapters.kt`.
