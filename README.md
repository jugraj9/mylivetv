# My Live TV

A personal live TV guide for Android phones and TVs. Same channel lists and the same two permissions
(`INTERNET`, `ACCESS_NETWORK_STATE`) as the Live TV 1.0.32 app, written from scratch in plain Java with no
libraries.

Channels come from the public lists at https://github.com/antgash/nuvio-livetv (`data` branch), updated daily:
`countries.json`, `categories.json`, `c/<country>.json` (channels and streams) and `now/<country>.json` (guide).
Downloads are cached in the app's cache folder (lists 6 h, guide 30 min).

## Use it
- **TV remote:** Up/Down picks a channel (it previews after a moment), OK goes full screen, Up/Down or CH+/CH-
  changes channel there, Back returns to the guide. Up from the top row reaches the filters.
- **Phone:** tap a channel to preview it, tap it again (or tap the video) for full screen, swipe up/down on the
  video to change channel, Back returns to the guide.

## Build
JDK 17 and the Android SDK (platform 34, build-tools 34.0.0); `local.properties` points at the SDK.

    JAVA_HOME=C:/Users/gurve/tools/jdk17 ./gradlew --no-daemon assembleRelease

The APK is `app/build/outputs/apk/release/app-release.apk`, signed with the personal key in `keystore/`
(not in git). Keep `keystore/` backed up: without it, a new build cannot update the installed app and has to
replace it.
