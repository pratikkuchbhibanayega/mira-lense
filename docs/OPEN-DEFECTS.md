# Open defects and parked questions

State when this was written: **Lens 1.1.78 (versionCode 84)**, the last shipped build. Lens is parked by
Pratik ("MiraLense is good for now... will work on Phase 3 later"). No new builds until he asks.

## 1. Sheet row 14 "ensure Home" was still red on 1.1.78

The merged-sheet run on 20 Dec wrote two columns (9:16 PM and later), and both mark **row 14, "ensure Home"**,
as a failure. 1.1.78 made an ensure step unfailable - it passes whether the tab is already selected, whether
the tap changes nothing, whether the tab is missing, or after two tries - so a red row there is not the ensure
step's own failure any more.

Two things it can still be, and the log lines settle which:

1. **The row's Expected cell failed.** A sheet row is red if either its step or its check failed, so an
   Expected cell that does not hold on the Home feed marks the row red even though the ensure passed. That is a
   real finding about the app, not a defect in Mira.
2. **The ensure was not the step that ran.** If the row's Step cell reads something else (a plain "tap Home",
   or "ensure the Home tab" with a different wording), the ensure rules never applied to it.

Waiting on: the log lines from that run that mention "home". Nothing else can be concluded without them.

## 2. "Run cases" mode does not write back to the sheet

The sheet log is wired to the sheet-as-one-flow path, which is what the merged sheet uses ("from the imported
sheet"). The separate "Run cases" mode runs each case on its own from the app's root and does not post. Wiring
it needs a per-case mapping rather than a per-row one.

## 3. Checks are judged on the screen's words, not on control names

"expect Sleep" can still be satisfied by a screen that only says "Sleep Sounds", because a check reads the
screen's text. Taps and ensure steps are one-way strict (a shorter label never matches). Closing this for checks
would change how every check in his sheet behaves, and he has been asked twice and has not answered. Do not
change it without his word.

## 4. The onboarding block only works from a fresh install

The first case of the merged sheet walks onboarding. A run started from an already logged-in app legitimately
fails it. Worth remembering before treating an onboarding failure as a defect.

## Building and testing

- Build: `SDK=<sdk> ./build.sh lens` (version lives at the top of `build.sh`).
- The JVM harness: compile `java build/gen test` with the Android jar on the bootclasspath, then run the suites
  through a small runner. Suites used for every build: the scripted-strategy set, the report set, and the
  map/explore set.
- Ship checks on every APK: every class in the dex has its parent present, apksigner verifies, the zip is
  intact, the OCR assets (21), properties (19) and ABIs (2) are all there, and the build stamp string is in the
  dex.
