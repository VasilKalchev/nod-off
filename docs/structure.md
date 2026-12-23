# Project structure

```
.
├── .github/workflows/build.yml     Build and lint on every push and pull request
├── app/
│   ├── build.gradle.kts            App ID, version, SDK levels, signing, lint
│   └── src/main/
│       ├── AndroidManifest.xml     Activity, service, receiver, permissions
│       ├── java/io/github/vasilkalchev/nodoff/
│       │   ├── IdleService.java    Idle clock, countdown, sleep, preview
│       │   ├── MainActivity.java   Settings screen and setup checklist
│       │   ├── Config.java         Settings and the fallback timer
│       │   ├── Popup.java          Countdown card
│       │   ├── Scene.java          Stand-in picture for the preview
│       │   ├── Ui.java             Theme colours, view helpers
│       │   ├── GuardWhitelist.java TCL kill whitelist
│       │   └── DebugReceiver.java  Test hook for adb
│       └── res/
│           ├── drawable*/          Icon, checklist marks, launcher banner
│           ├── mipmap-anydpi-v26/  Adaptive launcher icon
│           ├── raw/                Sounds
│           ├── values/             App name, service description, icon colour
│           └── xml/                Accessibility service configuration
├── docs/                           Documentation and screenshots
├── fastlane/metadata/android/      Store texts and images, read by F-Droid
├── gradle/wrapper/                 Gradle wrapper
├── tools/
│   ├── make_chime.py               Generates the sounds in res/raw
│   ├── make_banner.sh              Renders banner.svg into the launcher banner
│   ├── banner.svg                  Source of the launcher banner
│   └── icon.svg                    Source drawing of the icon
├── build.gradle.kts                Android Gradle plugin version
├── settings.gradle.kts             Repositories and modules
└── gradle.properties               Gradle options
```

## Where things go

- **Settings:** add the key, default and accessors in `Config`, then a `Row` in `MainActivity`.
  Nothing else reads the preferences directly.
- **Look of the countdown:** `Popup`. When it appears and what it does: `IdleService`.
- **Layouts:** screens are built in code. There are no layout XML files.
- **Sounds and the banner:** change `tools/` and generate them again. Do not edit the output.
- **Release notes for stores:** add `changelogs/<versionCode>.txt` under `fastlane/` for every
  release, at most 500 characters.
- **Keys and machine paths:** `keystore.properties`, `*.jks` and `local.properties` are ignored
  by git and must stay out of it.
