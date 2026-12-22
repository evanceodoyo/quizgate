# LockFeed

LockFeed is a personal Android app that puts a quiz in front of distracting apps. You pick the
apps to lock. Opening one shows 5 multiple-choice questions, and 4 correct answers open that app
for 15 minutes. Nothing leaves the phone: the manifest does not request `INTERNET`.

It is built from the QuizGate Android build spec, with the app renamed to LockFeed and the package
to `dev.lockfeed.app`.

## Build

Requirements: JDK 17 or later, and an Android SDK with platform 37 and build-tools 37.

```sh
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # if ANDROID_HOME isn't set
./gradlew testDebugUnitTest                            # unit, Room and Compose tests (Robolectric)
./gradlew assembleDebug                                # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease                              # app/build/outputs/apk/release/app-release.apk
```

## Install

```sh
adb install -r app/build/outputs/apk/release/app-release.apk
```

Installing with `adb install` on your own phone works without Google's developer verification.

### First run on Android 13 and later

Android restricts the accessibility setting for apps installed outside Google Play. If the
**LockFeed app gate** switch is greyed out:

1. Open **Settings > Apps > LockFeed** (the permission screen has an **Open App info** button).
2. Tap the three-dot menu and choose **Allow restricted settings**.
3. Go back to **Accessibility** and turn on **LockFeed app gate**.

On Android 17 and later, Advanced Protection blocks the accessibility service for apps that aren't
accessibility tools. Turn on **Use the fallback detector** on the permission screen instead and
grant usage access, display over other apps and notifications.

## Release signing

Release builds use R8 with code and resource shrinking. Without a keystore, `assembleRelease`
signs with the debug key so the APK still installs. To sign with your own key:

1. Create a keystore once and keep it safe. Losing it means you can't update the installed app.

   ```sh
   keytool -genkeypair -v -keystore lockfeed.jks -alias lockfeed \
     -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Create `keystore.properties` in the project root. It is listed in `.gitignore`, along with `*.jks`.

   ```properties
   storeFile=lockfeed.jks
   storePassword=...
   keyAlias=lockfeed
   keyPassword=...
   ```

3. Run `./gradlew assembleRelease`. Check the result:

   ```sh
   $ANDROID_HOME/build-tools/37.0.0/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
   ```

The release APK must stay under 8 MB. Check its size, and check that no `INTERNET` permission is
requested:

```sh
ls -l app/build/outputs/apk/release/app-release.apk
$ANDROID_HOME/build-tools/37.0.0/aapt2 dump permissions app/build/outputs/apk/release/app-release.apk
```

## How it works

| Part | Where |
| --- | --- |
| Foreground detection | `block/GateAccessibilityService` (primary, event-driven) and `block/UsagePollingService` (fallback, polls `UsageStatsManager` once a second in a `specialUse` foreground service). Both implement `ForegroundDetector`; only one runs at a time |
| Decision | `block/BlockPolicy`, a pure function returning `Allow`, `AllowUntil` or `Gate`. `block/BlockController` keeps locks and unlocks in memory from Room flows and launches the gate |
| Gate | `gate/GateActivity`, a `singleInstance` activity in its own task, excluded from Recents. Back or Home goes to the home screen, never to the locked app |
| Quiz rules | `quiz/QuizEngine` and `quiz/QuestionPicker`: plain Kotlin, with the random source and clock passed in |
| Sessions | `quiz/QuizRepository`: the whole quiz, option order included, is saved before the first question, so leaving can't buy easier questions |
| Firm rules | `data/RulesRepository`: stricter changes, app picks and category switches apply at once; turning protection off, easier quiz settings and deck imports are saved with a quiz session and applied on a pass |
| Data | Room (`data/AppDatabase`, schema exported to `app/schemas/`) and DataStore (`data/SettingsStore`) |
| Decks | `data/DeckLoader` loads `app/src/main/assets/questions/*.json` by `deckVersion`; `data/DeckImporter` validates and imports user decks |

Unlocks and cooldowns are timed with `SystemClock.elapsedRealtime()` plus the boot count, so moving
the phone's clock doesn't extend them and a reboot ends them all.

## Checks on a real phone

These need a phone with Android 13 or later and can't be run from the unit tests:

- [ ] Opening a locked app shows the gate in under half a second, from the launcher, Recents and a notification
- [ ] Back and Home from the gate never reveal the locked app
- [ ] 4 of 5 correct unlocks that app only; 3 of 5 starts the cooldown
- [ ] The gate returns when the unlock ends with the app in front
- [ ] Leaving a quiz and opening another locked app resumes the same question
- [ ] Moving the phone's clock back does not extend an unlock
- [ ] A reboot ends unlocks, and protection resumes without opening LockFeed
- [ ] Adding and removing locks, and switching categories on or off, apply at once with no quiz
- [ ] The emergency unlock works once, then is unavailable until the next day
- [ ] Incoming calls can be answered while the gate is showing
- [ ] The fallback detector gates a locked app with the accessibility service off
- [ ] A valid deck imports, and a deck with a broken question is rejected with a clear message
- [ ] The release APK is under 8 MB and its manifest has no `INTERNET` permission
