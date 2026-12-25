# Privacy

Wisp does not collect, store or send any personal data to its developer. There are no accounts, analytics, advertising IDs or crash reports.

**What is erased:** the current page, history, cookies, site storage, permissions and caches are erased when you leave the app and when it starts. Cookies are blocked while you browse.

**What is kept:** two settings (update check on or off, and whether to hide the app in recent apps), and the filter lists uBlock Origin downloads. Nothing about the sites you visit is kept.

**Network:** Wisp connects to the sites you visit and, when update checks are on, to GitHub (`api.github.com`) to see whether a new version exists. GitHub can see your IP address when that happens. uBlock Origin may download its filter lists from the list providers.

**Limits:** Wisp does not hide your IP address from sites or your network. Deleting data from flash storage cannot be guaranteed against forensic recovery.

Contact: anasrizz@proton.me


## Media and inactivity
Media plays in Wisp's own player. Its read-ahead buffer lives in memory only; nothing is cached on disk. Everything is cleared whenever the app is left, wiped, or after 5 minutes of inactivity (this cannot be turned off). Nothing plays in the background and no media notification or service exists. Pages that try to open another site on their own ask you first.


## Encrypted connections
Wisp looks up site names with DNS over HTTPS (Cloudflare) with no fallback to plain DNS, and only loads HTTPS pages. A network administrator or ISP can no longer read the pages, searches or DNS lookups, but still sees the servers' IP addresses and connection times. Cloudflare sees the site names you look up. Wisp is not a VPN or Tor: sites you visit still see your IP address.


## Tor (Orbot)
When the shield is on, Wisp sends pages, media and update checks through the Orbot app's local Tor proxy (127.0.0.1:9050). Orbot is a separate app from the Guardian Project that you install and start yourself. If Orbot is not running, connections fail instead of going direct. Tor hides your IP address from sites and your destination from your network, but it is slow and is not a guarantee of anonymity.


## Secure tunnel gate
Wisp checks that the phone has an active VPN, or that Orbot's Tor proxy is running (Tor mode). Without one, nothing loads. Wisp can see that a VPN is on but cannot see which service it is or how good it is, so choose a trusted one (Proton VPN, RiseupVPN, Calyx VPN and Orbot are free and open source). Typing NO PROTECTION allows direct browsing until you leave the app or it wipes after 5 minutes of inactivity. The update check only runs while protected.


## Disk
Wisp browses in a private tab, so pages, cookies and site data are never written to disk, and Wisp turns off its own media cache. Temporary folders are emptied on start, on leaving and on every wipe; the only file kept is a downloaded update, until it is installed. The browser engine keeps a small profile folder for its own settings and uBlock Origin; it holds no browsing data. Wisp does not add its own encryption on top: Android encrypts app storage on a locked phone (file-based encryption), so keep a screen lock on.

## Encrypted vault (optional, off until you use it)
This is the one thing Wisp can keep, and only when you tap Save to encrypted vault in the player (direct video and audio files only, not streams). Each file is encrypted with its own random AES-256-GCM key, and that key is protected by a hardware-backed Android Keystore key that works only within 60 seconds of you confirming your screen lock. Files play straight from the encrypted file, so no decrypted copy is written to disk, and keys exist in memory only while the vault is open and are dropped when you leave, when the player closes, or after 5 minutes idle. Titles are encrypted too, and file names are random. The vault is NOT erased by the normal wipe: use "Delete everything in the vault" in it, or uninstall Wisp. If you remove your screen lock or Android resets the key, the saved files can no longer be opened. Saving continues only while Wisp is open; leaving cancels it. While you hold the file open and playing, it is decrypted in memory, so a rooted or compromised phone can still capture it. The vault's existence (files in Wisp's private storage) is not hidden.


## Permissions, clipboard and logs
Wisp asks Android only for internet, network state and installing its own updates. Camera, microphone, location, contacts, storage, Bluetooth and sensor permissions are removed from the app even if a library asks for them, so Android can never grant them. Every permission request from a website is refused automatically and the browser engine has the camera, microphone, location, sensors, notifications and WebRTC switched off.

Wisp never reads the clipboard, and websites cannot read or watch it either. The only thing Wisp writes to it is a link you tap Copy for. That copy is marked sensitive (no preview) and is removed after 30 seconds if you have not copied anything else. Android does not let an app in the background change the clipboard, so leave the app only after you have pasted.

Wisp writes no logs, has no crash reporter, and the browser engine's console, telemetry, history, form and password storage and disk caches are off. Text boxes tell the keyboard not to learn from what you type and keep autofill out. The build fails if the code ever starts logging, reading the clipboard or asking for such permissions.
