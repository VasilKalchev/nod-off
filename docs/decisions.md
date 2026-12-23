# Technical decisions

## Idle time comes from key presses

Apps that keep the screen on hold off the TV's own auto-off during playback. An accessibility
service sees every remote key press, so the app can measure idle time itself, whatever is
playing. The cost is that the user has to allow an accessibility service. It asks for key events
only and cannot read the screen.

## Own countdown, with Android's timer as a fallback

Android's hidden `attentive_timeout` alone would turn the TV off during playback, but its
warning is short and shows no time left. The app draws its own countdown and keeps
`attentive_timeout` a few minutes later, so the TV still turns off if TCL kills the service.

## The cancelling key press is consumed

Without this, pressing OK or Back to keep watching would also pause or leave the video. Volume
and power keys still pass through, because people expect those to work at any time.

## The screen stays black until the panel is off

The TV needs a moment to go dark after the sleep request. Removing the countdown at zero made
the picture flash back, so a black overlay stays until after the screen is off. A 5 second limit
gives the picture back if the TV ignores the request.

## Permissions over adb

`WRITE_SECURE_SETTINGS` and `DUMP` cannot be granted on the TV itself. This makes setup harder,
but it needs no root and is done once. The app shows the exact commands and checks them live.

## Using TCL's own whitelist

TGuard kills background apps within seconds. The app adds itself to TGuard's whitelist through
its debugging interface. This is specific to TCL and could break with a firmware update. Then
the fallback timer still works.

## Plain Java, no libraries

The user interface is one screen and one card, built with standard Android views in code. This
keeps the APK around 0.6 MB and avoids dependency updates. Gradle's built-in Kotlin support is
turned off, because it packed the Kotlin library into an app that does not use it.

## One APK, Android 11 and newer

The app runs on API level 30 (Android 11, the TV it is made for) and up, and targets API level
36 (Android 16). Version 1.0 targeted level 30, and Play Protect blocked its installation on
Android TV 16 as "built for an older version of Android". The target has to rise from time to
time to avoid that.
