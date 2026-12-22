# Oppo Camera Viewer (Shizuku)

Experimental Android app that lists the cameras on an Oppo Find X9 Pro and tries to show a live picture from each, using [Shizuku](https://shizuku.rikka.app/) for camera access.

## Status: not working

Version 1.2 source, unchanged. On a Find X9 Pro (CPH2791, Android 17), opening cameras 1 to 7 failed with `camera error 4` (camera device error). The cause has not been found. If cameras stop working in other apps, force stop this app and restart the phone.

Only the frame conversion code has automated tests.

## Known issues

- `UserService`: the `parents` map is shared between threads without locking.
- `UserService`: `destroy()` closes the camera outside the camera thread.
- `UserService`: the local `@Keep` annotation does nothing, so a minified build could break.
- `MainActivity`: `stop()` is called on the main thread and can briefly block it.
- `MainActivity`: Shizuku is checked once at startup, so the app may wrongly say it isn't running. Tap Retry.

## Build

Needs JDK 17 or later, Android SDK 34 and Gradle 8.7.

    gradle assembleDebug

The APK is written to `app/build/outputs/apk/debug/`.
