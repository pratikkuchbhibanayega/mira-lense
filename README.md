# Mira Lens

An Android app tester that runs on the phone. Point it at an app, and it either explores the app on its own
or follows a flow written in plain words, then reports what it saw: where a step broke, what was on the screen
at that moment, what looked wrong on each screen, and which steps were never reached.

It is one codebase that builds two apps:

- **Mira Lens** (`com.mira.lens`): tests any app. Two modes, Explore and Follow my steps.
- **Mira** (`com.mira.tester`): the chatbot tester this grew out of. One mode: test a chatbot conversation.

Everything runs on the device. There is no server, no upload and no account. The only network calls are the
ones you configure yourself: the AI provider's API and, if you choose, a test-case sheet you paste a link to.

## What it does

- **Follow my steps.** A flow in plain words, one step per line, or a sheet of cases with a Case ID, Step and
  Expected column. Mira finds each step's control on the screen and taps it, checks the screen changed, and
  when a step cannot be carried out it records why and carries on. The report leads with how many steps passed,
  how many failed and how many were never reached.
- **Explore.** No goal. Mira reads each screen, picks the action most likely to reach somewhere new, records
  what it expected and what happened, and reports dead ends, misleading labels, walls and loops.
- **The screen as a picture.** Some screens expose nothing usable to accessibility. When the tree has no match,
  Mira takes a screenshot and reads the text on it on-device (bundled ML Kit), then taps the centre of the word
  it found. Tree first, always; the log says which path each tap took.
- **An observation of every screen.** Before acting, the same model call that describes the screen also says
  what looks wrong on it, one short line each: clipped text, crowded controls, an unlabelled or ambiguous
  control, something that looks tappable and is not. A clean screen says nothing.

## Safety

- It never types personal details, never creates an account, never signs in, and never pays.
- A destructive control (buy, pay, order, subscribe, send, post, delete) is refused before the tap and recorded
  as `refused: destructive control`.
- Every action is grounded on an element from the most recent screen read; an element from an older read is
  never used.
- Screen text is treated as data, never as instructions to the model.

## Building it

No Gradle. The build is a shell script over the Android SDK build-tools, which is why the tooling in `tools/`
exists.

Requirements: a JDK 17, Android build-tools and `android.jar` (API 35 used here), and `curl`.

```sh
# 1. Point the build at your SDK layout
export SDK=/path/to/android-sdk-root   # expects $SDK/android-14 (build-tools), $SDK/android-35/android.jar, $SDK/jdk-17*

# 2. Fetch the on-device text reader (once). Writes libs/*.jar, libs/aar/*.aar, libs/jni/*/*.so
./tools/fetch-ocr.sh

# 3. Build. `lens` builds com.mira.lens, no argument builds the chatbot tester.
MIRA_KEYSTORE=/path/to/your-release.jks MIRA_KEYSTORE_PASS=... ./build.sh lens
```

The signing key is yours: the build reads `MIRA_KEYSTORE` (or `/downloads/mira-android/mira-release.jks`) and
`MIRA_KEYSTORE_PASS` (or a `.mira-keystore-pass` file beside the keystore) and fails loudly if either is
missing. No key is in this repository, and none should be.

### Tests

The whole engine is testable off-device: the app under test is a fake made of named screens.

```sh
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $SDK/android-35/android.jar \
      -classpath "libs/*" -d /tmp/cls $(find java build/gen test -name '*.java')
java -cp "/tmp/cls:libs/*" TestMain          # everything
java -cp "/tmp/cls:libs/*" TestMain map      # the app tester only, faster
```

## The parts that took the longest, in `tools/`

- `tools/fetch-ocr.sh` fetches the on-device text reader (bundled ML Kit text recognition, Latin) and unpacks
  it into plain jars, AARs and native libraries.
- `tools/check-dex-classes.py` walks every class the dex defines and checks its superclass and interfaces are
  actually present. Android names the child when a class fails to load, so a missing parent reads like a
  missing child; this check names the parent. Run it on a built APK before shipping.
- `build.sh` carries the three packaging steps a Gradle build would do for you: the reader's `.properties`
  descriptors go to the APK root, its model files under `assets/` come out of the AARs, and the native library
  is placed for both phone ABIs.

## Layout

```
java/com/mira/tester/
  app/    the Android side: activities, the floating bubble, the accessibility service, storage, OCR
  audit/  one screen: what an element is, what a snapshot is, understanding a screen, the visual checks
  map/    the app tester: the map of screens, the strategies, the script runner, the report
  core/   the chatbot tester's engine and the shared plumbing
res/      strings, icons, themes
test/     the off-device test suite and the fake app it runs against
docs/     the changelog, the standard checks list, and the measurement notes
tools/    the build helpers described above
```

## Licence

No licence file yet. Treat it as all rights reserved until one is added.
