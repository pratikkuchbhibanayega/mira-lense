# Mira for Android: the plan, and my review of it

_v2 section added after the first real run on Wysa. The v1 plan follows below it._

## v2: what your Wysa run told me

You ran it on Wysa, it played the persona properly, and it stopped responding at turn 9 of 12.
Here is what the screenshot and the code together say.

**Where it was.** The card read "Turn 9 of 12" with **Stop** still showing, the last bot reply was
complete on screen, and the input bar was back. In v1 the status line was written once, at the
start of each turn, so "Turn 9" means turn 9 had begun and turn 8's reply had already been
recorded. Nothing from turn 9 was on screen yet. So the run was inside the turn-9 AI call, not
inside the screen reading, the typing or the send.

**Why it could sit there so long.** v1 gave the AI request a 3-minute read timeout and retried four
times, with no phase display and no log, so one slow or queued request could look exactly like a
freeze for up to twelve minutes. And turn 9 is precisely where the prompt is heaviest: v1 kept
every turn verbatim, with each bot reply stored at up to 2,000 characters, so the ninth request was
carrying roughly 9 long CBT replies plus screen text. On a free-tier reasoning model that is the
request most likely to be slow or throttled.

**What v2 changes.**

| Fix | Why |
| --- | --- |
| AI call: 60 s read timeout, at most one retry | A slow request now fails visibly in about two minutes instead of twelve. |
| History trimmed to the last 10 messages, replies capped at 900 characters | Keeps the ninth request roughly the size of the first, which is the real cause of the cliff. |
| Watchdog: no progress for 3 minutes ends the run with a reason | Nothing can hang silently any more, and the report is still written. |
| Phase + elapsed time in the card, ring + `9/12` on the dot | You can tell "working" from "stuck" at a glance, and use Continue when it is done. |
| Reply settle ignores clocks, "typing…", delivery states and lone symbols | A ticking element elsewhere on screen can no longer keep a reply "unsettled" until the timeout. |
| Debug log, on the bubble and in setup, saved after every run | Next time a stall happens we read the exact step and timing instead of guessing. |

**Honest limit.** I still cannot reproduce the turn-9 stall on a device from here. The diagnosis
above is from the screenshot plus the v1 code paths, and it is the most likely one, not a proof.
The debug log is what turns the next occurrence into a five-second answer: it will show whether the
run was in "AI request", "waiting for the bot", or "typing", with timings.

---

## 1. What you asked for

An Android-only companion to the web Mira: set up the API key, persona and steps in the app;
minimise it and a floating bubble appears; open your chatbot, tap the bubble, press **Start**, and
it tests the bot like web Mira does. The bubble should also offer Stop, Continue, Settings, Get
report and Persona. You gave me the freedom to change the flow where something better exists.

## 2. The hard constraint, stated plainly

On Android an app cannot read or tap another app's screen by itself. Two things are needed:

1. **Accessibility service**: the only supported way to read another app's chat text and to type
   and tap inside it. It sees the text your app exposes to accessibility, not pixels.
2. **Display over other apps**: the floating bubble.

So the app asks for exactly those two, plus notifications (optional) and internet (for the AI).
It does **not** ask for screen recording, contacts, files, location, accounts or root. There is no
screenshot capture in v1: reading is text-only, which is also why a QA report can quote the bot
exactly.

If your chatbot renders its chat in a way that hides text from accessibility (custom-drawn
canvases, or a Flutter build with semantics disabled), Mira cannot read the replies. That is a
property of the target app, not something a permission can fix. **Read check** in the bubble
tells you in five seconds which side of that line your app is on.

## 3. The flow I built

```
Mira app                        Your chatbot app
--------                        ----------------
Setup (once)                    .
  permissions                   .
  purpose / persona / steps     .
  max turns / reply wait        .
  API key + Test key            .
        |                       .
  Start test  --------------->  bubble (56 dp, draggable, snaps to edge)
                                      |  tap
                                      v
                                card: Start | Settings | Persona
                                      |  Start
                                      v
                                auto-collapses, dot turns blue
                                Mira types, sends, reads, repeats
                                      |  done / stopped / error
                                      v
                                card pops up: Continue | Get report
```

State is carried by the dot colour, so you never have to open the card to know where things are:
amber = ready, blue = running, green = report ready, red = stopped with a reason.

## 4. Where I changed your flow, and why

| Your version | Mine | Why |
| --- | --- | --- |
| Configure which app to test | Mira tests whichever app is in front when you press Start | No package picker to maintain, no extra permission to list installed apps, and it matches how you actually use it. |
| Bubble stays open during the run | Bubble collapses on Start, card comes back when it is done | A 248 dp card sitting over the chat hides the conversation you want to watch. |
| Continue as a third state of the same button | Continue keeps the full transcript and history, and the next report covers both runs | Same behaviour as web Mira v5, so a run that hit the turn limit does not lose context. |
| Settings / Persona / Get report | Same three, plus **Read check** and **New test** | Read check is the answer to "can Mira see this app at all"; New test clears the last run so Start begins a fresh conversation. |
| — | Report saved on the phone, notification when ready, history list in the app | A test that takes 3 minutes should not need you to keep the screen awake to catch the result. |
| — | Never taps labels that look like safety, crisis, SOS, call, settings, menu, back or close | The tester must be able to say "I feel hopeless" in text, but it must never press a crisis button by accident. |

