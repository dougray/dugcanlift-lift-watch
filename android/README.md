# Wear OS application

Two Gradle modules, root project `LiftWear`:

- `:liftkit` — plain Kotlin, no Android/Wear dependency. Standalone food
  logging domain: `WatchFoodLibrary`, `StandaloneFoodLog`, `StandaloneExport`
  (the QR export encoder), and the models they share; plus
  `com.dugcanlift.liftkit.link`, the LIFT Link protocol (framing, payload
  codec, pairing code, state machine) shared byte-for-byte with LIFT Android.
  No simulator or emulator is needed to build or test this module.
- `:wear` — the Wear OS app (Compose for Wear OS): home, food search,
  rotary amount entry, meal selection, the QR export screen
  (`QrBitmap`, `ExportScreen`), and the phone link
  (`PhoneLinkPeripheral`, `PhoneLinkScreen`). Depends on `:liftkit`.

## Build and test

Prefix every Gradle invocation with a `JAVA_HOME` for JDK 21 (CI uses Temurin 21). With Android
Studio, its bundled JDK works; on a Mac with only command-line tools, a Homebrew `openjdk@21` does,
and the SDK is wherever `android/local.properties` says (`/opt/homebrew/share/android-commandlinetools`
for that setup):

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :liftkit:test
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew :wear:testDebugUnitTest
```

Run Gradle in the foreground; do not background it.

## Emulator

Wear UI that needs a device (as opposed to `:wear`'s unit tests, which run on
the JVM like `:liftkit`'s) runs on the `Wear_Round` AVD, created from the
`system-images;android-34;android-wear;arm64-v8a` image:

```bash
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --install \
  "system-images;android-34;android-wear;arm64-v8a" "platforms;android-34"
$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager create avd \
  -n Wear_Round -k "system-images;android-34;android-wear;arm64-v8a" \
  -d "wearos_large_round" --force
