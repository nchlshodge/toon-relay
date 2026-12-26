# Toon Relay

A hands-off cartoon block for Fire TV. Pick a block (Saturday Morning, After School or Late Night), press OK once, and Toon Relay plays a shuffled lineup of your kids' shows, one episode after another, opening each streaming app for you. No remote juggling.

- **Shuffle-bag:** every enabled show plays once before any repeats, never the same show twice in a row.
- **In order:** each show plays its episodes in order and remembers where it left off, separately for each block.
- **Streaming services:** Tubi, Paramount+, Disney+, Max, Prime Video and Netflix.
- **Add shows** from a phone (a small page the TV serves while the add screen is open) or by searching on the TV with the remote.
- **Parent area** with an optional parent lock for the Late Night block (off until a parent turns it on).
- **Stop any time:** press the remote's Menu (three lines) button three times.
- **Link two TVs** on the same network so they share shows, lineups and episode progress.

**Toon Relay does not provide any shows or streams.** It is not a way to watch anything you haven't paid for. It only opens shows on streaming services you already pay for or use, in those services' own apps, and plays them back to back. You need your own subscriptions (or free accounts, such as Tubi), and every service's own terms and ads still apply. It never plays, copies or downloads video itself.

Toon Relay is not affiliated with, endorsed by, or sponsored by any streaming service. All service names and logos belong to their owners.

## Build

Needs JDK 17+ and the Android SDK (platform 36). Create `local.properties` with `sdk.dir=/path/to/Android/sdk`, then:

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
adb connect <fire-tv-ip>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On the TV, turn on **Toon Relay** under Accessibility (it presses Resume and profile buttons) and, for end-of-episode detection on Netflix and similar, Notification access. The setup wizard walks through the rest.

A signed release build for the Amazon Appstore is described in [docs/STORE_SUBMISSION.md](docs/STORE_SUBMISSION.md).

## Third-party code

- [ZXing core](https://github.com/zxing/zxing) (Apache License 2.0) draws the QR code on the add-a-show screen.

## Docs

- [Privacy policy](docs/PRIVACY.md)
- [Appstore submission checklist](docs/STORE_SUBMISSION.md)
- [Other platforms (Google TV / Android TV, Roku, LG), parked](docs/PORTING.md)
- [Catalog tool](docs/catalog-tool.md) (a developer helper for building `catalog/catalog.json` from a Mac)
