# Wisp

A private Android browser that leaves no trace. Material Expressive, built on Mozilla's GeckoView with uBlock Origin built in.

[**Download the latest APK**](https://github.com/AnasRiz911/Wisp/releases/latest) · Needs Android 8 or newer on a 64-bit (arm64) phone.

| Home | A page | Menu |
|---|---|---|
| <img src="docs/images/home.png" width="240" alt="Home"> | <img src="docs/images/page.png" width="240" alt="A page"> | <img src="docs/images/menu.png" width="240" alt="Menu"> |

*Screenshots are from an Android emulator.*

## What it does
- **Session-only cookies.** Only the site you are on may set cookies (third-party ones are blocked); they are erased when you leave, wipe or go idle.
- **No downloads by default.** Page downloads are ignored. The one exception is yours to choose: a playing video can be saved to an encrypted vault, with live download progress and speed, and browsed with preview pictures (see PRIVACY.md).
- **No history, no accounts, no analytics.** Nothing is recorded, and there is nothing to sync.
- **Wipes itself.** When you leave the app, and again when it starts, the page, history, cookies, site data and caches are erased.
- **Hidden.** It is left out of the recent-apps list, and its screen is blank there. Screenshots are blocked; you can allow them in the menu.
- **uBlock Origin built in**, plus strict tracking protection and Global Privacy Control.
- **In-app updates.** Wisp checks GitHub for a new version when it starts (you can turn this off), shows what changed and installs it without leaving the app. Updates download only the parts that changed when possible.
- **Browser links.** You can set Wisp as the app that opens web links.

## What it does not do
Wisp is not a VPN. The sites you visit, and your network, can still see your IP address. Some sites need cookies and will not work. Wisp does not hide what you do from anyone with access to your phone's network, or from malware on the phone.

## Privacy
The only connections Wisp makes besides the sites you visit are to GitHub, to look for updates. Turn that off in the menu to make none. There is no analytics or crash reporting. See [PRIVACY.md](PRIVACY.md).

## Build
Pushing to `main` builds, signs and publishes a release with GitHub Actions. Versions are in `version.properties` and the changelog is in [CHANGELOG.md](CHANGELOG.md). GeckoView and uBlock Origin are pinned to keep update patches small.

## Developer
**Anas Rizwan** · [anasrizz@proton.me](mailto:anasrizz@proton.me) · [@AnasRiz911](https://github.com/AnasRiz911)

## Licence
GPLv3, see [LICENSE](LICENSE). Includes [uBlock Origin](https://github.com/gorhill/uBlock) (GPLv3) and [Mozilla GeckoView](https://mozilla.github.io/geckoview/) (MPL 2.0). Not affiliated with Mozilla.


## Media player, safety net and redirects
- All videos and music play in Wisp's Material Expressive player (wavy progress line, speed, skip, loop, captions, quality limit, brightness/volume swipes).
- Leaving the app wipes and closes it. After 5 minutes of no touch or playback it wipes itself; there is no toggle.
- Automatic jumps to another site ask for confirmation first.
