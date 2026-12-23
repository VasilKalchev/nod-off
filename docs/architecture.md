# Architecture

Nod Off is one Android app with two parts in a single process: a settings screen and an
accessibility service. There is no server, database, background job library or third-party
dependency.

## Components

| Component | Responsibility |
| --- | --- |
| `IdleService` | Accessibility service. Tracks the last key press, runs the countdown, plays the sounds, puts the TV to sleep. Also draws the live preview for the settings screen. |
| `MainActivity` | Settings screen, live idle time, test button, and the setup checklist when something is missing. |
| `Config` | Reads and writes all settings, keeps Android's fallback timer in step, turns the service on and off. |
| `Popup` | Builds the countdown card at a given size, opacity and position. |
| `Scene` | A drawn landscape that stands in for the TV picture behind the preview. |
| `Ui` | Theme colours and small view helpers. |
| `GuardWhitelist` | Adds the app to the kill whitelist of TCL's memory manager (TGuard). |
| `DebugReceiver` | Lets adb set any turn-off time, for testing. |

## From a key press to standby

1. Android sends every remote key press to `IdleService.onKeyEvent`. The service restarts its
   idle clock and passes the key on.
2. It schedules one wake-up at turn-off time minus countdown length. Nothing polls before that.
3. At that moment it adds a full-screen overlay window with the countdown card and plays the
   first sound. The window takes no keys or touches.
4. The countdown updates every second. In the final seconds the card turns orange, the second
   sound plays and, if turned on, ticking and the fade to black start.
5. At zero the overlay turns black and the service calls `GLOBAL_ACTION_LOCK_SCREEN`, which
   puts the TV to sleep.
6. The overlay is removed 3 seconds after the screen goes off. If the TV ignores the request
   for 5 seconds, the picture comes back and the idle clock restarts.

A key press during the countdown removes it and is consumed, including its repeats and release,
so it does not also pause or leave the video. Volume, power and sleep keys pass through.

## The fallback timer

`Config` also writes `Settings.Secure.attentive_timeout`, a hidden Android setting that puts
the device to sleep after a time without user activity, even during playback. It is set to the
turn-off time plus the fallback delay (5 minutes by default), so it acts only if the service is
not running. Consumed key presses still count as user activity for Android.

## Staying alive on a TCL TV

- **After boot:** the service is `directBootAware` and the settings are in device-protected
  storage, so both are available before the user unlocks. TCL also has to allow the app to
  start by itself, which is the Safety Guard step in the [setup guide](../README.md#setup-guide).
- **While running:** TGuard kills background apps. On every start and every time the screen
  turns on, `GuardWhitelist` adds the app to TGuard's kill whitelist through `dumpsys`. It also
  adds other apps that have an accessibility service turned on. The list is lost on reboot.
- **After a crash:** Android does not restart an accessibility service it saw die. When the
  settings screen finds the service enabled but not running, it turns it off and on once. If
  that fails, it shows the setup checklist.

## Settings screen and service

Both run in the same process, so the screen talks to the service through the static field
`IdleService.instance`. Changes are saved at once and the service is told to restart its clock.
While an Appearance or Ending row has focus, the service shows the real card over `Scene`, so
the preview is the same code as the real countdown.

## Permissions

| Permission | Used for |
| --- | --- |
| `WRITE_SECURE_SETTINGS` | Turning on the service and writing `attentive_timeout` |
| `DUMP`, `PACKAGE_USAGE_STATS` | TGuard checks both before it changes its whitelist |

The app has no internet permission. The service asks for key events only, not for window
content.
