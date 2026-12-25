# Changelog

## 1.12.3 (2026-12-25)
- Fix: slow, jittery playback. When a phone has no hardware decoder for a video's format (HEVC, VP9 or AV1 on many phones), Android falls back to a software decoder that is far too slow for HD video. Wisp now (1) prefers H.264, which every phone decodes in hardware, whenever a stream offers it, (2) puts formats the phone can only decode in software at the bottom of the save-quality list and marks them "may be slow on this phone", (3) lowers a stream to 480p automatically if software decoding is unavoidable, and (4) tells you with a short message when it happens, including for saved files, which cannot be converted.

## 1.12.2 (2026-12-25)
- Fix: saved videos failing with "The saved file can't be played, Decoder init failed". The player now falls back to the phone's other decoders, including the software ones, when the hardware decoder refuses a file, and retries a few times when the decoder is only busy.
- The vault's preview pictures no longer compete with the player. Phones have very few video decoders, so previews now wait while a saved video is playing.
- Clearer messages when a phone really cannot decode a video: they now say whether the decoder could not start or the video is too large, and name the video format.

## 1.12.1 (2026-12-25)
- The published app's real permission list was checked after the build. No camera, microphone, location, storage, Bluetooth or contacts permission is present. This update also removes the camera, microphone and location hardware declarations and the high-rate sensor permission that the browser engine adds, so the app no longer announces any of them.

## 1.12.0 (2026-12-25)
- Privacy hardening. Camera, microphone, location, contacts, storage, Bluetooth and sensor permissions are now stripped from the app even if a library asks for them, so Android can never grant them. Every permission request from a website is refused, and the engine has the camera, microphone, location, sensors, notifications and WebRTC switched off, along with its console output, telemetry, history, form and password storage and disk caches. Websites cannot read or watch the clipboard.
- Clipboard: Wisp never reads it. "Copy link" is the only thing it writes; the copy is marked sensitive (no preview pop-up) and removed after 30 seconds unless you copied something else.
- Text boxes tell the keyboard not to learn from what you type and keep autofill out.
- The build now fails if the code ever adds logging, reads the clipboard, or asks for camera, microphone, location or similar permissions. PRIVACY.md updated.

## 1.11.0 (2026-12-25)
- Fixed the in-app updater layout. The progress bar used to appear underneath the buttons and the release notes were shown as raw text. Now the sheet shows "your version → new version" and the download size, the release notes in their own scrolling box (so the buttons always stay visible), and the buttons at the bottom.
- New squiggly (wavy) update progress: a big percentage, the wavy line, how much is done, download speed, time left, and what it is doing (small patch, applying the patch, full update, handing over to Android). Close the sheet and open it again and the live numbers are still there.

## 1.10.0 (2026-12-25)
- Skip now works on every file. Media with no time index (some saved streams and files) can't jump directly, so Wisp silently races ahead to the spot (restarting first when you skip back) and shows "Skipping to...". Files that can jump still do so instantly.

## 1.9.0 (2026-12-25)
- Vault is now a gallery: a grid of preview pictures (or a list, one tap to switch) with duration badges. Filter All / Videos / Audio, sort by newest, oldest, name or size, long-press to select several, select all, and delete them together. The three-dot menu on each file shows its details (size, storage on disk, length, resolution, saved date, source link) with Play, Copy link and Delete. Storage used and free space are shown at the top.

## 1.8.1 (2026-12-25)
- Saved files with no time index (common for streams saved as fragmented MP4) can't be skipped in. Wisp now says so instead of silently restarting the video when you double-tap to skip.

## 1.8.0 (2026-12-24)
- More videos play: the player asks with the same headers the page used, tries every stream it found, prefers the playlist that carries sound, and gives up on a dead link after 20 s (then shows the page's own player).
- Sites that fight the custom player get it handed back automatically. New "Use the site's player" in the player, and a menu switch to turn Wisp's player off.
- Save works for more videos: files and HLS streams (quality choice, AES-128 supported). Copy-protected streams are refused with a clear message.
- Redirect prompt: after you approve a jump, the sites on the way are allowed for 20 s. Added "Always allow this site" and a menu switch to turn the prompt off.
- Cookies: the site you are on may keep session cookies (erased on leave, wipe or idle). Fixes sites that looped or stayed blank.
- Vault: each file shows its source link, size, storage on disk and save date, with free space in the header and Copy source link.

## 1.7.0 (2026-12-22)
- Keep watching while a video saves to the vault: Keep watching (or Back) shrinks the download panel into a small floating indicator showing percent, speed and time left, and the video keeps playing. Tap the indicator to open the full panel again.
- Hide the indicator completely with Hide indicator (or by long-pressing the small one). The download carries on, and Menu > Download progress brings it back. Normally the indicator is shown.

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
