# Amazon Appstore submission checklist

Treat Amazon's current developer documentation as the authority: requirements change. This list covers what is specific to this app.

## 1. Build a signed release APK
1. Create a key once (keep it and its passwords safe and OUT of git; losing it means you cannot update the app):
   `keytool -genkeypair -v -keystore toonrelay-release.jks -alias toonrelay -keyalg RSA -keysize 2048 -validity 10000`
2. Copy `keystore.properties.example` to `keystore.properties` and fill it in.
3. `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`
4. Raise `versionCode` in `app/build.gradle` for every upload.

## 2. Decisions only you can make
- **Package name.** The app id is still `com.saturday.morning` from the first version. It cannot change after publishing. Decide now whether to keep it or switch (a switch makes the TVs you already use treat it as a new app, so Accessibility and Notification access must be turned on again).
- **Developer name, contact email and privacy-policy URL.** Fill in `docs/PRIVACY.md` (date and contact), then host it somewhere public (for example GitHub Pages on this repo) and give Amazon that address.
- **License for the repository.** None is included. Without one the code is "all rights reserved" even though it is visible. Choose one if you want others to reuse it.

## 3. Store listing assets
- 512x512 icon: `app/src/main/res/drawable/icon.png`. Banner: `.../banner.png`.
- Screenshots: capture 1920x1080 images from the TV (setup wizard, home, Parent settings, search, a show playing).
- Short and long description, category (Kids / Entertainment), content rating questionnaire, target device: Fire TV.

## Required wording in the listing
Put this plainly near the top of the description (and keep it in the screenshots' captions if you add any):

> Toon Relay does not provide any shows or streams. It is a way to play shows from streaming services you already pay for or use (such as Netflix, Disney+, Max, Prime Video, Paramount+ and Tubi) back to back, without picking each episode yourself. You need your own subscriptions. Toon Relay is not affiliated with or endorsed by any streaming service.

## 4. Things that may draw review questions
- **Accessibility service.** Amazon, like Google, may ask you to justify it. Explanation: it presses Resume/profile buttons in streaming apps and detects an end-of-episode prompt, for people who cannot easily do this themselves, and is optional. The description in `strings.xml` (`helper_description`) is what users see in the system list. Say plainly in the listing what it does.
- **Notification access** and the `KILL_BACKGROUND_PROCESSES` permission: also explain in the listing.
- **Third-party services.** Name search on Disney+, Max, Prime Video and Netflix uses JustWatch's unofficial web interface, and adding shows reads the streaming services' public web pages. These are not official APIs. They can change or be blocked, and their terms may not allow it in a published app. Review them before release or replace them with licensed data.
- **Trademarks.** Do not use the services' logos in the listing. Say "works with your own subscriptions" and keep the non-affiliation line from the README.
- **Controls other apps.** The app launches other apps and presses their buttons. Describe this accurately.

## 5. Test on real devices before submitting
Install the release APK on a Fire TV, run through the setup wizard, play a block on each service you claim to support, and try the Menu-three-times stop and the two-TV link.
