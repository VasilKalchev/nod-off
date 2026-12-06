# Nod Off

Android TV app for the TCL TV: turns the TV off after a chosen idle time (no remote
button pressed), even while a video plays, with a 2 minute on-screen countdown in the
top-right corner (a semi-transparent card; in the last 10 seconds the screen fades to black
before the TV turns off). The button press that cancels the countdown stops there: it does not also
pause or leave the video (volume and power keys still pass through).

How it works:
- Three timers, set in the app: turn-off time, countdown length (default 2 min) and the
  Android backup delay (default 5 min). They live in device-protected prefs; the backup is
  written to `Settings.Secure.attentive_timeout` as turn-off + backup, so Android's own
  inattentive sleep still turns the TV off if the app is not running.
- Sound row: Off, Chime, Marimba or Sleepy (a preview plays on change). Each set
  has a rising sound for when the countdown appears and a falling one for 10 s left (when
  the countdown also turns orange). All are synthesized by `tools/make_chime.py res/raw` and
  use the media stream, so they follow the TV volume.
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
  `adb shell am start --activity-single-top -n local.tvidle/.MainActivity --es setup_preview fresh` (or `tcl` for
  only the Safety Guard step left); it lasts until you leave the app.

Build: `./build.sh` (needs the Android SDK build-tools and platform 34, no Gradle).

Icon: a vector adaptive icon (`res/drawable/icon_fg.xml`, drawn from `tools/icon.svg`). The
launcher banner is rendered from `tools/banner.svg` by `tools/make_banner.sh`.

One-time setup on the TV:

    adb install -r idle-off.apk
    adb shell pm grant local.tvidle android.permission.WRITE_SECURE_SETTINGS
    adb shell pm grant local.tvidle android.permission.DUMP
    adb shell pm grant local.tvidle android.permission.PACKAGE_USAGE_STATS

Then in Safety Guard > Permission Shield, set Nod Off to Opened under both
"Auto Launch Permission" and "Relevance Start Permission" (use the TV UI, `appops set`
from adb does not stick). Open the app once; it enables its accessibility service.

## Open items

- TalkBack: the countdown is announced when it appears ("TV turns off in 2 minutes. Press
  any button to keep watching") and every settings row has a spoken description. Not yet
  tested with TalkBack on.
- Before publishing on GitHub and F-Droid:
  - Add a license (F-Droid takes only free software).
  - Pick a unique application ID: `local.tvidle` is a placeholder. Changing it means a
    fresh install, so the adb grants and Safety Guard steps are done again.
  - Sign releases with a release key instead of the debug keystore.
  - F-Droid builds the APK itself from source. Its build recipes normally run Gradle, so
    `build.sh` may need a Gradle equivalent or a custom recipe.