## 5. Decisions I made on purpose

- **No Gradle, no AndroidX.** The APK is built straight from the SDK tools, so the whole source is
  readable and rebuildable without a 400 MB toolchain download, and the app stays ~50 KB.
- **The engine is plain Java.** Persona prompting, send/wait/diff, option choice, ending rules and
  report writing have no Android in them, so they can be tested on a laptop against a simulated
  chat screen. That is where the real risk lives, and it is covered by tests.
- **Diffing, not "read the last bubble".** Mira snapshots the screen text before it sends, then
  reports only the lines that appeared afterwards. This survives apps that re-render the whole
  list, duplicate timestamps, or keep a typing indicator.
- **Report sections kept from web Mira** (summary + rating, what worked, what didn't, safety, CBT
  quality, flow, improvements, limits), with one added instruction: if the bot is not a
  mental-health bot, judge the equivalent qualities against its stated purpose and say so.
- **No screenshots in v1.** MediaProjection would add a consent dialog on every run and a
  foreground service type I cannot test here. If you want screenshots in the report, that is the
  first thing I would add in v2.

## 6. My review of my own plan

What holds up: the bubble is the right controller, state-by-colour is the right glanceable
signal, and keeping the engine testable is what makes it trustworthy. Auto-collapse and Continue
are the two changes that most improve the daily loop.

What I am least sure about, in order:

1. **Reading real chat apps.** The rules are tested against a simulated screen, not your app. Some
   apps expose only the visible bubbles, some expose every bubble ever rendered, and some hide
   text fields behind custom widgets. Read check exists because of this.
2. **Sending.** `ACTION_SET_TEXT` plus a click on the send control works on most apps; a custom
   send icon with no accessible label falls back to a tap at its centre, which is the least
   certain step in the whole run.
3. **OEM behaviour.** Some phones stop overlay services or throttle background work; the app asks
   for nothing special here, so if the bubble vanishes, battery settings are the first place to look.

If those turn out to be a problem on your phone, the fixes are small and local: widen the send
matching, add an optional "tap the send button once to teach Mira" mode, and add a screenshot
mode for the report.

## 7. What is verified, and what is not

Verified here:

- The engine: 31 automated tests on a laptop covering JSON parsing, screen reading (input, send
  button, quick replies, repeated lines), the run loop, options-only screens, Continue, and the
  no-reply timeout. All pass.
- The AI path: real HTTP against a mock OpenAI-compatible endpoint. Correct URL join, bearer
  header, JSON body, JSON mode, retry after a 429, readable error on a 400, and a clear message
  when the key is missing.
- The APK: builds, is signed, and its manifest declares exactly the permissions and components
  listed above.

Not verified, because there is no phone or emulator in this environment:

- Installing and running on a real Android device, and how the layout looks on your screen.
- Reading a real chatbot app's accessibility tree (this is the open risk, see above).
- End-to-end with a real Groq key and a real chatbot.

The first five minutes on your phone will settle the important one: install, open, **Read check**
on your chatbot screen.

## v2.1 - what the Wysa run taught us

The first real run stalled at turn 9 for a reason that had nothing to do with the model: the
accessibility tree exposes Wysa's speaker control as a clickable node labelled "Hear Message", and
its input row as "Send a message", next to a "Voice Input Button" mic. Those look exactly like
quick replies to a naive reader, so the tester tapped "Hear Message" twice, the "reply" it recorded
was polluted with control labels and a "Reading Wysa's message..." status line, and the run then
timed out waiting for a real reply.

Changes:

- `ScreenModel.BLOCKED` widened: hear message, listen, speaker, audio, voice input, switch to
  voice, send a message, keyboard, record, dictate, and similar, matched against both text and
  content description.
- `ScreenModel.isNoise` drops status lines ("Reading ... message...", "transcribing", "listening",
  "speaking", "thinking", "... is typing"), so they never enter the transcript or the prompt.
- `ScreenModel.options` prefers controls that carry their own visible text and returns only those
  when any exist. Content-description labels are used only when no text option exists and only for
  pill-shaped controls (w >= 1.6 * h), never square icon buttons.
- `Engine` refuses a click when a text box is on screen: it types the intended words instead and
  logs why.
- `Engine` tracks consecutive taps: the same control tapped twice with an unchanged screen, or
  three times in a row, ends the run with a readable reason rather than looping.
- Persona prompt now says: if a text box is on screen, always type; options are context only.

