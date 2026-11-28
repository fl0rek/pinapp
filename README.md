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
  notes. Recently used projects also appear directly in the system share sheet.

Everything is stored on the device, one self-contained folder per project
(`files/projects/<id>/project.json` plus a `media/` directory).

## Building

Needs JDK 17+ and the Android SDK (platform 36).

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest
```

The tests include a headless walkthrough of the real UI (Robolectric) that saves pictures of
each screen to `app/build/outputs/screens/`.

## Licences

The app is licensed under the terms in `LICENSE`. The bundled Caveat font is under the SIL Open
Font License, see `licenses/Caveat-OFL.txt`.
