# PinApp

Android app for collecting pictures, videos, links and notes on free-form boards — mood boards,
project pre-planning, or just "stuff I want to keep together".

- **Projects** – the main screen lists your projects: title, start of the description, and an
  icon (the first picture on the board, or one you pick with *Set cover*).
- **Board** – a cork board you pan and zoom. Drag things around, tap to select, tap again to
  open. The corner handle on a selected item resizes and turns it. Notes live on the board next
  to the media.
- **Sharing** – share images, videos, text or links to PinApp from any app, pick a project (or
  create one) and the content is pinned into free space on its board. Text and links become
  notes. A shared link is fetched once to get its page's picture and title, and becomes a card
  with the picture on top. Recently used projects also appear directly in the system share sheet.
- **Export / import** – *Export project* in a board's menu saves it as a zip (`project.json` plus
  its `media/`). Opening such a zip with PinApp shows the board and offers to import it as a
  new project.

The only network access is fetching those link previews. Everything is stored on the device, one self-contained folder per project
(`files/projects/<id>/project.json` plus a `media/` directory).

## Installing

Grab an APK from the [releases page](https://github.com/fl0rek/pinapp/releases) and open it on
your phone (Android 8.0 or newer). Each release has two files:

- `pinapp-vX.Y.Z.apk` – the release build, small and optimised. This is the one to use.
- `pinapp-vX.Y.Z-debug.apk` – the debug build. It installs next to the release one as
  "PinApp (debug)" with its own data.

## Building

Needs JDK 21 and the Android SDK (platform 36).

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest
```

The tests include a headless walkthrough of the real UI (Robolectric) that saves pictures of
each screen to `app/build/outputs/screens/`.

`./gradlew assembleRelease` produces an unsigned APK unless a signing key is supplied through
the environment: `PINAPP_KEYSTORE_FILE`, `PINAPP_KEYSTORE_PASSWORD`, `PINAPP_KEY_ALIAS` and,
if it differs from the keystore password, `PINAPP_KEY_PASSWORD`.

## Releasing

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Push a tag named after the version, e.g. `v0.2.0` (or run the *Release* workflow by hand
   and give it the tag).

The workflow tests, builds both APKs, signs the release one and publishes a GitHub release. It
needs three repository secrets: `PINAPP_KEYSTORE_BASE64` (the keystore, base64-encoded),
`PINAPP_KEYSTORE_PASSWORD` and `PINAPP_KEY_ALIAS`. Keep the keystore safe: Android only accepts
updates signed with the same key.

## Licences

The app is licensed under the terms in `LICENSE`. The bundled Caveat font is under the SIL Open
Font License, see `licenses/Caveat-OFL.txt`.