```

## Phone sync: LIFT Link, not the Data Layer

LIFT Android carries no Google Play Services by policy, and the Wearable Data
Layer needs Play Services on both the watch and the phone — so there is no Data
Layer transport here and there never will be. **LIFT Link** is a direct
Bluetooth LE channel instead: the watch is the GATT peripheral, the phone is the
central, both characteristics are encrypted so an unbonded read is impossible,
and a six-digit confirmation code computed independently on both ends says you
paired the watch you meant to. The protocol is `docs/LINK-PROTOCOL.md`; the
framing, codec and state machine are pure Kotlin in `:liftkit`'s
`com.dugcanlift.liftkit.link`, byte-identical to the copy in the phone repo and
pinned by a shared wire fixture.

**Still no `INTERNET` permission and still no Play Services** — that constraint
is the whole reason this exists rather than the Data Layer, and
`PhoneLinkManifestTest` fails if either ever comes back.

**The watch is standalone-first, unchanged.** It logs food with no phone present
and exports the log as a QR code the LIFT PWA scans, the same path watchOS uses
(`android/liftkit/StandaloneExport.kt`, `docs/ARCHITECTURE.md`). The radio only
runs while the app is open and a phone is paired or being paired; with LIFT
closed the watch advertises nothing.

## The guided session

The watch runs the day's workout, not only the day's food.

A plan pushed over LIFT Link is stored (`SessionStore`, so it survives the
process being killed — the radio is off unless LIFT is open, and there is no
`transferUserInfo` queue behind this link to re-deliver anything) and offered on
the home screen as today's workout. Training it shows the exercise, the set
position, the prescription in the biggest digits on the screen, last time's
actual where the phone sent it, and a heart rate once a sample has landed.
Logging a set pre-fills from the prescription field by field, rest starts itself
from the seconds that set prescribed and buzzes at zero, and the next exercise
follows on. A workout with no plan is the same screens with nothing guiding them.

**Every rule is in `:liftkit`, with no Android in it and a JVM test on it** —
`GuidedSession` (position, the next exercise, and which side comes next),
`RestTimer`, `SetEntrySeed` (the pre-fill), `SessionSnapshot`, `SessionOutbox`,
and the prescription formatting. `:wear` lays them out and owns the radio.

- **Per side.** An each-side exercise is twice the sets, so "3 x 8 each side"
  reads `3/6`, and the side it is asking for shares that line: `3/6 · L`,
  `30 x 8 · R`. Which side comes next is LIFT Android's own rule, ported from
  `PerSideLogging` function for function rather than read a second way. The
  L/R control shows only on an exercise that says something about sides.
- **Set types** (LIFT Link version 3). A coach's superset or circuit is headed
  "Superset A · A1" over each member and trained round by round — logging a set moves to the
  round's next exercise with no rest, and the round's last set starts the rest. A drop set reads
  "Drop" under the prescription and starts no rest before it; a rest-pause set reads "Rest-pause"
  after a 15-second one. The words are LIFT Android's (`SetTypeLabels`); the order and the rests are
  LIFT iPhone's `SessionRest` (`GuidedSession.RestAfter`). An exercise's first set is never either.
- **Blank stays blank, further than watchOS can take it.** A prescription of reps
  with no weight shows no weight; the Log set screen's weight field has a real
  dash state; and a set logged there travels with no `weightKg` at all rather
  than a zero the phone would store as a lift of nothing. watchOS's `DraftSet`
  cannot express that — its weight is a plain `Double`.
- **A send is not a receipt.** `SESSION_FINISHED` is written to an on-disk outbox
  before the radio sees it and offered again on every launch and reconnect until
  an `ACK` names it. `SET_LOGGED` streams when there is a link and is dropped
  silently when there is not, which is what the protocol says it is for.
- **Heart rate is Health Services, which is not Play Services.**
  `androidx.health:health-services-client` is an AndroidX artifact binding to the
  watch's own Health Services system package; its dependency tree was resolved
  and read before it was added, and `PhoneLinkManifestTest` now asserts that
  neither the manifest nor the build file has ever named a Play Services
  coordinate. `HeartRateRecorder` uses the library's own `suspend` extensions
  rather than the `ListenableFuture` ones, so Guava is not on this module's
  compile classpath. The permission is `BODY_SENSORS` up to Wear OS 5.1 and
  `android.permission.health.READ_HEART_RATE` from Wear OS 6 (API 36), which
  replaced it for an app targeting 36 or higher; the manifest declares each for
  its versions and `HeartRateRecorder.heartRatePermission` asks for the one the
  watch uses. A refusal costs the bpm line and nothing else: sets are logged
  either way.
- **Heart rate per set: the highest bpm around each set, shown and never graded.**
  The rule is `HeartRatePerSet`, one pure function checked against a fixture
  worked by hand (`fixtures/heart-rate-per-set.json`, shared with LIFT for
  Apple Watch, never regenerated): a window from the previous tick (at most five
  minutes back) to 20 s after the set's own tick or the next tick, whichever is
  sooner. `SetHeartRates` keeps the last six minutes of readings **in memory
  only**, settles a set's figure once a reading from after its window arrives
  (or at Finish), and puts it on the `DraftSet`; the samples are never stored.
  The set list on Log set reads "max 142 bpm" in muted text and Summary reads
  "Heart rate: average 118 · max 156 bpm", each only when there is one. Both
  travel home on LIFT Link version 4, which a version-3 phone receives without.
- **Effort as RIR, the watch's own setting.** "Show effort as RIR" on the home
  screen (off by default, with the spec's footer under it) is stored on the
  watch (`SessionStore.effort`); LIFT Link carries no setting, so the phone's
  toggle does not reach here and the protocol is unchanged. Every place the
  watch prints effort goes through `Effort`, a port of dugcanlift-kit-android's
  checked against the kit's `fixtures/effort-cases.json` (copied with its
  `.sha256`, never edited): the caption reads "RIR 2" for RPE 8, a set reads
  "135 x 5 RIR 2.5", and the Log set stepper is labeled RIR and reads 4 to 0.
  **It still holds and logs RPE 6 to 10** (`EffortStepper`): plus raises the
  number on screen, so under RIR plus is half a point less RPE, and minus past
  the smallest number shown is the dash. Nothing stored or sent changes.

- **The complication data source is AndroidX, and its tree was read first.**
  `androidx.wear.watchface:watchface-complications-data-source:1.3.0` (the
  `-ktx` artifact is not used) is how the LIFT Face reaches a watch face. Its
  dependency tree was resolved and read before it was added: every node new to
  the release runtime classpath is `androidx.*`; `kotlin-stdlib`,
  `kotlinx-coroutines` and `jspecify` were already there. It adds no permission,
  service or provider to the merged manifest, only two optional `uses-library`
  lines (`com.google.android.wearable`, `wear-sdk`), and about 25 AndroidX
  libraries to the APK (the preference library brings appcompat and fragment).

**Known gaps**, deliberately: nothing holds the link through a screen-off session
(that wants a `connectedDevice` foreground service, which is its own change with
its own battery measurement), and Guava rides in behind Health Services with
`isMinifyEnabled = false` on release, which costs about 5 MB of APK — enabling R8
for release is worth doing on its own, with a device test.

## The shopping list

LIFT Link version 6 brings the phone's shopping list to the wrist: Home's **Shopping** chip opens it,
an aisle heading over each section and one line per item with its amounts (and the phone's note)
under the name. The phone builds the list, always grouped by aisle, and the watch never carries the
aisle table, never adds, renames or removes a line, and never changes the plan: it shows and ticks.

The list is kept on the watch (`ShoppingStore`, the wire's own bytes in SharedPreferences), so it is
there with no phone in range. A tick shows at once; it goes to the phone at once when there is a
link, or on the next settle, and the phone applies it as the person's own unless its own change to
that line is newer, then pushes the list again, which is what corrects a stale tick on the watch.
The rules are `:liftkit`'s `WatchShoppingList`, JVM tested. With no list yet the screen says "Open
LIFT on your phone to load the list."; an empty one says the phone's own "Nothing planned for the
next week, so there is nothing to buy yet." No new permission, and nothing leaves the watch but the
tick, to the paired phone.

## LIFT Face

LIFT Today is a complication any watch face can show, and `:face` is a watch face built around it.
What it says: the day (calories against the goal, protein, carbs and fat, steps) or, while a
session runs, the workout (the set, its prescription, the rest). No network, nothing leaves the watch.

- **The rules** are plain Kotlin in `:liftkit`'s `face` package, JVM tested: `DayLedger` (seven local
  days of logged macros, kept apart from the food log so exporting, clearing or removing a food never
  moves it), `FaceGoals` (defaults the face ignores until the Goals screen is saved once),
  `StepsState`, `FaceWords` and `FaceLines` (every word on the face, English and Spanish).
- **The data source** is `LiftTodayComplicationService` in `:wear`: LONG_TEXT, SHORT_TEXT and
  RANGED_VALUE, push-only (the app calls `ComplicationRefresher` when a food, a goal, a set, a rest or
  a step count changes), with timeline entries at the next local midnight and at a rest's end so the
  face never freezes on yesterday or on `00:00`. A tap opens Log food (day) or the workout (while one
  runs) through `FaceRouting`.
- **Steps** come from Health Services (`StepsFeed`, `StepsListenerService`), only after the lifter
  taps "Allow steps" on the Goals screen (`ACTIVITY_RECOGNITION`). The complication never asks. The
  count is kept on the watch and shown only for today.
- **The face** is `android/face`: Watch Face Format version 1, no code (`android:hasCode="false"`),
  `minSdk = 33`, package `com.dugcanlift.liftwear.face`. **It is built in `ci.yml` only.** It is not in
  `release.yml`, is never signed, has no store listing and no download (`FaceResourceTest` fails if
  `release.yml` names it). The data source ships inside the Wear app, so any other face can use it.
  Testing the face on an emulator is in `docs/DEVICE-TESTING.md`.
- **Version 1 cannot tint the arc over goal**, so there is no red: the arc fills and holds, and the
  text reads `1,805 / 1,748 kcal`.

## Cutting a Wear OS release

The release build is signed with the LIFT product-family key, the same one
LIFT Android 1.3 carries — different `applicationId`, so the two never
collide on a device. Gradle reads it from `android/keystore.properties`,
which is gitignored and absent from a fresh clone; without it the release
variant still builds, just unsigned.

```
storeFile=/Users/<you>/keystores/dugcanlift-release.jks
storePassword=...
keyAlias=dugcanlift
keyPassword=...
```

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"  # or /opt/homebrew/opt/openjdk@21
./gradlew :wear:test :wear:assembleRelease
apksigner verify --print-certs wear/build/outputs/apk/release/wear-release.apk
```

The signer's SHA-256 must match the one LIFT Android reports. A release is
published by `.github/workflows/release.yml`, not by hand: a `wear-v<versionName>`
tag builds, signs and checks the certificate once Doug approves the `release`
environment, then publishes `lift-wear.apk` and `SHA256SUMS` to a GitHub
Release. dugcanlift.com/lift/wear-install/ links
`releases/latest/download/lift-wear.apk`, so nothing is copied into
`dugcanlift-site`.
