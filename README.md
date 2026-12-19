# Wisp

A private Android browser that leaves no trace. Material Expressive, built on Mozilla's GeckoView with uBlock Origin built in.

[**Download the latest APK**](https://github.com/AnasRiz911/Wisp/releases/latest) · Needs Android 8 or newer on a 64-bit (arm64) phone.

| Home | A page | Menu |
|---|---|---|
| <img src="docs/images/home.png" width="240" alt="Home"> | <img src="docs/images/page.png" width="240" alt="A page"> | <img src="docs/images/menu.png" width="240" alt="Menu"> |

*Screenshots are from an Android emulator.*

## What it does
- **No cookies.** All cookies are blocked, including third-party ones.
- **No downloads.** Files are ignored, not saved.
- **No history, no accounts, no analytics.** Nothing is recorded, and there is nothing to sync.
- **Wipes itself.** When you leave the app, and again when it starts, the page, history, cookies, site data and caches are erased.
- **One media player.** Videos and sounds play in Wisp's own Material Expressive player, with a wavy progress line, ±10 seconds, speed, mute, loop and full screen. Files with a plain web address are played by the app itself with a cache that is erased with everything else.
- **Asks before leaving a site.** Redirects to another site, pop-ups and scripts that move you away wait for your answer.
- **No background.** Media stops when you leave the app, and the app closes itself after wiping.
- **Auto-clear.** After 5 minutes without use everything is cleared. This cannot be turned off.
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
