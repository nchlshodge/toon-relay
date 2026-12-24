# Other platforms (earmarked, not started)

**Status: parked.** Nothing here is scheduled. Pick it up once the Fire TV version is where we want it.
Items marked _(unconfirmed)_ were not verified against Amazon, Google, Roku or LG documentation, or are inference; check before relying on them. Research date: 2026-12-24.

## 1. Google TV / Android TV (Sony, TCL Google TV models, Chromecast with Google TV, Google TV Streamer, Philips, etc.)

**Verdict: the best next platform.** It runs the same Android code, so most of the app carries over. The work is meeting Google Play's rules, which are stricter than Amazon's in two places.

### What stays the same
Planner, catalog, search and add-a-show, phone page, TV-to-TV link, parent lock, settings UI. Pure Java, so no 32/64-bit native-library work.

### What must change
| Area | Today (Fire TV) | Google Play for TV |
|---|---|---|
| **targetSdk** | 28 | Play requires 34 or higher for TV apps (Google's table; general apps need 36 from 2026-08-31) |
| **Package format** | APK | App Bundle (AAB) is mandatory for TV apps |
| **Banner / icon** | 1280x720 banner, 512 icon | `android:banner` 320x180 xhdpi **containing the app name**; icon at least 160x160 |
| **Foreground service** | no type | from API 34 must declare a type (`mediaPlayback` or `specialUse`; `specialUse` is reviewed by Google) and be declared in Play Console |
| **Accessibility service** | on, no special rules | Play restricts it (see below) |
| **Stop cue** | Menu x3 | Google TV remotes have no Menu button, and TV quality rules say not to depend on Menu. Needs a different cue. |
| **Streaming app packages and deep links** | Fire TV packages (e.g. Prime `com.amazon.firebat`) | differ per service on Android TV _(unconfirmed)_; the catalog needs a per-platform set |
| **Notification access** | cannot be turned on from Fire OS Settings | Android TV has a Settings screen for it _(unconfirmed)_, which would make end-of-episode detection available to ordinary users |

### The two big risks
1. **Background launches (largest engineering risk).** Since Android 10 (targetSdk 29+), a service cannot start another app's screen unless an exception applies. Our foreground service does exactly that when it opens each next episode. Google's documented exceptions are: our own screen is visible, a notification the user taps, or the user-granted "display over other apps" permission. A foreground service on its own is not listed _(inference)_. We stay on targetSdk 28 on Fire TV for this reason. **Do a prototype on a real Google TV device at targetSdk 34 before committing to this platform.**
2. **Accessibility policy.** Play only allows apps whose main purpose is helping people with disabilities to claim the accessibility-tool status. Others must show a prominent in-app disclosure with explicit consent (a separate screen, not just the store text), fill in a Play Console declaration, and record a video of the consent flow. Automation is only allowed if it is deterministic, rule-based and user-defined; anything that decides or plans actions on its own is prohibited. Pressing Resume and picking a saved profile fits the allowed kind _(inference)_, but the policy does not mention automating streaming apps specifically.

### Smaller items
- TV quality criteria (Tier 3): everything works with the D-pad, back button returns toward the TV home screen, full-screen non-transparent background, nothing cut off at the edges, landscape, no error messages, listing matches function, unaltered TV screenshot.
- Google Play requires a privacy policy, the Data safety form, a content rating, and a target-audience declaration. If the audience includes children, Google's Families rules apply _(unconfirmed; read them first)_.
- `KILL_BACKGROUND_PROCESSES` is requested today; confirm we need it, and drop it if not.
- One-time Play developer registration fee _(unconfirmed amount)_.
- Test hardware: a Google TV Streamer or Chromecast with Google TV, plus a Sony and a TCL set before claiming support. TCL also makes Roku TVs, which are a different platform (section 2).

### Suggested order when we pick this up
1. Prototype: build at targetSdk 34 on a Google TV device and see whether episode-to-episode launching still works, and by which route.
2. Add a platform field to the catalog so each service has Fire TV and Android TV packages and links.
3. Design a stop cue that works on a Google TV remote.
4. Add the accessibility disclosure and consent screen to the setup wizard (also helps the Amazon review).
5. AAB build, 320x180 banner, foreground service type, Play Console declarations, store listing.

## 2. Roku TV
Not a port: a rewrite. Roku channels are written in BrightScript/SceneGraph and cannot run Android code. A channel has no accessibility service, cannot read another channel's playback state, cannot keep running behind another channel, and cannot hear the remote while another channel is in front _(all unconfirmed against current Roku docs)_. That removes the "relay" itself: the TV could not hop to the next episode on its own.
Possible route: a **controller on another device** (a phone app or small always-on box) that uses Roku's network control to launch each show, send remote keys, and read what is playing. That is a separate product with its own store review. Research Roku's external control interface before deciding.

## 3. LG webOS
Also a rewrite (web technology, LG Content Store). Same limits as Roku for other apps: no accessibility automation, no reading other apps' playback, no background hopping _(unconfirmed)_. LG TVs also have a network control interface a phone or box could use _(unconfirmed)_.

## 4. What could be shared across any port
The scheduling rules (shuffle-bag, in order, per-block progress), the catalog format, the show lookups and the sync protocol are plain logic. If a second platform happens, move them into a small shared core with its own tests first.
