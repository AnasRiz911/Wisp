# Changelog

## 1.6.0 (2026-12-22)
- Vault: every saved video now shows a preview picture, its name, size, length and resolution, with a sort bar (Name, Size, Newest). Tap one for a large preview and details, long-press to select several and delete them together. Previews are made by decrypting in memory only and are forgotten when the vault locks; nothing decrypted is ever written to disk.
- Saving to the vault now shows a live panel: percent, a progress bar, how much of the total is done, download speed, time left and time spent.
- Keep watching while it downloads: Minimize (or Back) turns the panel into a small floating indicator, so the video keeps playing. Tap the indicator to open the panel again, long-press it or choose Hide indicator to hide it (the download continues; Menu > Download progress brings it back).

## 1.6.0 (2026-12-22)
- Vault: every saved file now shows a preview picture, its name, size, length and resolution. Tap one for a larger preview with Play and Delete. Sort by name, size or newest, and long-press to select several and delete them together. Previews are drawn from the encrypted file in memory only, never saved, and forgotten when the vault locks.
- Saving to the vault now shows a live panel: percent, a progress bar, amount downloaded, speed, time left and time spent. When it finishes, Wisp tells you the size, time and average speed.

## 1.5.0 (2026-12-20)
- Optional encrypted vault: save a playing video or audio file from the player's options. Each file gets its own AES-256 key protected by a hardware-backed Android Keystore key that needs your screen lock. Files play only inside Wisp, straight from the encrypted file with no decrypted copy on disk. Not erased by the normal wipe; delete from the vault or uninstall.

## 1.4.2 (2026-12-19)
- No media cache on disk: video and music buffer in memory only and are gone when the player closes. All temporary folders are still emptied on start, on leaving and on every wipe.

## 1.4.1 (2026-12-19)
- Security: WebRTC can no longer send traffic outside the proxy (stops a real-IP leak in Tor mode). The uBlock Origin download is now checked against a pinned SHA-256 at build time.

## 1.4.0 (2026-12-19)
- Secure tunnel only. Wisp now loads pages only while a VPN app is on or Tor (Orbot) is running. If the tunnel drops, everything stops at once and the page is cleared.
- One-tap shield: pick Phone VPN or Tor, and open Proton VPN, RiseupVPN, Calyx VPN or Orbot (all free and open source) or get them if missing.
- Direct browsing is never on by default. It needs you to type NO PROTECTION each time, and ends when you leave the app or after 5 minutes of inactivity.

## 1.3.0 (2026-12-19)
- One-tap shield button: switch between a direct connection and Tor through Orbot. Pages, media and update checks all go through Tor when it is on, and fail instead of leaking if Orbot stops. Shortcut to your phone's VPN settings in the menu.

## 1.2.0 (2026-12-19)
- Encrypted DNS (DNS over HTTPS, no plain-DNS fallback) and HTTPS-only browsing, so the network cannot read the sites you look up. Wisp is not a VPN: sites still see your IP address.

## 1.1.2 (2026-12-19)
- Wisp now finds the real video link behind a page's player (HLS playlists, DASH manifests and whole video or audio files, including live streams) and plays it in its own player instead of the site's. If a found link will not play, the page's video is shown under Wisp's controls instead.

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