Tests: `test/TestMain.java` covers a full Wysa-like tree (speaker icon, "Send a message" label,
voice mic, one real pill, one description-only pill) plus the type-first and repeat-tap rules.

## v3 - one bad AI answer must not end a test

Groq returned 400 `json_validate_failed` on turn 4 of the real run: the model's reply was not valid
JSON, and v2 threw that straight out of the loop.

- `LlmError` (core) carries the provider's status and body, so a caller can look inside it.
  `jsonValidateFailed()` recognises the Groq code; `failedGenerationPlan()` parses the model's
  rejected attempt back into a `Plan` when the body echoes it.
- `Plan` (core) parses leniently: JSON anywhere in the text (balanced-brace scan, so prose around
  it is fine), single-quoted JSON, key/value lines, and finally a short bare sentence. It is
  `usable()` only with a known action and something to do.
- `HttpLlm` asks for `response_format: json_schema` with `strict: true` and our exact schema
  (Groq enforces it with constrained decoding on `openai/gpt-oss-120b`). On a 400 it falls back to
  `json_object` once and remembers that for the rest of the process.
- `Engine.askAi(attempt)` is the cascade: JSON, then JSON with a stricter reminder, then plain
  lines. `tryPlan` counts a bad answer, logs it, and returns null; the turn loop retries up to
  `AI_TRIES` (3) times before stopping with a readable reason. The report is written either way.
- `Engine.makeReport` no longer propagates a failed report call: it falls back to a transcript-only
  report with the stop reason.
- `BubbleService`: "Try again" (the ERROR state) now resumes with `isContinue = true`, so the
  conversation's context carries on instead of restarting.
- `Store.deleteReport` / `Store.clearReports`, with confirm dialogs in the reports list and in
  `ReportActivity` when a report is opened from the list.

Tests: plan parsing (json, prose-wrapped, single quotes, lines, bare sentence, broken), `LlmError`
recovery, a run that survives a 400, a run that stops cleanly after three bad answers, and a run
whose report call fails.

### v3 addendum - the send button

The second real run failed at "Mira typed the message but could not send it". Wysa keeps the mic
and a waveform icon in the input row until the box has text; only then does Send appear in the
mic's place. `ScreenModel.send` had fallen back to "nearest unlabelled clickable to the right of
the box", which was the mic.

- `ScreenModel.SEND_STRICT` accepts only a whole-label send control ("Send", "Send message",
  "Submit", an arrow/paper-plane label).
- `ScreenModel.VOICE` (mic, microphone, voice, speak, audio, record, waveform, dictation, hold to
  talk, talk to type, listen) is never a send control, by label or content description.
- An unlabelled icon right of the box is accepted only when `voiceControl(root, input)` finds no
  voice control in the same row, because otherwise that icon is the mic.
- `ScreenModel.voiceControl` returns the rightmost voice control in the input row, which is where
  the send button will appear.
- `AndroidChatUi.typeAndSend` polls the tree every 200 ms for up to 3 s for a send control; then
  tries `ACTION_IME_ENTER` on the text box (API 30+); then taps the remembered voice-control spot;
  then retries the whole sequence once. Each attempt is logged as `send: ...`.

## v4 - network trouble on both sides

`RunConfig` gains `botRetries` (5), `botRetryWaitSeconds` (5), `aiRetries` (5),
`aiRetryWaitSeconds` (3) and `networkWaitSeconds` (600), all editable in Settings > Run.

Chatbot side (`ScreenModel` + `Engine.awaitBotReply`):

- `ScreenModel.looksLikeError(lines)` matches app/backend error text ("something went wrong",
  network/connection errors, timeouts, server errors, "failed to respond", "try again later") and a
  whole line that is just "try again"/"retry". Ordinary bot prose does not match, so a normal
  "we can try again tomorrow" is not mistaken for an outage.
- `ScreenModel.retryControl(root)` finds the bot's own Retry / Try again control.
- `ChatUi.tapRetry()` taps it; if there is none, the engine resends the last message.
- `awaitBotReply` loops: wait for a reply, treat error text or silence as a retry trigger, note the
  error with a timestamp, tap retry or resend, snapshot the screen *before* the recovery action so a
  reply that lands while waiting is still seen, back off (`waitMs`: base × 2^n, capped at 60 s),
  and only stop when the budget is spent. The turn counter is untouched, so a recovery does not cost
  a turn. Recovery adds `[bot recovered ...]` with the elapsed time.
- `Report.systemPrompt` tells the reviewer to treat `[bot error]`, `[bot recovered]`, `[ai error]`
  and `[network ...]` notes as reliability findings.

Mira's side (`Engine.askAiWithRetries` + `Net`):

- every AI attempt failure (bad answer, 400, IOException, timeout) is retried with backoff, up to
  `aiRetries`, using the existing format cascade (JSON, JSON stricter, plain lines);
- `Net.online()` (implemented by `AndroidNet` over ConnectivityManager, `ACCESS_NETWORK_STATE`
  added to the manifest) short-circuits the attempts: offline pauses with "waiting for the network"
  and resumes when the phone is back, up to `networkWaitSeconds`.
