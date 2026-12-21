# Open defects and parked questions

State when this was written: **Lens 1.1.78 (versionCode 84)**, the last shipped build. Lens is parked by
Pratik ("MiraLense is good for now... will work on Phase 3 later"). No new builds until he asks.

## 1. Sheet row 14 "ensure Home" is still red, and 1.1.78 did not clear it

Read off the sheet on 21 Dec: the "Merged run" tab now holds three run columns - 20 Dec 9:16 PM (1 failed),
20 Dec 9:40 PM (1 failed) and 21 Dec 12:10 AM (2 failed). **Row 14, Step "ensure Home", no Expected cell, is
red in all three.**

That matters because 1.1.78 shipped the change that makes an ensure step unfailable: it passes whether the tab
is already selected, whether the tap changes nothing, whether the tab is missing, or after two tries. A row
with no Expected cell has only its step to fail on. So either the ensure rule did not reach this row, or the
row is not being run as an ensure at all.

Not yet known: whether the 12:10 AM run was on 1.1.78. The sheet column records the label and the run id, not
the build; the build stamp is in the run's own log line ("run: this build is ..."). He installs a build when he
chooses to.

Two things it can still be, and the log lines settle which:

1. **The row is read as a different step.** The sheet's Step cell is "ensure Home", so the ensure rules should
   apply. If the imported CSV in the app was an older copy of the sheet, the row that ran may not have been
   this one.
2. **The ensure is judged and fails.** Then the 1.1.78 rule is not doing what it says, which is a code defect
   in the ensure path, and the run's log would carry the ensure's own line for that step.

Waiting on: the log lines from a run that mention "home". Nothing else can be concluded without them.

## 1b. The second red row at 12:10 AM: the greeting has no night variant

Row 17 of the same tab is a check, not a step: Step empty, Expected
`good morning {name}|good afternoon {name}|good evening {name}`. It passed at 9:16 PM and 9:40 PM and failed at
12:10 AM.

The likeliest cause is in the sheet, not the app: at midnight the Home feed's greeting is not one of the three
written alternatives, so the check is right to fail. Adding a night variant to that cell would settle it. This
is a hypothesis - the screen's words at that moment are in the run's log, not in the column.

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
