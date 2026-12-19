# Changelog

## 1.1.1 (2026-12-19)
- Every video now plays inside Wisp's player with the full controls, including sites that stream through the page (the page's picture is shown full screen under Wisp's controls instead of a small bar).
- Fit, speed, mute, loop, skip, seek, brightness and volume work for these videos too.

## 1.1.0 (2026-12-19)
- New Material Expressive media player for the whole app. Videos and music from any page open in Wisp's own player with a squiggly progress line, 10 s skip, hold for 2x, speed, loop, mute, captions, picture fit, quality limit, brightness and volume swipes, screen lock and rotate. A read-ahead cache keeps playback smooth.
- Media that a page builds in memory stays in the page and is controlled from a Wisp control bar.
- Nothing runs in the background: leaving the app stops all media, wipes everything and closes the app.
- Fail-safe: after 5 minutes without touch or playback, Wisp wipes everything. There is no setting to turn this off.
- Pages that send you to another site on their own now ask first.
- uBlock Origin fix: the blocker's own data is no longer erased on every wipe, and the first page waits until it is ready.

## 1.0.0 (2026-12-19)
First release.

- Private browsing with no cookies, no history, no downloads and no accounts
- Built-in uBlock Origin, with strict tracking protection
- Wipes the page, caches and site data when you leave the app and when it starts
- Hidden from recent apps; screenshots blocked unless you allow them
- Material Expressive look, with colours from your wallpaper
- In-app update check and installer, with small patch downloads