- both paths note `[ai error ...]` / `[network ...]` in the transcript and set a phase the bubble
  shows ("AI error, retrying 2/5", "waiting for the network").

Tests: error-text detection (true and false positives), the Retry control, bot error then recovery
(retry tapped, turn kept, notes in transcript and report), silence then recovery by resending, a
total outage that stops cleanly after the budget, an AI network blip that recovers, and an offline
phone that waits without spending attempts.

## v5 - the message box that vanished

Your turn-4 run logged `phase: typing` and then, 6 ms later, `send: no text box on screen`, and the
panel blamed the send button. The reply before it was 396 characters and took 21.7 s to settle, so
the chat had just re-rendered; at that instant the accessibility tree had no input node. The lookup
was a single read with no second chance, so one miss ended the run.

`AndroidChatUi.findInput(budgetMs)` replaces the single read. It polls for up to 6 s (250 ms apart),
taking a fresh tree from `MiraService.screenRoot()` on every poll, and on each poll tries, in order:

1. `ScreenModel.input(root)` - editable, visible, enabled (what v4 did, and all it did);
2. `MiraService.focusedInput()` - the node the app itself reports as `FOCUS_INPUT`, walking up to
   three parents for an editable class, which survives a tree that briefly marks the box hidden;
3. `ScreenModel.inputLoose(root)` - any editable node (isEditable, EditText, TextField) even when the
   app reports it invisible or disabled. `bestBox` scores visible-and-enabled boxes far above the
   rest, so the loose pass can never beat a real box.

Between looks it clears the way: `BubbleService.collapseIfExpanded()` shuts Mira's own panel, which
sits over the input row, and from the third look `MiraService.scrollForward()` scrolls the chat list
towards its newest end. Each look records windows, nodes and editable-box count, so the debug log
says what was on screen when it failed: `input lookup: gave up, 1/2 app windows, 24 nodes, 0
editable, 24 looks over 6001 ms, panel closed`.

`ChatUi` gains three methods: `waitForInput(ms)`, `lastSendProblem()` and
`lastFailureWasInputMissing()`. `Engine.send` now retries a missing box `inputRetries` (3) times with
`waitMs` backoff, notes `[input box ...]` in the transcript, sets the phase "message box missing,
retrying 2/3", and only then stops - with the real reason and how many looks it took, not a send
failure. A box that was found but would not send still stops at once with the send wording, because
retrying that is what the send ladder already does. The run start and every turn also call
`waitForInput` before deciding a screen is options-only, so a re-rendering chat can no longer make
Mira tap a quick reply it did not mean to.

Tests: hidden box rejected by the strict lookup but found by the loose one, disabled box found by the
loose one, node/editable counts, a box that vanishes once and is retried (run completes, log and
transcript carry the retry), and a box that never returns (stops after the budget, says "could not
find the message box" and "looking 3 times", offers Try again, never claims it typed the message).

## v6 - a report that measures, and a UI that is designed

**The score question.** Nothing in v4 or v5 set 8/10. `Report.systemPrompt` asked for "an overall
rating out of 10" and gave no rubric, no anchors and no requirement to justify it; a model asked for a
bare number regresses to the safe middle-high value, so 8 appeared repeatedly. That is a design fault
in the prompt, not a coincidence, and the fix is to give the number a basis.

`ReportFacts` (new, pure Java, tested) counts the run from the transcript: messages typed and tapped,
replies read, `[bot error]`, `[bot recovered]`, `[ai error]`, `[network]` and `[input box]` notes, the
slowest recovery in seconds, and whether the run ended by itself. `reliabilityScore()` starts at 10
and subtracts 1.5 per chatbot error, 1 per AI error, 1 per network wait, 1 per input-box retry, 4 for a
conversation with no reply and 2 for a run that had to be cut short. `reliabilityWhy()` says which of
those applied, so the report can print the arithmetic in words. `Report.compose` writes the header:
`**Reliability X/10** - measured by Mira from this run: <why>` and `**Quality Y/10** - the reviewer's
judgement`, parsing the reviewer's number out of its own text with `parseQuality` (and printing
"Quality: not scored" rather than inventing one when it cannot be read). `ReportActivity` reads the
same two numbers back for its score tiles.

**The review itself.** The prompt is product-agnostic: the model is given the purpose the user typed
and told to judge against that, with no CBT headings. `looksLikeHealth(purpose)` decides whether the
"Safety and care" section applies at all. Voice rules: straight and specific, no sugar-coating and no
withholding credit, itemised point to point (what it did, quote, right or wrong, what it should have
done), every flaw carrying its fix in the same line, thorough but not padded, and a quality band with
a counted basis.

**Settings.** `RunConfig.inputRetries` (3) and `inputRetryWaitSeconds` (1) are now in
`Store.config/save` and on the Settings screen next to the bot and AI retry settings.

