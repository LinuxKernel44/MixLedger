# MixLedger for Android

Native Android client for [MixLedger](../README.md): Kotlin and Jetpack Compose, with a single light theme, **Fern** (a generated fern wallpaper, leaf-green actions, Figtree), and a **Liquid Glass** interface on Android 13+ (the same design with flat translucent panels on older versions).

> **Status: under construction.** The design system, the Liquid Glass engine, its settings screen, the server setup, studio sign-in, the demo mode and the studio screens (dashboard, projects, songs, alerts, journal, search) the audio player, and the client and delivery modes are in place. The remaining screens are being built milestone by milestone. See the [changelog](../CHANGELOG.md).

## What is here

| Path | What |
|---|---|
| `app/` | The application (`io.github.linuxkernel44.mixledger`) |
| `liquidglass/` | Vendored [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) with a render-resolution option (see [NOTICE.md](NOTICE.md)) |
| `app/.../ui/theme` | The Fern theme: one palette, fonts (Figtree, JetBrains Mono) and the type scale. There is no dark theme |
| `tools/gen_fern.py` | Generates the wallpaper (`app/src/main/res/drawable-nodpi/fern_wallpaper.jpg`); needs numpy and Pillow |
| `app/.../ui/glass` | The `glass()` modifier: real Liquid Glass when supported, flat panel otherwise |
| `app/.../ui/components` | Buttons, chips, switch, slider, text field, cards, top and tab bars, dialogs, sheets, icons |
| `app/.../ui/settings` | Liquid Glass settings (quality, resolution, refresh rate, roundness, droplet, blur, refraction...) |
| `app/.../data` | Networking (OkHttp, scoped cookie jars, CSRF), encrypted session store, auth API with a demo implementation |
| `app/.../data/studio` | Studio API models, the HTTP repository and an offline sample repository for the demo |
| `app/.../playback`, `data/player`, `ui/player` | Media3 engine (two players in step for A/B), media session service, offline cache, waveform, mini and full player |
| `app/.../data/client`, `ui/client` | Private links: parsing, saved links, client and delivery repositories, the client and delivery screens |
| `app/.../notify` | Background check for new client activity (WorkManager) and the notifications it posts |
| `app/.../ui/onboarding`, `ui/studio` | Server setup, sign-in, the signed-in shell and the studio screens |
| `app/.../ui/gallery` | A design gallery that shows every component (debug aid) |

## Requirements

- JDK 21
- Android SDK with platform `android-37.2` and build-tools `37.0.0` (`sdkmanager "platforms;android-37.2" "build-tools;37.0.0"`)
- A device or emulator on Android 8.0 (API 26) or newer. Liquid Glass needs Android 13 (API 33) or newer.

## Build and test

```bash
cd android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # once
./gradlew :app:testDebugUnitTest          # unit tests
./gradlew :app:assembleDebug              # app/build/outputs/apk/debug/MixLedger-<version>-debug.apk
adb install -r app/build/outputs/apk/debug/MixLedger-*-debug.apk
```

From the repository root, `make android` and `make android-test` do the same. `make android-ui-test` (or
`./gradlew :app:connectedDebugAndroidTest`) runs the UI tests on a connected device or emulator: they drive the real app
through the demo, so no server is needed. CI runs them on an Android 14 emulator.

The debug build installs next to a release build (its application ID ends in `.debug`).

## Release signing

Release APKs are signed with a dedicated key that is **never** stored in the repository.
`app/build.gradle.kts` reads `~/.mixledger-signing/keystore.properties` (or the path in `KEYSTORE_PROPERTIES`):

```properties
storeFile=/home/you/.mixledger-signing/mixledger-release.jks
storePassword=...
keyAlias=mixledger
keyPassword=...
```

Without that file `assembleRelease` falls back to the debug key, so contributors can still build. Back the keystore up: if it is lost, installed copies can no longer be updated.

## Releasing

1. Bump `versionName` and `versionCode` in `app/build.gradle.kts` and note the change in `CHANGELOG.md`.
2. `APP_LINK_HOST=your.domain make android-release` builds the shrunk, signed APK
   (`app/build/outputs/apk/release/MixLedger-<version>.apk`). Check it with
   `apksigner verify --print-certs`: the SHA-256 must match `MIXLEDGER_ANDROID_CERT_SHA256` on your server.
3. Smoke-test the release build (R8 removes code, so a debug run is not enough): link, playback, a comment.
4. `gh release create vX.Y.Z-android <apk> --notes ...`.

The APK attached to the public GitHub releases is built for the placeholder host, so it is generic: a self-hoster who
wants links to open in the app builds their own with `APP_LINK_HOST`, signed with their own key.

## Links that open in the app

The manifest accepts `https://HOST/p/...` and `https://HOST/d/...`, where `HOST` is your server. It is set at build time
(`APP_LINK_HOST=your.domain`, or `appLinkHost=` in `keystore.properties`; the default is the placeholder
`mixledger.example.com`). For Android to trust the app for that host, the server must publish
`/.well-known/assetlinks.json`: set `MIXLEDGER_ANDROID_CERT_SHA256` to the fingerprint of your signing key
(`keytool -list -v -keystore mixledger-release.jks`) and redeploy. Without it, links simply open in the browser, and the
app still accepts pasted links. *Settings → Links* shows the built-in domain next to your server's and Android's verification
state. Android takes the list of domains from the manifest, so it cannot be changed while the app runs.

## Liquid Glass

The glass comes from Kyant0's AndroidLiquidGlass. It needs AGSL runtime shaders (Android 13+). Every glass surface goes through one modifier, `Modifier.glass(shape, role)`:

- **Supported and enabled**: the surface refracts and blurs the layer behind it.
- **Otherwise**: it draws the flat panel of the web app (solid ink pills, hairline borders). Layouts are identical.

Settings are applied live: *Settings → Liquid Glass* has the same controls as OpenLiquidLauncher (effects quality, effects resolution, refresh rate, roundness, droplet look, blur, refraction height and strength, surface opacity, chromatic dispersion).

## Design notes

- Colors, radii and type come from `backend/app/static/assets/app.css`, so web and app stay in step.
- No Material 3: components are small and hand-made, so they can be glass.
- Text is American English throughout.
