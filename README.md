# Nod Off

Android TV app for the TCL TV: turns the TV off after a chosen idle time (no remote
button pressed), even while a video plays, with a 2 minute on-screen countdown in the
top-right corner (a small see-through card; by default the screen fades to black over the
last 10 seconds before the TV turns off). The button press that cancels the countdown stops there: it does not also
pause or leave the video (volume and power keys still pass through).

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

## Build

Open the folder in Android Studio, or use the Gradle wrapper. It needs JDK 17 or newer and the
Android SDK, found through `ANDROID_HOME` or `sdk.dir` in `local.properties`.

    ./gradlew assembleDebug     # app/build/outputs/apk/debug/nod-off-debug.apk
    ./gradlew assembleRelease   # app/build/outputs/apk/release/
    ./gradlew lint

The release APK is unsigned unless a `keystore.properties` file (ignored by git) in the project
root names a key:

    storeFile=/path/to/release.jks
    storePassword=...
    keyAlias=...
    keyPassword=...

An APK signed with a different key does not install over an existing one: uninstall first, then
repeat the one-time setup.

Icon: a vector adaptive icon (`app/src/main/res/drawable/icon_fg.xml`, drawn from `tools/icon.svg`). The
launcher banner is rendered from `tools/banner.svg` by `tools/make_banner.sh`.

One-time setup on the TV:

    adb install -r app/build/outputs/apk/debug/nod-off-debug.apk
    adb shell pm grant io.github.vasilkalchev.nodoff android.permission.WRITE_SECURE_SETTINGS
    adb shell pm grant io.github.vasilkalchev.nodoff android.permission.DUMP
    adb shell pm grant io.github.vasilkalchev.nodoff android.permission.PACKAGE_USAGE_STATS

Then in Safety Guard > Permission Shield, set Nod Off to Opened under both
"Auto Launch Permission" and "Relevance Start Permission" (use the TV UI, `appops set`
from adb does not stick). Open the app once; it enables its accessibility service.

## Open items

- TalkBack: the countdown is announced when it appears ("TV turns off in 2 minutes. Press
  any button to keep watching") and every settings row has a spoken description. Not yet
  tested with TalkBack on.
- Before publishing on GitHub and F-Droid:
  - Create a release key and point `keystore.properties` at it.

## License

MIT, see [LICENSE](LICENSE).