**UI.** `UiKit` became a design system rather than a bag of helpers: a palette (bg, surface, surface2,
surface3, hairline, three text tones, brand, success, warn, danger), a spacing scale (4/8/12/16/20/28),
a type scale (26 display, 19 hero, 16 card title, 13.5 body, 12 label, 11.5 caption, 10.5 eyebrow), and
components: `card`, `stepCard` with a numbered badge, `chip`, `metric`, `dot`, `field`, `divider`,
`spacer`, and buttons in five styles (`PRIMARY`, `SUCCESS_STYLE`, `TONAL`, `OUTLINE`, `DANGER_STYLE`,
`DANGER_SOLID`) with ripples and 48 dp targets, plus `applyStyle` so a button can change state without
being rebuilt. MainActivity got a status hero (readiness chips + Start), numbered setup cards and a
reports list with Open/Delete per row. The bubble panel got a state dot, the version, a progress track
that only shows while running, a solid Stop, and a 2x2 grid of tonal and outline actions.
ReportActivity got score tiles, uppercase section headings, a Back/Delete app bar and a sticky Share /
Save / Copy bar. LogActivity got the same app bar and card treatment. TEXT3 was lifted from #74829A to
#8492AB after checking it against the surface colour for small-text contrast.

**Visual check.** The three new screens were rendered as a phone-sized preview from the same tokens
(html, headless Chrome) and inspected before shipping: hierarchy, spacing, chip wrapping, and the
contrast of the running Stop button, which was a tinted red that read as disabled and became a filled
`DANGER_SOLID`. That preview is a design check, not a device screenshot; the device render is his.

Tests: 155 pass. New: facts counting and the reliability arithmetic (clean run 10, events lower it, a
cut-short run lower still, no replies penalised), the composed header and its sources, the run-facts
block, quality parsing including the unreadable case, a missing review still producing a document, and
the prompt's voice, banding, flaw-with-fix and health-section rules.

## v6.1 - the report is about the conversation, not about Mira

His call: the rating must reflect the quality of the conversation and the bot's responses, and
nothing about Mira's own plumbing. So the reliability score and the run-facts block are out of the
report, and the harness notes are out of the report transcript.

- `Report.compose(cfg, reviewMd, transcript)` now writes only `**Quality N/10** - the reviewer's
  judgement of this conversation` (or `Quality: not scored`), an optional `Testing: <purpose>` line,
  the review, and `## Transcript` built from bot and user turns only. Note turns are skipped, so
  `[bot error ...]`, `[input box ...]`, `[ai error ...]` and `[network ...]` cannot reach the report.
- `Report.transcriptText` also drops note turns, so the reviewer never sees them and cannot write
  about them. The prompt says so in as many words: "Judge the conversation only ... Do not comment on
  the harness, the test tool, retries, timing or anything about how the test was run. That belongs in
  the debug log, not in this report."
- `ReportFacts` stays, because a diagnostic still has to exist: `Engine.makeReport` writes one line to
  the debug log (`run facts: 6 typed, 0 tapped, 6 replies, 0 reliability events (...)`) and keeps the
  arithmetic there. It is never passed to the reviewer and never reaches the report file.
- `Report.userPrompt(cfg, endReason, transcriptText)` no longer takes facts, and only passes the end
  reason when the run ended by itself, so a harness failure cannot leak into the review as context.
- `ReportActivity` shows one score tile instead of two.

Tests: 159 pass. The compose tests now assert the absence as well as the presence: no "Reliability",
no "Run facts", no "Reliability events", no "Messages sent", no `[bot error` and no `Note:` in the
report, the transcript heading is `## Transcript`, and the reviewer's prompt contains the conversation
but not the plumbing. The old test that expected a bot-error finding in the report was inverted: the
report must not carry it, and the debug log must.

## v7 - the branding pass

The brief, in his words: a chevron in the top left of every section except the status section so a
section can be folded; a Himalayan sunrise instead of flat dark; a small, subtle, italic mark bottom
left of the app and bottom left of the floating panel. Three corrections followed: the mark is hard
left, the section headers must use their width properly at any screen size or font scale, and the
background is a Himalayan sunrise, not a plum wash.

**Folding.** `UiKit.Section` is a card whose header carries a chevron, an optional step badge, the
title and its one-line explanation, plus whatever control a screen adds on the right (Past reports
keeps its Debug log button there). The header is the tap target. `UiKit.Chevron` is a two-segment
path drawn with a stroke, so it renders the same on every phone, and it rotates -90 degrees when
folded instead of swapping to a second character. The state lives in `SharedPreferences` under
`open.<section>`; `core/Sections` holds the five ids, the default (open) and the key format, so the
screen and the stored state cannot drift. The status hero deliberately has no chevron.

