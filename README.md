# Nod Off

Android TV app for the TCL TV: turns the TV off after a chosen idle time (no remote
button pressed), even while a video plays, with a 2 minute on-screen countdown in the
top-right corner (a small see-through card; by default the screen fades to black over the
last 10 seconds before the TV turns off). The button press that cancels the countdown stops there: it does not also
pause or leave the video (volume and power keys still pass through).

To install it, follow the [setup guide](#setup-guide).

How it works:
- Three timers, set in the app: turn-off time, countdown length (default 2 min) and the
  Android backup delay (default 5 min). They live in device-protected prefs; the backup is
  written to `Settings.Secure.attentive_timeout` as turn-off + backup, so Android's own
  inattentive sleep still turns the TV off if the app is not running.
- Sound row: Off, Chime, Marimba or Sleepy (a preview plays on change). Each set
  has a rising sound for when the countdown appears and a falling one for 10 s left (when
  the countdown also turns orange). All are synthesized by `tools/make_chime.py app/src/main/res/raw` and
  use the media stream, so they follow the TV volume.
- The main screen shows only turn-off time, countdown length and sound, plus "Test
  countdown". "More settings" unfolds the rest: appearance (colour theme for this screen
  and the popup: Night, Graphite, Forest, Plum or Ember; the popup's position, size and
  background opacity), final seconds (when the second sound plays,
  the countdown turns orange, and, if switched on, the ticking (tick/tock every second) and
  the fade to black run), and the
  Android fallback delay. While an Appearance row has focus, the service shows the real popup,
  as set, over a stand-in picture (the other rows hide, the popup rows move clear of it).
  While an Ending row has focus, the final seconds play out the same way, in a loop: from
  3 s before them to zero, with the orange, second sound, ticking and the picture dimming.
- The app shows the live idle time and has a "Test countdown" button: a 15 s countdown that
  looks and sounds like the real one, but at zero it holds the dark screen for 2.5 s with
  "Test over" and comes back instead of turning the TV off.
- `IdleService` (accessibility service) watches key events, shows the countdown and puts
  the TV to sleep with `GLOBAL_ACTION_LOCK_SCREEN`.
- TCL's TGuard memory manager kills background apps, so the service adds itself to
  TGuard's kill whitelist on every start (lasts until reboot).
- Android does not restart an accessibility service it saw die. If the app finds its service
  enabled but not running, it disables and re-enables it once; if that fails it shows a setup
  checklist (permissions, service, Safety Guard steps) in place of the settings. To look at
  the checklist without breaking anything:
  `adb shell am start --activity-single-top -n io.github.vasilkalchev.nodoff/.MainActivity --es setup_preview fresh` (or `tcl` for
  only the Safety Guard step left); it lasts until you leave the app.
- At zero the screen is fully black and stays so until the panel is off; this TV takes
  about 0.7 to 0.9 s to go dark after the sleep request. To watch a real turn-off without
  waiting, set any turn-off time from adb (only adb can send it, it needs DUMP), then set
  it back; without the extra it logs the current values under the tag NodOff:
  `adb shell am broadcast -n io.github.vasilkalchev.nodoff/.DebugReceiver --el off_after_ms 10000`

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

Accept the debugging prompt on the TV the first time. For an APK you built yourself, use its
path from [Build](#build). If more than one device is connected, add `-s TV_IP:5555` after
every `adb`.

### 3. Grant the permissions

Open Nod Off on the TV. It shows a "Finish setup" checklist. Run on the computer:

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
2. Open Auto Launch Permission. Go down to Nod Off, near the end of the list, and press right
   so that it says **Opened**.
3. Go back, open Relevance Start Permission and do the same there.

Leave "Auto manager" at the top of both lists alone. Use the TV menus for this:
`appops set` from adb does not stick. This command opens Permission Shield directly:

    adb shell am start -n com.tcl.guard/.permissionshield.main.activity.PermissionShieldActivity

### 5. Set the times and test

1. Open Nod Off and set "Turn off after" and "Countdown" with left and right.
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

## Build

Open the folder in Android Studio, or use the Gradle wrapper. It needs JDK 17 or newer and the
Android SDK, found through `ANDROID_HOME` or `sdk.dir` in `local.properties`.

    ./gradlew assembleDebug     # app/build/outputs/apk/debug/nod-off-debug.apk
    ./gradlew assembleRelease   # app/build/outputs/apk/release/
    ./gradlew lint

Android accepts an update only if it is signed with the same key as the installed app, so keep
the release key safe and backed up. The release APK is unsigned unless a `keystore.properties` file (ignored by git) in the project
root names a key:

    storeFile=/path/to/release.jks
    storePassword=...
    keyAlias=...
    keyPassword=...

An APK signed with a different key does not install over an existing one: uninstall first, then
repeat the setup guide.

Icon: a vector adaptive icon (`app/src/main/res/drawable/icon_fg.xml`, drawn from `tools/icon.svg`). The
launcher banner is rendered from `tools/banner.svg` by `tools/make_banner.sh`.

## Open items

- TalkBack: the countdown is announced when it appears ("TV turns off in 2 minutes. Press
  any button to keep watching") and every settings row has a spoken description. Not yet
  tested with TalkBack on.

## License

MIT, see [LICENSE](LICENSE).
