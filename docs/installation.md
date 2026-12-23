# Building from source

To install a ready APK on a TV, follow the [setup guide](../README.md#setup-guide) instead.

## Requirements

- JDK 17 or newer
- Android SDK with platform 36
- adb, to install the app on a TV with Android 11 or newer

Gradle itself comes from the wrapper.

## Steps

1. Clone the repository:

       git clone https://github.com/VasilKalchev/nod-off.git
       cd nod-off

2. Point the build at the Android SDK, with `ANDROID_HOME` or a `local.properties` file:

       echo "sdk.dir=$HOME/Android/Sdk" > local.properties

3. Build and check:

       ./gradlew assembleDebug lint

4. Install it on the TV:

       adb install -r app/build/outputs/apk/debug/nod-off-debug.apk

5. Continue from step 3 of the [setup guide](../README.md#3-grant-the-permissions).

You can also open the folder in Android Studio.

## Release builds

    ./gradlew assembleRelease

The APK is in `app/build/outputs/apk/release/`. It is unsigned, and cannot be installed, unless
a `keystore.properties` file in the project root names a key:

    storeFile=/path/to/release.jks
    storePassword=...
    keyAlias=...
    keyPassword=...

Android accepts an update only if it is signed with the same key as the installed app and its
`versionCode` in `app/build.gradle.kts` is not lower. Keep the key safe and backed up. To switch
to an APK with another key, for example from a release to your own debug build, uninstall the
app first and repeat the setup.

## Testing on the TV

There are no automated tests. GitHub Actions builds the app and runs lint.

Key presses sent with `adb shell input` work in the settings screen but do not reach the
service, so cancelling a countdown needs the real remote.

Show the setup checklist without breaking the setup. Use `fresh` for nothing done yet, or `tcl`
for only the Safety Guard step left. It lasts until you leave the app:

    adb shell am start --activity-single-top -n io.github.vasilkalchev.nodoff/.MainActivity --es setup_preview fresh

Watch a real turn-off without waiting, here after 10 seconds. Set your own time back afterwards.
Without the extra, the command only logs the current values under the tag `NodOff`:

    adb shell am broadcast -n io.github.vasilkalchev.nodoff/.DebugReceiver --el off_after_ms 10000

TalkBack has not been tested yet. The countdown is announced and every settings row has a spoken
description.

## Generated files

- Sounds: `python3 tools/make_chime.py app/src/main/res/raw`
- Launcher banner: `tools/make_banner.sh` (needs ImageMagick with librsvg and the Inter font)
- Icon: `app/src/main/res/drawable/icon_fg.xml` is drawn by hand from `tools/icon.svg`