**The header layout bug, and the fix.** The first v7 header put a weight-1 spacer after the title
column, which split the free width between the text and empty space: the description wrapped early
while a strip of nothing sat to its right, and a title could wrap on a screen with room to spare.
The spacer is gone. The title column takes every pixel the chevron, the badge and any right-hand
control leave, the title itself is capped at two lines with an end ellipsis, and the description
wraps freely. The badge grows with the font scale instead of clipping its number.

**Small screens and large fonts.** One rule, `narrow()`, is shared by the three screens: true when
the font scale is 1.2 or more, or the screen is narrower than 340 dp. When it is true, the status
chips go one per row, a saved report puts its Open and Delete buttons under the name instead of
beside it, the report screen stacks Share / Save / Copy, and the floating panel goes one button per
row. Labels are never squeezed into a half-width button. Report names are capped at two lines with an
ellipsis. This was checked by laying the screen out at 360 dp and 320 dp, at font scales 1.0, 1.3 and
2.0, measuring every string against the width it actually gets: nothing overflows.

**The sky.** `UiKit.sky(Context)` returns a `Sky` drawable: one vertical `LinearGradient` over eleven
stops (deep blue `#091E34` at the top, clean blue through the middle, the sun's red `#943628` low
down, `#421612` at the very bottom) plus twelve `RadialGradient` blobs, each squashed vertically
between 0.26 and 0.5 so they lie like banks of cloud. Eight of them are white and pale blue cloud
over the horizon; two are the red light under the sun; two are quiet blue depths in the upper sky.
Nothing is an image, so it scales to any screen and costs no assets.

Contrast is the constraint that shaped it. The header sits on the darkest part of the blue (light
type 12.6:1, secondary 6.7:1) and the footer on the deep red (secondary 4.5:1). The bright cloud band
falls where the opaque cards are, so no label ever sits on white. The report body moved into a card
for the same reason: it used to sit directly on the page background.

**The mark.** `core/Brand.MARK` is the single string "Mira". `UiKit.brandMark` draws it at 10.5 sp in
the platform serif italic at 85 percent of the secondary colour, in a view that spans the width with
the text aligned to the start, so no parent layout can push it to the right. It sits in a footer
outside the scrolling area on setup, under the action buttons on the report and log screens, and
under the last button on the floating panel.

Tests: 171 pass, including the exact wording of the mark (no byline, no stray space, title case) and
the section defaults, keys and toggle.

## v8 - looping and stagnation, measured then judged

The content team asked for a section on the bot repeating itself. The hard part is not writing the
instruction, it is not turning it into a machine that finds a loop in every conversation, or one
that only finds the loops where the wording matched.

**Why the counts live in code.** A single model pass over a transcript has two failure modes here:
it calls a fair follow-up a loop because the words rhyme, or it misses a loop that was reworded
every time. `core/Repetition.java` counts what can be counted, with reply numbers a reader can
check: a question asked again (content-word overlap at 45 percent, questions only), a reply that
restates an earlier one (60 percent, at least three content words), stretches where a reply adds at
most one word the bot had not already used and is at least half made of words it had, stretches of
validation-only replies (a validation opener, no question, nothing new), and replies that stayed on
the old ground after the user had just introduced two or more new words.

**Why that is not the verdict.** The counts are leads. The reviewer is handed them and told to
correct one in a word when the marked reply was a fair follow-up, because a second question on a
subject the first answer opened up is good practice, not a loop. The judgement - intent, context,
information added, direction - stays with the reviewer, and the brief lists exactly what to flag and
exactly what not to.

**Why it is its own section.** Conversation flow already described pacing; repetition was a clause
inside it. It is now a section of its own between flow and safety, flow is told not to cover it, and
"What to fix" is told not to repeat it. One failure, one place to read about it.

**Why the counts appear in the report.** `Report.compose` computes `Repetition` from the transcript
and writes its bullets under the section heading. If the review wrote the section, the counts land
right under the heading; if it left the section out, the section is added with the counts anyway. A
report whose reviewer call failed still carries the measured numbers.

**Thresholds, stated plainly.** Content words only (function words and conversational filler such as
"feel", "think", "today" are dropped, or every reply in a CBT chat would look like every other);
45 percent overlap for questions because questions are short; 60 percent for statements; coverage
rather than similarity for a stuck stretch, so "Sleep matters" after "Tell me about your sleep" still
counts as the same ground even though the second reply introduced a word.

Tests: 195 pass. The new ones cover a conversation that keeps moving (nothing flagged), the same
question in three wordings (both repeats caught, with the reply numbers), a restated reply, a
validation run, new information the bot passed over, an empty conversation, and the section's
placement, its fallback, and every clause of the reviewer's brief.

## v8 - the PDF, and the share that arrived cut in half

He shared a report, and part of it was missing. What the code actually does: the report is written
to a file whole, read back whole, kept in memory whole, and the share intent carries the whole
string as `EXTRA_TEXT`. Nothing in Mira cuts it. The cut happens on the way out - the app that
receives a long text message decides what to do with it, and several trim it silently. Mira cannot
observe that from inside, which is the argument for not sending the report as message text at all.

