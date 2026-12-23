# Nod Off

An Android TV app that turns the TV off when nobody has pressed a remote button for a while,
even if a video is still playing. Before that it shows a countdown, and any button cancels it.

![The countdown card in the corner, previewed from the settings](docs/screenshots/countdown.png)

It is made for TCL TVs, whose own auto-off cannot be set below 4 hours and does not run while
an app keeps the screen on. It has been tested on one TCL TV with Android 11. Other Android TVs
are untested, and the Safety Guard steps do not apply to them.

- Turns the TV off after 5 minutes to 8 hours without a button press.
- Shows a countdown of 15 seconds to 10 minutes first. The button that cancels it does nothing
  else, so the video does not pause (volume and power keys still work).
- Optional sounds, ticking and a fade to black at the end.
- Countdown position, size, opacity and colour theme, with a live preview.
- Falls back to Android's own timer if the app is not running.
- No internet permission, no ads, no tracking.

Setup needs a computer with adb, once. See the [setup guide](#setup-guide).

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
first time. If more than one device is connected, add `-s TV_IP:5555` after
every `adb`.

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
- If adb reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, the new APK is signed with another key.
  Uninstall the app and repeat steps 2 to 5.
- Remove: set "Turn off after" to Off first, which also clears Android's fallback timer, then
  `adb uninstall io.github.vasilkalchev.nodoff`.

### If the checklist comes back

- "Grant permissions" to do: repeat step 3. An uninstall removes the permissions.
- "Countdown service running" to do: repeat step 4, then open the app again.

## How it works

- `IdleService`, an accessibility service, sees remote key presses, shows the countdown and
  puts the TV to sleep with `GLOBAL_ACTION_LOCK_SCREEN`. It does not read the screen content.
- The fallback is Android's hidden `Settings.Secure.attentive_timeout`, set to the turn-off
  time plus 5 minutes by default.
- TCL's memory manager (TGuard) kills background apps, so the service adds itself to TGuard's
  kill whitelist on every start. The whitelist lasts until reboot. It also adds the other
  apps that have an accessibility service turned on.
- Android does not restart an accessibility service it saw die. If the app finds its service
  enabled but not running, it turns it off and on once. If that fails, it shows the setup
  checklist.
- At zero the screen turns black and stays black until the panel is off, so the picture does
  not flash back.
- Settings are in device-protected storage, so the service can read them right after boot.

## Build

Open the folder in Android Studio, or use the Gradle wrapper. It needs JDK 17 or newer and the
Android SDK, found through `ANDROID_HOME` or `sdk.dir` in `local.properties`.

    ./gradlew assembleDebug     # app/build/outputs/apk/debug/nod-off-debug.apk
    ./gradlew assembleRelease   # app/build/outputs/apk/release/
    ./gradlew lint

Android accepts an update only if it is signed with the same key as the installed app, so keep
the release key safe and backed up. The release APK is unsigned unless a `keystore.properties`
file (ignored by git) in the project root names a key:

    storeFile=/path/to/release.jks
    storePassword=...
    keyAlias=...
    keyPassword=...

An APK signed with a different key does not install over an existing one: uninstall first, then
repeat the setup guide.

## Development

The app is plain Java with no libraries. The settings screen can be tested over adb, but key
presses sent with `adb shell input` do not reach the service: cancelling the countdown needs a
real remote.

Show the setup checklist without breaking the setup (`fresh`, or `tcl` for only the Safety
Guard step left). It lasts until you leave the app:

    adb shell am start --activity-single-top -n io.github.vasilkalchev.nodoff/.MainActivity --es setup_preview fresh

Watch a real turn-off without waiting. Set the time back afterwards; without the extra, the
command logs the current values under the tag `NodOff`:

    adb shell am broadcast -n io.github.vasilkalchev.nodoff/.DebugReceiver --el off_after_ms 10000

Generated files:

- Sounds: `python3 tools/make_chime.py app/src/main/res/raw`
- Launcher banner: `tools/make_banner.sh` renders `tools/banner.svg` (needs ImageMagick and
  the Inter font)
- Icon: `app/src/main/res/drawable/icon_fg.xml`, drawn by hand from `tools/icon.svg`

Not tested yet: TalkBack. The countdown is announced and every settings row has a spoken
description.

## License

MIT, see [LICENSE](LICENSE).
