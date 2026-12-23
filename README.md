# Nod Off

An Android TV app that turns the TV off when nobody has pressed a remote button for a while,
even if a video is still playing. Before that it shows a countdown, and any button cancels it.

![The countdown in the corner of the screen: 0:32, TV turns off, press any button to keep watching](docs/screenshots/countdown.png)

It is made for TCL TVs, whose own auto-off cannot be set below 4 hours and does not run while
an app keeps the screen on. It has been tested on one TCL TV with Android 11 and on the Android
TV 12, 14 and 16 emulators. Other TVs are untested, and the Safety Guard steps only apply to TCL.

- Turns the TV off after 5 minutes to 8 hours without a button press.
- Shows a countdown of 15 seconds to 10 minutes first. The button that cancels it does nothing
  else, so the video does not pause (volume and power keys still work).
- Optional sounds, ticking and a fade to black at the end.
- Countdown position, size, opacity and colour theme, with a live preview.
- Falls back to Android's own timer if the app is not running.
- No internet permission, no ads, no tracking.

Setup needs a computer with adb, once. See the [setup guide](#setup-guide).

## Documentation

| | |
| --- | --- |
| [Setup guide](#setup-guide) | Install the app on a TV, step by step |
| [Usage](docs/usage.md) | Every setting and what it does |
| [Architecture](docs/architecture.md) | Components, and what happens from key press to standby |
| [Structure](docs/structure.md) | Where things are in the repository |
| [Building](docs/installation.md) | Build, sign and test from source |
| [Decisions](docs/decisions.md) | Why it is made this way |

## Setup guide

Written for a TCL TV with Android 11. You need the remote and a computer with
[adb](https://developer.android.com/tools/adb) on the same network. It takes about 10 minutes, once.

### 1. Turn on debugging on the TV

1. In Settings > System > About, press OK on the build entry 7 times. This unlocks
   Developer options.
2. In Settings > System > Developer options, turn on USB debugging (on some models also
   network debugging).
3. Find the TV's IP address in the network settings.

Menu names differ a little between models.

### 2. Install the app

    adb connect TV_IP:5555
    adb install nod-off.apk

Get `nod-off.apk` from the [releases page](https://github.com/VasilKalchev/nod-off/releases), or
[build it](#build) and use the path of the built APK. Accept the debugging prompt on the TV the
first time. If more than one device is connected, add `-s TV_IP:5555` after every `adb`.

### 3. Grant the permissions

Open Nod Off on the TV. It shows a "Finish setup" checklist:

![Setup checklist with the three adb commands](docs/screenshots/setup-checklist.png)

Run on the computer:

    adb shell pm grant io.github.vasilkalchev.nodoff android.permission.WRITE_SECURE_SETTINGS
    adb shell pm grant io.github.vasilkalchev.nodoff android.permission.DUMP
    adb shell pm grant io.github.vasilkalchev.nodoff android.permission.PACKAGE_USAGE_STATS

| Permission | Why the app needs it |
| --- | --- |
| `WRITE_SECURE_SETTINGS` | Turns on its own accessibility service and sets Android's fallback timer |
| `DUMP`, `PACKAGE_USAGE_STATS` | Ask TCL's memory manager not to kill the app |

Within a few seconds the checklist goes away and the settings appear.

### 4. Let it start by itself (TCL only)

Without this step the app works now but does not come back after a restart of the TV.

1. Open Safety Guard on the TV, then Permission Shield.

   ![Permission Shield with Auto Launch Permission and Relevance Start Permission](docs/screenshots/permission-shield.png)

2. Open Auto Launch Permission. Go down to Nod Off, near the end of the list, and press right
   so that it says **Opened**.
3. Go back, open Relevance Start Permission and do the same there. Both lists should show
   Nod Off like this (other apps are blurred here):

   ![Nod Off set to Opened in the Relevance Start Permission list](docs/screenshots/relevance-start.png)

Leave "Auto manager" at the top of both lists alone. Use the TV menus for this:
`appops set` from adb does not stick. This command opens Permission Shield directly:

    adb shell am start -n com.tcl.guard/.permissionshield.main.activity.PermissionShieldActivity

### 5. Set the times and test

1. Open Nod Off and set "Turn off after" and "Countdown" with left and right.

   ![Settings screen](docs/screenshots/settings.png)

2. Choose "Test countdown". It runs for 15 seconds and does not turn the TV off.
3. Restart the TV, open Nod Off and check that it shows "TV turns off at" with a time.

### Updating and removing

- Update: `adb install -r nod-off.apk`. Settings and permissions stay.
- [Obtainium](https://github.com/ImranR98/Obtainium) can check for updates and install them without
  a computer: add `https://github.com/VasilKalchev/nod-off` as an app. The first setup still needs
  adb. Not tested on a TV yet.
- If adb reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, the new APK is signed with another key.
  Uninstall the app and repeat steps 2 to 5.
- Remove: set "Turn off after" to Off first, which also clears Android's fallback timer, then
  `adb uninstall io.github.vasilkalchev.nodoff`.

### If the checklist comes back

- "Grant permissions" to do: repeat step 3. An uninstall removes the permissions.
- "Countdown service running" to do: repeat step 4, then open the app again.

## How it works

An accessibility service sees remote key presses, shows the countdown and puts the TV to sleep.
It does not read the screen content. A few minutes later than that, Android's hidden
`attentive_timeout` setting acts as a fallback if the service is not running. On TCL TVs the
service also adds itself to the memory manager's whitelist, so it is not killed in the
background. More in [Architecture](docs/architecture.md).

## Build

The app is plain Java with no libraries, built with Gradle. With JDK 17 or newer and the Android
SDK:

    ./gradlew assembleDebug     # app/build/outputs/apk/debug/nod-off-debug.apk

Release builds, signing and testing are in [Building from source](docs/installation.md).

## License

MIT, see [LICENSE](LICENSE).