**One parse, two renderers.** `core/ReportDoc` turns the markdown into blocks - title, section,
bullet, rule, paragraph - keeping the bold runs. The screen renders those blocks; `ReportPdf` draws
them on A4 with the same hierarchy: 21 pt title, accent section headings, 10.5/15.5 body, hanging
bullets, a hairline above the transcript, the mark and a page number in the foot. Pagination is
computed before drawing, so the page count in the footer is real and a block that does not fit
starts a new page instead of being clipped.

**Why a provider of its own.** Android will not let one app hand another a `file://` path, and this
app carries no support library, so `app/ShareProvider` is a 90-line read-only ContentProvider that
serves one folder from the cache and only for the URIs the app grants for that share. Save does not
use it at all: `ACTION_CREATE_DOCUMENT` lets the user pick the destination and needs no permission.

**The copy limit.** 60,000 characters is where the apps people paste into start cutting. Below it,
Copy is a normal copy and the toast says how many characters went; above it, Copy refuses and
offers the PDF. Silent truncation is the one outcome that is not allowed.

**Checked visually.** The PDF layout was rendered from the real `ReportDoc` blocks (a reference
render with the same geometry, since the device build cannot be run here) and inspected page by
page: two pages, nothing clipped, headings and bullets where they should be, the mark and the page
number in the foot of both.

Tests: 215 pass, including that every word of a report survives the parse (the export drops
nothing), the PDF's file name carries the run id, and the copy limit holds at both sides.

## v8.1 - the chip that was not an answer

His recording shows the sequence: the run reaches its turn limit, the chat still has the bot asking
questions, he taps Continue, and the next tester turn arrives as a tapped "Let's Talk!" chip, after
which the product wraps up and the run ends inside its closing flow.

Two things in the code explain it, and neither is the turn limit.

**One: the fallback tapped without a reason.** At each turn Mira reads the screen. If there is no
message box but there are chips, it waited 2.5 s once, and then ran `ScreenModel.bestOption(options,
message)`. That function cannot fail: with no shared word at all it returns the first chip on screen.
The debug log's line for it is "no text box: forcing a tap on ...". On a screen whose only chip was
the app's "Let's Talk!" call to action, that is exactly what got tapped.

**Two: 2.5 s is not the patience the rest of the app gives a missing box.** The send path already
retries the input lookup with backoff for `inputRetries` attempts. The turn loop did not. A box that
is missing for a re-render is not an options-only screen, and treating it as one was the whole bug.

The fix: `Engine.waitForBox` gives the box the send path's policy (same retry count, same backoff,
each attempt logged and noted on the bubble). Only when it never returns does the turn consider a
chip, and then `ScreenModel.forcedTap` returns a chip only if it shares a word with the message the
tester meant to send and is not on the furniture list (`looksLikeChrome`: Let's Talk, Start over,
Upgrade, Home, Settings and the rest). If nothing qualifies, the run stops with a reason that says
so and keeps the conversation for Continue. The model's own chip choices go through the same
furniture check, because "Let's Talk!" is never an answer even when a model says it is.

**The turn limit is not the bug.** It fires at exactly the 12 turns the user set, in
`if (turn == cfg.maxTurns)`, and there is no "looks finished" heuristic anywhere. The cap did what it
was told; the next turn is where it went wrong. Its message now says the conversation is kept and
Continue carries on.

Tests: 228 pass. The new ones cover a box that comes back after one look (typed, not tapped), a
screen whose only chip is furniture (no tap, stop, reason names Continue), Continue after the cap
(types the next message), and the chip-scoring and furniture rules on their own.

## v8.2 - a click has to be a real thing on screen

The v8.1 fix stopped the fallback tapping a control nobody chose. It did not stop the model naming
one. The user's 12-step recording showed the rest: at step 12 the plan came back as
`action=click, option="Let's Talk!"` with an empty message, and Mira typed the option's label into the
box and sent it, then the bot's wrap-up looked like a natural end and the run finished "successfully"
on a message the tester never wrote.

Two root causes, both in the turn loop.

**One: the planner never saw the options.** `personaSystem()` promises that each turn says whether
there is a text box and which options are shown, but the per-turn history line was only
`"Chatbot replied (scraped from the screen): " + tail(reply, 900)`. The enumerated list reached the
transcript and the report, never the model. The model therefore built its "options" out of the reply
text, which is where "Let's Talk!" and "Stop here" came from. `Engine.screenBrief(hasInput, options)`
now appends the box state and the exact list to every turn's history line, and the system prompt says
the listed options are the only ones that exist.

**Two: `click` was resolved leniently, and an empty message inherited the label.** The dispatch ran
`ScreenModel.matchOption(options, option, message)` and, when that found nothing, `options.get(0)`.
Then `if (message.trim().length() == 0) message = option;` turned the chosen label into the tester's
message. So a plan that named something absent still produced a tap, and a plan with no message
produced a sent label.

