# AGENTS.md

Handoff notes for anyone, human or AI, picking up this project. Last updated 2026-12-22.

## Goal

The owner has an Oppo Find X9 Pro and wants to see a live picture from its 4th rear camera, the "True Color" multispectral sensor. Oppo describes it as 9 spectral channels in 48 zones, used for colour correction.

## Current state: not working

- The source is version 1.2.
- On the phone, opening cameras 1 to 7 fails with `camera error 4` (`ERROR_CAMERA_DEVICE`). The cause is unknown.
- No live picture from this app has been confirmed for any camera.
- It is not known whether the phone's own camera app still works after that error, or whether a restart clears it. Ask the owner first.

## Facts from the phone

Device: OPPO CPH2791, Android 17, build `CPH2791_17.0.2.301(EX01)`.

An earlier plain viewer (no Shizuku, not in this repo) reported:

| ID | Visible to normal apps | Details | Open test |
|---|---|---|---|
| 0 | yes | rear, combined, 6.75 mm | opened |
| 1 | yes | front, 3.20 mm | opened |
| 2 | yes | main, 6.75 mm, part of 0 | opened |
| 3 | yes | ultrawide, 2.31 mm, part of 0 | opened |
| 4 | yes | telephoto, 16.53 mm, part of 0 | opened |
| 5, 6, 7 | no | refused as "system only device" | refused |

"Opened" means the camera opened and was closed again. Streaming was not recorded.

Also reported by the owner:

- `*#899#` (Oppo's own camera test) shows a live picture from the 4th camera.
- `dumpsys package com.android.shell` shows `SYSTEM_CAMERA` as `granted=true`.
- An early build failed its scan with `format 0x1000 was not defined in either ImageFormat or PixelFormat`.

## Not known, do not assume

- Which of 5, 6 or 7 is the 4th camera, or whether any of them is.
- Which camera reports format `0x1000`, and what that format contains.
- Whether error 4 comes from this app's code, the phone's camera service or Oppo's restrictions.

## Code map

All under `app/src/main/`, package `local.cam4.shizuku`:

- `java/.../MainActivity.java`: interface, Shizuku permission, helper connection, saving pictures.
- `java/.../UserService.java`: helper process started by Shizuku. Lists cameras, opens one, sends JPEG frames back.
- `java/.../Frames.java`: converts YUV and RAW buffers to pixels. No Android dependencies.
- `aidl/.../ICam4.aidl`, `ICam4Cb.aidl`: calls between the app and the helper.
- `app/src/test/`: tests for `Frames` only.

## History

- **1.0:** first Shizuku version.
- **1.1:** corrected the check for combined cameras. Added a retry through the parent camera.
- **1.2:** one camera failing to report its formats no longer stops the whole scan. The `0x1000` fix was checked by reading the code; no successful scan report from the phone has been seen.

Two code reviews were done on 1.2. None of their findings have been fixed. They are listed under "Known issues" in `README.md`. Neither review explains error 4.

## Build and test

Needs JDK 17 or later, Android SDK 34 and Gradle 8.7. There is no Gradle wrapper in the repo.

    gradle testDebugUnitTest assembleDebug

The camera and Shizuku code can only be tested on the phone. A passing build does not show that a camera opens.

## Working rules

- Say what was tested on the phone and what was not.
- Keep the app without internet permission.
- The owner has not agreed to root the phone or unlock its bootloader. Do not make either a requirement.
- Do not commit APKs, keystores or `local.properties`.
- Update this file and `README.md` when the status changes.
