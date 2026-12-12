# Screen Loupe for Android

A Kotlin port of the floating magnifier core of [Screen Loupe](https://github.com/ayenora/screen-loupe)
(macOS) for Android, targeting **Android 16 (API 36)**.

Place a floating loupe window over any part of the screen and inspect it magnified:

- real-time magnification via MediaProjection screen capture and a
  `TYPE_APPLICATION_OVERLAY` window;
- pinch or buttons to zoom between 1x and 10x, tap inside the loupe to centre it
  on that point, drag the handle to move the window;
- a freeze frame to hold transient states, and a pixel grid and crosshair;
- nothing is saved or sent anywhere: captured pixels stay in memory and are only
  shown in the loupe window.

## Requirements

- Android Studio (with SDK Platform 36) or Android SDK command-line tools
- A device or emulator on Android 10 (API 29) or later; verified against
  Android 16 (API 36) behaviour:
  - edge-to-edge is enforced, so the main activity handles window insets;
  - MediaProjection requires a `mediaProjection` foreground service started
    before projection access (Android 14+), which this app does.

## Build

```sh
./gradlew assembleDebug   # generate the wrapper first if missing: gradle wrapper
```

or open the folder in Android Studio and run it on a device.

## Permissions

- **Display over other apps** — for the floating window (`SYSTEM_ALERT_WINDOW`).
- **Screen recording** — the standard Android MediaProjection consent dialog each
  session; granted to the app, not stored.

## Scope

This port covers the core floating magnifier. Not ported (yet): the screenshot
studio, colour meter, reference layers, colour vision simulation, Copy Text,
and the window magnet. Those are candidates for future work.
