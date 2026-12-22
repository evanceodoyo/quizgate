# QuizGate

QuizGate is a personal Android app that puts a quiz in front of distracting apps. You pick the
apps to lock. Opening one shows 5 multiple-choice questions, and 4 correct answers open that app
for 15 minutes. It works fully offline. With a GitHub repo set (see below), it also downloads new
question decks and checks for new releases; nothing about the user is sent.

It is built from the QuizGate Android build spec, with the app renamed to QuizGate and the package
to `dev.quizgate.app`.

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
**QuizGate app gate** switch is greyed out:

1. Open **Settings > Apps > QuizGate** (the permission screen has an **Open App info** button).
2. Tap the three-dot menu and choose **Allow restricted settings**.
3. Go back to **Accessibility** and turn on **QuizGate app gate**.

On Android 17 and later, Advanced Protection blocks the accessibility service for apps that aren't
accessibility tools. Turn on **Use the fallback detector** on the permission screen instead and
grant usage access, display over other apps and notifications.

## Release signing

Release builds use R8 with code and resource shrinking. Without a keystore, `assembleRelease`
signs with the debug key so the APK still installs. To sign with your own key:

1. Create a keystore once and keep it safe. Losing it means you can't update the installed app.

   ```sh
   keytool -genkeypair -v -keystore quizgate.jks -alias quizgate \
     -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Create `keystore.properties` in the project root. It is listed in `.gitignore`, along with `*.jks`.

   ```properties
   storeFile=quizgate.jks
   storePassword=...
   keyAlias=quizgate
   keyPassword=...
   ```

3. Run `./gradlew assembleRelease`. Check the result:

   ```sh
   $ANDROID_HOME/build-tools/37.0.0/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
   ```

The release APK must stay under 8 MB. Check its size and its permissions (`INTERNET` is only for
the deck feed):

```sh
ls -l app/build/outputs/apk/release/app-release.apk
$ANDROID_HOME/build-tools/37.0.0/aapt2 dump permissions app/build/outputs/apk/release/app-release.apk
```

## Question updates without a new APK

Phones download newer decks from this repo's `main` branch, about once a day when online, if
"Download new questions" is on in Settings (it is by default).

1. Set the repo once in `gradle.properties`: `quizgate.feedRepo=owner/repo`, then build and install.
   Left blank, the app is built without updates and the setting is hidden.
2. To publish questions: edit or add a deck in `app/src/main/assets/questions/`, raise its
   `deckVersion`, run `python3 scripts/build_feed.py`, commit and push. A test fails if you forget
   the script.

Only decks with a higher version than the phone's are downloaded. Each is checked against the
SHA-256 in `feed/manifest.json` and validated like an import; question ids keep answer history.
Imported decks are never replaced. A new deck id adds a new category.

For app updates, publish a GitHub Release tagged with the new `versionName` (e.g. `v1.1.0`) and the
APK attached; Home shows "QuizGate 1.1.0 is available" linking to it. Raise `versionCode` too, and
sign with the same key, so it installs over the old one.

## How it works

| Part | Where |
| --- | --- |
| Foreground detection | `block/GateAccessibilityService` (primary, event-driven) and `block/UsagePollingService` (fallback, polls `UsageStatsManager` once a second in a `specialUse` foreground service). Both implement `ForegroundDetector`; only one runs at a time |
| Decision | `block/BlockPolicy`, a pure function returning `Allow`, `AllowUntil` or `Gate`. `block/BlockController` keeps locks and unlocks in memory from Room flows and launches the gate |
| Gate | `gate/GateActivity`, a `singleInstance` activity in its own task, excluded from Recents. Back or Home goes to the home screen, never to the locked app |
| Quiz rules | `quiz/QuizEngine` and `quiz/QuestionPicker`: plain Kotlin, with the random source and clock passed in |
| Sessions | `quiz/QuizRepository`: the whole quiz, option order included, is saved before the first question, so leaving can't buy easier questions. A quiz ends as soon as its result is certain. Practice quizzes (`QuizPurpose.Practice`) grant nothing, start no cooldown and are never resumed by the gate |
| Block log | `gate_events` records each time a locked app is blocked and each time the user leaves the gate without unlocking; Home shows today's counts. Kept for 90 days |
| Firm rules | `data/RulesRepository`: stricter changes, app picks and category switches apply at once; turning protection off, easier quiz settings and deck imports are saved with a quiz session and applied on a pass |
| Data | Room (`data/AppDatabase`, schema exported to `app/schemas/`) and DataStore (`data/SettingsStore`) |
| Deck feed | `feed/FeedSync` (manifest, checksum, validation, release check) run daily by `feed/FeedWorker` (WorkManager, needs a connection) |
| Decks | `data/DeckLoader` loads `app/src/main/assets/questions/*.json` by `deckVersion`; `data/DeckImporter` validates and imports user decks |

Unlocks and cooldowns are timed with `SystemClock.elapsedRealtime()` plus the boot count, so moving
the phone's clock doesn't extend them and a reboot ends them all.

## Checks on a real phone

These need a phone with Android 13 or later and can't be run from the unit tests:

- [ ] Opening a locked app shows the gate in under half a second, from the launcher, Recents and a notification
- [ ] Back and Home from the gate never reveal the locked app
- [ ] 4 right unlocks that app only, even before question 5; a second wrong answer ends the quiz and starts the cooldown
- [ ] "Not now" on the gate goes home and shows up as a walk-away on Home
- [ ] The gate returns when the unlock ends with the app in front
- [ ] Leaving a quiz and opening another locked app resumes the same question
- [ ] Moving the phone's clock back does not extend an unlock
- [ ] A reboot ends unlocks, and protection resumes without opening QuizGate
- [ ] Adding and removing locks, and switching categories on or off, apply at once with no quiz
- [ ] The emergency unlock works once, then is unavailable until the next day
- [ ] Incoming calls can be answered while the gate is showing
- [ ] The fallback detector gates a locked app with the accessibility service off
- [ ] A valid deck imports, and a deck with a broken question is rejected with a clear message
- [ ] The release APK is under 8 MB
- [ ] With a feed repo set, raising a deck's version and pushing reaches the phone after "Check now"