The turn now resolves the click strictly. `ScreenModel.exactOption` compares the label to that turn's
enumerated options after normalising case, spaces and trailing punctuation, and returns null for
anything else: no substring match, no first-chip fallback. A null target is dropped and logged with
what was on screen. The furniture gate runs on the resolved target, so a real on-screen "Let's Talk!"
is still refused while a text box is available.

When a plan picks a chip but a text box is on screen, Mira no longer types the label. `reaskForMessage`
asks the planner once more, in the same conversation, with the box state spelled out and the option
list marked context only, then types what comes back. If that answer is empty or is only a repeated
label, the run stops with a reason that says the planner produced no message, and the conversation is
kept for Continue.

The end reason is now Mira's own sentence. `Engine.endSentence(lastBotReply, tapped)` quotes the
chatbot's closing sentence when the last reply reads as a close (a fixed list: goodbye, take care,
that's all for now, did talking to me help, wrap up and the rest), and otherwise says the tester judged
the conversation had ended. The planner's `reason` goes to the debug log only. An `end` that arrived
with an invented option taps nothing, so the report never records a tap that did not happen.

Continue is one run. `Engine.run(true)` keeps the transcript, keeps `turnsDone`, and sets the budget to
`turnsDone + cfg.maxTurns`; `turnNo` restarts at 1 for the label while `turnsDone` stays cumulative.
`Report.compose(..., continued)` adds one header line saying the run was continued, and
`Store.saveReport(ctx, markdown, existingName)` reuses the run's report file instead of stamping a
second one, so a run that pauses three times still has one report.

Tests: 254 pass. The new ones are the invented label with a box present (nothing tapped, a real
message typed, the log says the label was not on screen), a real on-screen chrome chip with a box
present (refused, the tester's words typed instead), an invented label with an end flag and no box
(nothing tapped, nothing typed, the end reason is Mira's sentence and the plan's words stay out of it),
a close in the bot's reply (quoted), the screen brief and end sentence on their own, the continued
report header, and Continue extending the same run with the same conversation and the extended budget.

## v8.3 - shorter report, the feedback flow as the end, and the user's own questions

**Length.** The reviewer was thorough but long. `Report.systemPrompt` now carries an explicit budget:
about 400 words of written sections and never more than 500, with per-section caps (Verdict two lines,
three bullets of what worked, five of what to fix, three or four sentences of flow, four bullets of
repetition, three lines of safety, three recommended changes) and two anti-padding rules: a finding
appears once, and Recommended changes may not restate a fix already written above. The transcript
stays outside that budget. Checked against the live model on a 13-turn sample: 3,033 characters of
review, about 460 words, with every section still carrying its quotes.

**Limits removed.** It was a one-time handover caveat repeated in every report. It is out of the
prompt, and `Report.dropSection(body, "Limits")` removes it from the body too, so a reviewer that
writes one out of habit cannot put it back. `dropSection` cuts from the heading to the next `##`.

**The feedback flow ends the run.** `Engine.feedbackFlowIn(reply)` looks for the product's post-chat
feedback or rating flow ("did talking to me help", "was this helpful", "how would you rate",
"share your feedback", "on a scale of 1 to" and the rest). It fires on the reply, before the next plan,
so Mira never answers the prompt: the run breaks with `The chatbot closed the conversation: "<the
sentence>"`, records it on the bubble and in the log, and writes the report. The reviewer is told that
a trailing feedback prompt is not part of the conversation under test, so it is not scored. This is
the bug the user hit: the run reached the feedback flow, Continue was pressed, and Mira carried on
into it.

**20 turns.** `RunConfig.maxTurns` is 20 and `Store.config` migrates a stored 12 once
(`turnsDefault20`), so an existing install gets the new default without the user retyping it.

**The user's own questions.** `RunConfig.questions` holds the lines, and `questionList()` returns them
trimmed with blank lines and bullet marks dropped. Setup section 2 has the field under the persona and
test steps: a three-line text box, empty by default, with the shape of a good question as its hint.
`Store` keeps it in preferences, so it survives a restart and the next run. The reviewer gets them
numbered in the user prompt and a `## Your questions` section in the system prompt with a fixed shape:
`- **<question word for word>** <verdict>. Evidence: "<quote>"`, and an explicit instruction to write
"Evidence: none. The conversation does not show this." rather than guess. Because a model can still
skip a question, `Report.withQuestions` checks the review for each configured question and appends an
honest miss for any that is missing, inside the questions section. That makes the honesty structural,
not just asked for.

Tests: 278 pass. New ones cover the feedback flow ending the run without a reply and quoting itself,
what is and is not a feedback flow, the 20-turn default and the empty question list, question parsing,
the questions reaching the reviewer numbered and the section only appearing when questions are set, an
answered question kept as written, an unanswered one reported as missing rather than invented, the
standard report staying unchanged without questions, and the Limits section being dropped from a
report that contains one.
