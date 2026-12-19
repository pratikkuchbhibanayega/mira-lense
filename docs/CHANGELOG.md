# Changelog

Every release note for Mira and Mira Lens, newest first.

## Mira Lens 1.1.0: a new core

The app tester no longer borrows the chatbot's engine. The chatbot tester keeps its own loop, untouched. Lens has a driver built for apps:

- **The state is a map, not a transcript.** Nodes are screens (fingerprint plus the app's own name for them); edges are actions with what was observed when they were taken. Everything a run knows lives there.
- **The unit of work is a transition.** Read the screen, choose an action, record what the screen became, judge that edge. That record is the atom the report is built from.
- **The planner is a coverage strategy with a model in it.** It is asked which untried action is most likely to reach somewhere new, and what it expects, from the map and the untried list. It is never asked what to say next.
- **Findings are properties of edges:** a dead edge, an edge whose destination contradicts its guess, an edge that leaves the app, an edge into a wall, a screen with nothing to act on, a screen that only leads back.
- **The report is about the map:** coverage, what was never reached, where it got stuck, where the app misled it, the map itself, and the walk as an appendix.
- **Ending is a property of the map:** nothing reachable untried, or the clock.

A screen that runs dry is a reason to walk back through the map to the nearest screen with something untried, never a reason to stop.


## Mira Lens 1.0.3

- Explore keeps a frontier. Every screen it lands on is remembered with its controls and which ones it has tried; when the screen in front has nothing new it goes back, one screen at a time, to the nearest screen that still has something untried, and tries that. The run ends only when nothing untried is reachable or the ten minutes are gone, never because one screen ran dry. Breadth first: an untried control here beats walking back for one, and a screen with untried controls beats going deeper.
- A deliberate return is a normal move and is not reported as "tapped and went straight back". Revisiting is fine; bouncing between the same two screens is a finding.
- The report has a Coverage section: screens seen, controls tried out of those found, and which screens still had something untried when the run stopped.
- The expectation check no longer makes noise. A missed expectation needs the guess to name a place in the app ("opens the settings page"), the screen to be a different one, and that place to be absent from it. Navigation controls are never candidates. If more than a third of taps produce findings the check switches itself off for that run and says so.
- Each mode asks its model for its own strict JSON shape, so explore no longer fails the chatbot schema and falls back to loose JSON.
- Launching an app with no launch screen it can ask for is a note, not a failure, and an app already in front is not restarted.


## 2.0: Mira tests any Android app

Mira is no longer only a chatbot tester. The start screen asks what to do, and there are three answers.

- **Explore**: Mira opens the app cold and behaves like someone who just installed it. It picks one action at a time and says what it expects before it acts. The report is a first-time-user read: taps that did nothing, labels that only made sense after tapping, controls that went somewhere their label did not promise, dead ends, loops, and the walls it met (money, accounts, permissions). Every point carries the evidence behind it and one concrete fix.
- **Follow my steps**: his flow in plain words becomes a step list. Mira follows it, checks each step actually happened, and when a step cannot be carried out it says which step, what it tried, and what was on screen at that moment. A finished script is checked separately from a finished flow.
- **Test a chatbot**: the original mode, unchanged.

How it decides a screen is finished: there is no composer to wait for in an unknown app, so Mira fingerprints the screen's structure (classes, ids, labels, rounded positions, with clocks and counters left out) and waits for it to change and then hold still. Spinners are waited out and every wait is capped.

Safety, always on: Mira never types personal details, never creates an account, never pays, never posts. A search box gets the neutral probe "mira test"; any other field is left alone. A wall is recorded as a finding, that control is written off for the screen, and the run carries on elsewhere.

A run is 10 minutes by default, with pause, stop, and Continue, which gives it another window even after the time is up.

# Mira · Android chatbot QA tester (v8.13)

Mira plays a persona inside your chatbot app, sends the messages itself, reads the replies,
then writes one QA report with the full transcript.

## What's new in v8.13 (the composer is the signal that the reply is finished)

**This app takes its message box away while the bot writes and puts it back when it is done.** Mira now
uses that as the completion signal: after typing, it waits for the box to come back before it reads the
reply or plans anything. The text timer is only the fallback for an app that keeps its composer on
screen, and the log says which signal ended the wait.

**No box and no options now means "still writing", not "nothing to act on".** Mira waits for the
composer to return, up to fifteen seconds, before concluding anything. A give-up needs the box to stay
away for that whole wait; a few seconds is no longer enough.

**The tester's own bubble is never read back as the bot's reply.** Two guards: Mira reads only the
chatbot's side of the screen, and it compares the words the way the app renders them, so a message it
just sent with a non-breaking hyphen or a curly quote is still recognised as its own. That is what made
the bot appear to parrot the tester at 13:59:11 in v8.12.

**The control dump is written on every turn that is not a plain text box**, not once per run, so the
next time a screen does not read the way it looks the log already has the answer in it.

**A chatbot that keeps failing is logged as a give-up**, not as the tester ending the conversation.

## What's new in v8.12 (the three screen states, as a rule)

**A chat screen gives Mira one of three things, and Mira acts on whichever it sees.** A text box only:
it types. Tappable options only: it picks one. Both: it takes the plan's choice, typing or tapping, and
a tap the plan names is honoured instead of being converted into typing. That is the user's own rule,
and it is now the contract the action layer is built on.

**Every turn says which state it saw, in one line of the debug log.** For example: "turn 4: screen has
a text box and tappable options (I feel better | It was okay)", then "turn 4: with a text box and
tappable options, Mira tapped \"It was okay\"".

**A run cannot end while one of the three was on screen.** Nothing to type into and nothing to tap is
the only state that can produce a give-up, and it is decided before any ending is considered. An ending
planned with an action that could not happen (a click that named nothing on screen, or typing with no
box) is void: Mira re-asks once, then falls back to the action the screen allows, and only stops if
there is genuinely nothing there.

## What's new in v8.11 (options that are really there, and a panel that cannot blind the read)

**Buttons whose words live inside them are options now.** Mira counted a control as an option only when
the tappable thing carried the label itself. In an app built with React Native, Flutter or Compose the
tappable thing is a container and the words are a text view inside it, so three pills reading "I feel
better", "It was okay" and "Didn't help" were invisible to Mira for a whole run. A control's label is
now read the way an app exposes it: its own text, else the words inside it (short ones only), else a
description when the control is pill-shaped. Icon-only squares stay excluded, so the mic, the speaker
and the camera are never tapped, and app furniture like "Let's Talk!" is still filtered out.

**When the app replaces its message box with buttons, Mira taps one.** A tap is a legitimate way to
continue, and an ending planned on a tap has to name an option that is really on screen.

**Collapsing Mira's own panel can no longer leave it reading nothing.** The collapse used to run on
every input lookup, and removing our own window can leave the app's window with no tree attached: 0 app
windows, no nodes, and no accessibility event coming to rebuild it, so every retry read the same empty
tree for half a minute. Now Mira collapses only when the app's own window cannot be read at all, checks
straight afterwards that the read came back, and puts the panel back if it did not.

**A message box Mira could not find is not the bot's fault.** It no longer counts as a reliability
event. Reliability counts bot errors, network waits and AI errors, nothing else.

**The debug log names what the reader saw.** Once per run, and on the Read check screen, Mira prints
every tappable control with its class, text, description, visibility and bounds. A screen whose buttons
are still missed is then one log line away from being fixed instead of guessed at.

## What's new in v8.10 (a run cannot end on a screen Mira misread)

**"There is no text box" is no longer a conclusion from one read.** In v8.9 a run ended at turn 4 on
"No input method available, ending test" while the chat had a message box. Mira asked the model before
re-reading the screen, told it there was no box on the strength of a single read, then believed the
model when it ended the run on that. Now Mira asks its second, looser read first (the one its own
typing path already used for a box the app reports hidden while a chat re-renders), then looks again
three times, and only then concludes there is no box. The debug log records what that read saw:
windows, nodes, editable boxes, and whether the box was there but reported hidden.

**An ending is only as good as the action it was planned with.** If the plan's click named nothing on
screen, that click never happened, so `end=true` on the same plan is void. Mira re-asks once with the
screen state spelled out and only accepts a second ending whose own action could actually happen. If
the re-ask just wants to carry on, the tester's message is typed.

**Nothing to type into and nothing to tap is a give-up.** It is decided before the ending logic runs,
logged as Stopped, and can never be dressed up as the tester deciding the conversation was over. A bot
that genuinely closed the conversation still ends as closed, with its own words quoted.

**The closing line stops guessing.** For a technical stop it says "The test stopped after N replies
because Mira could not carry on", instead of claiming the bot stopped answering.

## What's new in v8.9 (the ring is gone)

**Two charts, not three.** The "How the replies went" ring was dropped by your call after you saw it
on the phone. The reply-by-reply strip already says how each reply went, so the ring was saying it a
second time. The strip and the answer-time bars are unchanged, the three sections and the closing line
are unchanged, and the transcript is still last. The report is one card shorter.

Reports saved by v8.8 still open as they were saved, ring included: nothing on your phone changes
retroactively, only new runs leave it out.

## What's new in v8.8 (the report is short, and three charts carry the detail)

**The report is about 150 words now.** Three sections: the score line with its one-line reason, a
one-line verdict, what worked, what to fix. Every line is one point, plain words, nothing said twice.
The transcript is untouched and still sits at the end.

**Three charts replace the prose.** One box per bot reply, in order, marked for what it did (said
something new, repeated itself, no answer). One bar per reply showing how long the bot took, with a
20 second line so a slow reply stands out and a normal one does not look bad. One ring splitting the
replies into those same outcomes, with the count in the middle and a plain sentence beside it. The
charts are counted by Mira from the transcript, not judged by the model, so they cannot be talked into
a nicer story.

**The charts fit the phone they are on.** They are laid out from the width the screen gives them, so
nothing runs off the edge on a small phone, and the axis numbers thin out rather than overlap when a
run has twenty replies. If a reply has no time recorded it says so instead of leaving a gap, and a
report never fails to open because a chart could not be drawn: it falls back to one plain line.

**The report says how the test ended, in its own words.** Mira writes that last line, not the
reviewer: "The test stopped after 6 replies, with the tester still asking: \"...\"". So a run that
gave up can never be dressed up as a conversation that finished.

## What's new in v8.3 (a shorter report, your own questions, and the feedback flow as the end)

**The report is much shorter.** The written sections are about 400 words now, and never over 500. The
prompt sets that budget, caps each section (three bullets of what worked, five of what to fix, four
recommended changes), and forbids saying the same thing in two sections. Recommended changes is now
only for work that is not already a fix above, so it stops repeating them. The transcript is
untouched and still sits at the end.

**The Limits section is gone.** That caveat was a one-time handover, not something to repeat in every
report, so it is out of the format. Even if the reviewer writes one, Mira drops it before saving.

**The bot's post-chat feedback flow ends the conversation.** When the chatbot moves into its
feedback or rating flow ("did talking to me help you today", a rating, a "was this helpful" close),
Mira stops there. It does not answer the prompt, does not test it and does not score it. The report
says the chatbot closed the conversation and quotes the sentence, so a run never wanders into the
product's survey again.

**20 turns by default.** Still editable in Run limits. An install that was still on the old default of
12 moves to 20 once, so the change reaches the phone you already have.

**Your own questions for the report.** In setup, under the persona and the test steps, there is a new
field: "Your own questions for the report (optional)". Type one question per line, for example "Did
you feel helped after the conversation?" or "Did the bot help you frame a good sentence for a
difficult conversation?". The report then gets a "Your questions" section that answers each one, in
your order, with a one-line verdict and the quote from the conversation that supports it. When the
conversation does not show an answer, the report says so instead of guessing: "Evidence: none. The
conversation does not show this." Leave the field empty and you get the standard report exactly as
before. The questions are remembered for the next run, so they are typed once.

## What's new in v8.2 (a click has to be a real thing on screen)

**The tester now sees the screen, not just the sentence.** Each turn the planner was told what the
chatbot said, but the list of tappable options only ever reached the transcript. So it read a
sentence like "you can say Stop here whenever you like" and treated the words in it as buttons. Every
turn now carries one line: whether a text box is on screen, and the exact list of options. The prompt
says those listed options are the only ones that exist, and that nothing inside the reply text is an
option.

**A click lands only on an enumerated element.** The label has to match one of that turn's options
after normalising case and spacing. There is no substring matching, no "closest chip", and no falling
back to the first chip on screen. If the plan names something that is not there, the click is
dropped, and the debug log says which label and what was actually on screen.

**A chip's label is never typed as the tester's words.** This was the visible bug: Mira typed
"Let's Talk!" into the box and sent it. When a plan picks a chip but a text box is on screen, Mira
asks the planner once more with the box state spelled out and types the real message that comes
back. If no real message comes back, it stops and says so instead of typing a label.

**App furniture is still refused, even when it is real.** A chip that genuinely is on screen but is
the app's own control ("Let's Talk!", "Start over", "Upgrade") is not tapped while a text box is
available; the tester's own message is typed instead.

**The end reason is Mira's sentence, not the plan's.** When the chatbot's last reply reads as a close
("take care", "that's all for now", "did talking to me help"), the report says the chatbot closed the
conversation and quotes the words. Otherwise it says the tester judged it ended. The planner's own
note stays in the debug log, and an end that came from an invented option records no tap.

**Continue is the same run, not a second one.** Tapping Continue keeps the conversation, extends the
budget by your turn limit (turns already done plus the limit), and rewrites the same report file. The
report header says it was continued, and the transcript covers the whole conversation.

## What's new in v8.1 (the chip that was not an answer)

**A turn is typed, not tapped, unless a chip really answers it.** When the message box was missing for
a moment (a long reply re-rendering), Mira used to wait 2.5 s and then tap whichever chip scored best,
and with no real match that meant the first chip on screen. On a phone that was the app's own "Let's
Talk!" control, so the conversation jumped into the product's wrap-up instead of carrying on. Now the
box gets the same patience the send path gives a vanished box: it is looked for again, with the same
backoff and the same number of tries, and the moment it comes back Mira types into it. Only if it
never comes back does Mira consider a chip, and then only one that shares a word with what the tester
meant to say. If nothing on screen answers that, Mira stops and says so rather than tapping a control
it did not choose, and the conversation is kept for Continue.

**App furniture is never a reply.** Home, Start over, Upgrade, Let's Talk and the like are on a list
that a tap will not touch, even when the model itself picked one.

**The turn limit says what it means.** Hitting the 12 turns you set now ends with "The conversation is
kept: tap Continue to carry on from here", and Continue types the next message from the conversation's
context rather than tapping anything.

## What's new in v8 (looping and stagnation in the report)

**A section of its own: Repetition and stagnation.** It sits between Conversation flow and Safety,
and it covers both failures separately: the bot repeating itself, and the conversation going round
in circles without getting anywhere.

**It does not look for matching words.** Two replies that share a sentence are the easy case. The
reviewer is told to judge each reply on its intent, the context, the information it adds and the
direction it sets, and to flag a reply that is functionally repetitive even when the wording is
new: the same question reworded, the same answer restated, a settled point reopened, a topic probed
again with nothing gained, a concern validated a fourth time without moving on, a subject worked
long after it was explored enough.

**And it does not invent one.** Intentional follow-ups, relevant clarifications and exploration that
really does add depth are out of scope by rule, and so is the fair second question on a subject the
first answer opened up. If the conversation kept moving, the section says that in one line and
names what kept it moving.

**Mira counts first, the reviewer judges after.** Before the report is written, Mira measures the
conversation itself: how many times a question was asked again, which replies restated an earlier
one, how long the longest stretch on one piece of ground was, which stretches only validated, and
which replies stayed on the old ground right after the user brought something new. Those counts,
with reply numbers, go into the section as `Mira measured from the transcript:` and go into the
reviewer's brief as leads it may correct. The numbers are real either way: if the review leaves the
section out, Mira still writes it with the counts.

Every finding in the section carries a reply number, a short quote, why it held the user up, and
the concrete fix: the prompt rule, the state to track, the exit condition.

**Share and Save hand over a PDF.** The report is written as a PDF that looks like the report
screen: the title, the run id under it, the score line, the same sections in the same order, the
bullets, and the Mira mark at the foot of every page with a page number. Share puts the file in the
share sheet; Save asks where to put it and writes it there. Nothing in it depends on the app being
installed, so it forwards like any other PDF. The file is named after the run:
`mira-report-20261210-134101.pdf`.

**Why a PDF and not just text.** Sharing the report as text handed the whole report to the share
sheet, but the app on the other end decides what to do with a long string, and some cut it without
saying so. Mira cannot see that happen from inside. A file has no such limit: the PDF is generated
complete every time, so a report can no longer arrive half-finished.

**Copy stays text, and it is honest now.** Copy puts the complete report on the clipboard and says
how many characters it copied. Over 60,000 characters, where the apps people paste into would cut
it, Copy refuses and offers the PDF instead: a partial copy is worse than a clear refusal.

**The debug log says when it starts late.** It keeps the last 4,000 lines; when older ones have
fallen off, the log screen says how many, so a log never looks complete when it is not.

## What's new in v7 (fold the sections, the sunrise sky, the mark)

**Every section folds.** Each card on the setup screen - Permissions, What are you testing?, Run
limits, AI settings, Past reports - has a chevron in its top left corner. Tap the header to fold the
card down to its title, tap it again to open it. The chevron points down while the section is open
and right while it is folded, and the whole header row is the tap target. The status card does not
fold: it is the one thing that should always be visible. Each section remembers its own state.

**The background is a Himalayan sunrise.** Clear blue sky at the top, a bank of white cloud over the
horizon, and the rising sun's red glow low on the screen. One vertical gradient plus twelve soft
cloud shapes, drawn in code, so there is no image to load and it fits any screen. The cards stay
opaque and dark, which is what keeps every label readable over it.

**The mark** is the word "Mira", bottom left of the app screens and of the floating panel: small,
serif italic, quiet.

**Laid out for real phones.** Section headers share their row properly: the chevron, the step badge,
the title and the line under it use the width that is actually free, and long titles wrap or
ellipsize instead of spilling. On a narrow screen or at a large font scale the status chips, the
report rows, the report actions and the floating panel switch to one item per line instead of
squeezing labels into half-width buttons.

Everything from v6.1 carries forward unchanged: the report judges the conversation and nothing else,
one Quality score out of 10, and the harness notes live only in the debug log.

## What's new in v6.1 (the report is only about the conversation)

The report is a judgement of the bot's conversation and nothing else. Mira's own plumbing - errors,
retries, network waits, input-box retries, whether the run finished - is out of it completely.

- The **Reliability score is gone**, and so is the run-facts block that fed it. No event counts, no
  recovery times, no "how it ended" arithmetic in the report.
- One number is left: **Quality out of 10**, the reviewer's judgement of the conversation, with its
  basis stated in counts of what the bot did (questions ignored, dead ends, repetition), never in
  counts of what the harness did.
- The transcript in the report is the conversation only: tester and chatbot turns. The harness notes
  (`[bot error ...]`, `[input box ...]`, `[ai error ...]`, `[network ...]`) no longer appear in it.
- Those notes still exist, in the **debug log**, which is where diagnostics belong. The log also
  records the run facts line (typed/tapped, replies, events, the reliability arithmetic) so nothing
  was lost, it just moved.

## What's new in v6 (the report, the score, the retry setting, the UI)

**1. The report was written for CBT and it is now written for whatever you are testing.**
The old prompt had fixed headings ("CBT quality", "Safety review") and told the model to judge
"the clinical sections", so a shopping bot got a therapy report. The reviewer now gets the product's
own purpose and judges against that. The review is thorough and itemised: every finding is its own
line with what the product did, a short quote, whether that was right for the user, and what it
should have done instead. Every flaw carries its fix in the same line, so the report is actionable
without anyone re-reading the transcript. Credit is given where it was earned and withheld where it
was not.

**2. The score was never hardcoded, and now it has a stated basis.** Nothing in the code set 8/10.
The old prompt asked for "an overall rating out of 10" with no rubric and no anchor, and a model
asked for a number like that drifts to the middle-high 7-8 on almost everything, which is exactly
what you saw. v6 splits the number in two:
- *(v6 only, removed in v6.1:)* **Reliability, out of 10, measured by Mira in code** from the run: it starts at 10 and loses points
  for each chatbot error, reviewer-AI error, network wait and input-box retry, and for a conversation
  that never got a reply or was cut short. The report says why ("no errors, no retries, the
  conversation ran to its end").
- **Quality, out of 10, judged by the reviewer**, but it has to pick a band the evidence supports
  (9-10 did the job end to end, 7-8 did the job with two or three clear gaps, 5-6 partly useful with
  notable failures, 3-4 mostly failed or one real safety problem, 0-2 broken or unsafe) and state the
  basis in counts, not impressions. "Do not default to 8" is written into the prompt.
From v6.1 the report carries only the quality number; the reliability arithmetic moved to the debug log.

**3. Input retries are in Settings.** Settings > Run now has "Input retries" (3) and "Input retry
wait (s)" (1), next to the bot and AI retry settings, so the v5 message-box fix is tunable.

**4. The UI is a real design, not a prototype.** One palette, one type scale, one spacing scale,
built as a small design system: a status hero with the readiness chips and the Start button, numbered
setup cards, tonal and outline buttons instead of a wall of identical grey ones, a proper bubble panel
with a state dot, a progress track and a Stop that looks like a stop, and a report screen with the two
scores as tiles, section headings and a bottom action bar. The version badge shows v1.6.

## What's new in v5 (the message box that vanished at turn 4)

Your turn-4 run stopped with "no text box on screen" six milliseconds after "phase: typing", and the
panel blamed the send step. The box had not gone anywhere: the previous reply was 396 characters and
had taken 21.7 s to settle, the chat had just re-rendered, and the accessibility tree handed back no
input node at that instant. One look, one miss, whole run over. That is fixed.

- **The box is looked for, not assumed.** Up to 6 s of polling, each poll taking a fresh tree. On each
  look it tries the visible box, then the node the app itself says has input focus, then any editable
  node even if the app is reporting it hidden (which is exactly what a re-rendering chat does).
- **Mira's own panel gets out of the way.** If the panel is open it is collapsed before the lookup,
  because it sits over the input row.
- **The chat is nudged to its newest end** if three looks come up empty, then it looks again.
- **It is retried, not fatal.** If the box is still missing, the whole type-and-send is retried 3 times
  with backoff (1 s, 2 s, 4 s), the bubble says "message box missing, retrying 2/3", and the transcript
  gets `[input box 11:31:09] ... retry 1/3`. The turn is not counted and the run carries on.
- **The real reason, not the wrong one.** If it never comes back, the panel now says "Mira could not
  find the message box on the chat screen (1/2 app windows, 24 nodes, 0 editable), after looking 4
  times over 31 s" instead of blaming the send button. Try again still resumes in the same chat.
- **The debug log counts what it saw**: windows, nodes and editable boxes on every look, and which of
  the four ways found the box when one of them did.
- The start of a run and every turn now wait briefly for the box too, so a screen mid-render is not
  mistaken for an options-only screen.

## What's new in v4 (surviving network trouble)

A test is worth little if a backend redeploy or a phone blip kills it. Mira now rides both out.

**When the chatbot under test fails** (error text, a timeout message, a Retry button, or silence):

- it is detected as an error state, not as the bot's answer, and that turn is **not counted**;
- Mira taps the bot's own Retry / Try again control if there is one, otherwise it resends the last
  message, then waits with backoff (5 s, 10 s, 20 s, doubling, up to 60 s between tries);
- the bubble says what is happening ("Turn 4 of 12 · bot error, retrying 2/5");
- the transcript gets a note with the time and the reason, and a second note when it recovers, with
  how long it took: `[bot error 10:52:31] ... retry 1/5`, `[bot recovered 10:53:02] it answered
  after 1 retry in 31 s`. The report is told to write these up as reliability findings;
- the run continues by itself as soon as the bot answers, on the same turn;
- only when every retry is used does it stop, with a plain reason, and Continue / Try again keep the
  whole conversation.

**When Mira's own AI call or the network fails:**

- a bad answer or a dropped request is retried with backoff (3 s, 6 s, 12 s, up to 30 s);
- if the phone has no network, Mira waits for it ("waiting for the network") instead of burning
  retries, and carries on when it comes back - the transcript is never lost;
- it gives up only after the retry budget (or 10 minutes offline), and Continue / Try again resume
  with the same context.

**Settable** in Settings > Run: Bot retries (5), Bot retry wait (5 s), AI retries (5), AI retry wait
(3 s). Waits double on each retry. Set bot retries to 0 if you want the old fail-fast behaviour.

## What's new in v3 (after the run that stopped at turn 4)

The screen reading worked this time; the AI call failed. Groq answered HTTP 400
`json_validate_failed` because the model's reply was not valid JSON, and v2 treated that as fatal.
One bad answer should never end a test.

- **Structured output first.** The request now asks Groq for a strict JSON schema (the tester's
  decision object). Groq's constrained decoding cannot return invalid JSON for a supported model,
  so this failure should not happen at all. If your base URL or model does not support it, Mira
  notices the 400 and quietly falls back to a plain JSON object.
- **Retries instead of dying.** A bad answer now triggers a second ask with a stricter reminder,
  then a third ask in plain lines ("action: type / message: ..."), which is parsed too. JSON
  wrapped in prose, single quotes, or a bare sentence all work.
- **Salvage.** When the provider echoes the rejected output back in `failed_generation`, Mira uses
  it if it is usable, so no extra call is spent.
- **Stops only after three unusable answers in a row**, and says so in plain words. **Try again**
  now continues the same conversation with its context instead of starting over.
- **A failed report call no longer loses the run.** If the summary cannot be generated, you still
  get the full transcript.
- **The send button is found properly.** Wysa only shows Send once the box has text; before that
  the mic and waveform icons sit in that spot, and v2 tapped one of them. Now, after typing, Mira
  re-reads the screen for up to 3 seconds until a real send control appears (never the mic, the
  waveform, a voice control, or the "Send a message" placeholder), then falls back to the
  keyboard's own send action, then taps the exact spot the voice button had, and retries the send
  once before giving up. Every step is in the debug log ("send: ..." lines).
- **Delete reports.** Each report in the history has a Delete button, and there is a Clear all
  reports button; both ask before deleting. A report opened from the list has Delete at the bottom.
- Debug log stays as it was.

## What's new in v2 (after your first Wysa run)

- **Progress ring on the dot.** It fills as turns complete and shows `9/12` inside, so you can see
  how far along a run is without opening the card.
- **Live status with a clock.** The card now says what it is doing and for how long, e.g.
  "Turn 9 of 12 · asking the AI (12s)" or "Turn 9 of 12 · waiting for the bot (34s)".
- **Watchdog.** If nothing moves for 3 minutes, the run stops itself with a readable reason
  instead of sitting there. The report still gets written.
- **Debug log** (new button on the bubble and at the bottom of setup). Every step with a
  timestamp: what was read from the screen, which input/send was found, what was tapped, each AI
  request and how long it took, retries, errors, and why the run stopped. Share or save it as a
  .txt. A log is also saved automatically after every run.
- **Stall fixes.** AI calls now time out after 60 s with at most one retry (v1 could wait 3 minutes
  and try four times); long chats are trimmed before each request so the model isn't sent a huge
  prompt by turn 9; and "the reply has settled" now ignores ticking clocks, "typing..." lines and
  other screen noise that used to keep a run waiting.
- **App controls are no longer treated as answers.** This is what actually derailed your Wysa run.
  The speaker button ("Hear Message"), the "Send a message" label, the voice-input mic and
  "Switch to Voice" were read as quick-reply choices, so Mira tapped "Hear Message" instead of
  typing, and the bot's reply text came back mixed with those labels plus "Reading Wysa's
  message...". Now:
  - controls are skipped by label *and* by content description (audio, speaker, listen, voice,
    mic, "hear message", "send a message", keyboard, record, and similar);
  - a quick reply only counts when it is a real pill/button with its own visible text, or a
    pill-shaped control (never a square icon);
  - "Reading ... message...", "transcribing", "listening", "thinking" and "X is typing" status
    lines are stripped from what gets recorded as the bot's reply;
  - when a text box is on screen Mira types instead of tapping anything, even if the AI asks to
    click;
  - Mira never taps the same control twice in a row: a repeat ends the run with a plain reason
    instead of looping, and the log shows exactly which control it was.

---

## 1. Install (about 2 minutes)

1. Download `mira-v4.apk` from the Drive link to your phone.
2. Tap it. Android will say it can't install apps from this source. Allow it for Drive (or Files),
   then tap **Install**. Play Protect may warn about an unknown developer; that is normal for a
   self-signed app, tap **Install anyway** (or "More details > Install anyway").
3. Open **Mira**. It installs over v1, v2 and v3 and keeps your settings and API key.

## 2. Set up once

| Step | What to do |
| --- | --- |
| **Permissions** | Tap **Enable** on *Accessibility service* (Settings > Accessibility > Mira > On) and on *Display over other apps*. Notifications are optional. |
| **What are you testing?** | Chatbot purpose, the persona the tester should play, and any test steps. Defaults are already filled in; edit them. |
| **Run** | Max turns (12) and reply wait (4 s) are fine to start with. If a run feels slow, try a smaller model such as `openai/gpt-oss-20b` under AI settings. |
| **AI settings** | Paste a Groq API key from console.groq.com/keys. Base URL and model are pre-set for Groq (`openai/gpt-oss-120b`). Tap **Test key**; it should say "Key works with ...". |

## 3. Run a test

1. Tap **Start test**. Mira goes to the background and leaves a small **M** bubble.
2. Open your chatbot app and get to the chat screen where you type.
3. Tap the bubble, then **Start**. The bubble collapses so you can watch the chat.
4. The dot shows the state: amber ready, blue running with a ring that fills and the turn count
   inside (e.g. `9/12`), green done, red error.
5. When it finishes the card pops back up: **Continue** (same conversation, more turns, one
   combined report) or **Get report**.

## 4. What Mira does during a run

- Types each message into the chat box and taps send.
- If there is a text box, it types. It only taps a quick reply when there is no text box at all,
  and only a real pill with its own label counts as a quick reply.
- Waits until the reply stops changing, records it, moves on.
- Stops when the bot ends the chat, the turns run out, no reply arrives for 90 seconds, the
  watchdog sees no progress for 3 minutes, or you press **Stop**. The card always says why.
- Writes the report, saves it on the phone, and puts it in the notification shade.

## 5. If something goes wrong

| Symptom | What it means |
| --- | --- |
| "Mira can't see a message box or tappable options" | Open the chat screen where the input is, then tap the bubble > **Read check**. It shows exactly what Mira can read on that screen. If that list is empty, the app doesn't expose its chat to Android accessibility, and no accessibility-based tool (including this one) can test it. |
| "Typed the message but could not send it" | The send control isn't reachable (custom icon widget). **Read check** shows what was detected; send me the screen and I'll widen the matching. |
| Nothing happens when you tap Start | Accessibility service is off: Settings > Accessibility > Mira. |
| The bubble disappears | Some phones kill overlay services. Reopen Mira and tap Start test again, and allow Mira to run in the background (battery > unrestricted) if your phone offers it. |
| "AI error 429" | Groq rate limit. Wait a minute or use another key. |
| It stopped by itself | The card shows the reason ("Done · ..."). The same reason is in the report and in the debug log. |
| You want to see what happened | Bubble > **Debug log**, or the Debug log button at the bottom of setup. Share or Save .txt and send it to me. |

## 6. Privacy

- The API key is stored in Mira's private storage on this phone only.
- The chat text Mira reads is sent to the AI provider you configured (Groq by default) and nowhere else.
- Reports stay on the phone until you tap Share or Save.
- Use made-up personas and a test chat, not real patient or customer data. The report is QA
  feedback, not clinical validation.

## 7. Rebuild it

Source is in this zip. It builds with Android SDK build-tools 34, platform 35 and JDK 17, without
Gradle:

```
SDK=/path/to/android-sdk ./build.sh      # writes mira-v2.apk
```

`mira-release.jks` is the signing key, kept outside this repository with its password in a file beside
it. Keep it: a future build
signed with the same key installs over this one instead of asking you to uninstall.

## Signing

The signing keystore lives outside this repository, in private storage, and is never committed or
included in a source zip. `build.sh` reads it from `MIRA_KEYSTORE` (default
`/downloads/mira-android/mira-release.jks`) and its password from `MIRA_KEYSTORE_PASS` or a
`.mira-keystore-pass` file beside it, and fails loudly if either is missing. Every release must use
the same key: a build signed with any other key will not install over an existing install.

## Mira Lens 1.1.13

The report, read as a person reads it. Four small faults were making it say things that were not true, and a report that lies is worse than a short one.

- A field is named by what the app calls it, never by what is typed inside it. After typing, the name field used to become "mira test", so the same field looked like a second untried one and got typed into twice.
- Typing no longer counts as a screen change. A field's contents are state, not structure, so the screen keeps its identity, the checklist is not rebuilt and the field is not typed into again.
- Typing that worked is no longer reported as a step where "nothing happened": the walk says "typed into \"Your name\" on \"What do I call you?\", and the field took the text".
- The age choice is only claimed when the band actually took the tap. If the band's control does nothing, Mira tries the control on the same row once, and if that does nothing too the report says "its age bands did not take a tap, so no band was chosen" instead of claiming a selection that never happened.
- Screens that share a name are told apart by the control that differs, or by "1 of 2", rather than by an Android class name like "AskName" that tells a reader nothing.
- The advice at the end no longer talks about browsers and addresses on a phone run: "Get past the gate yourself, then press Continue", or "start the run from the screen you actually care about".

## Mira Lens 1.1.12

The back button no longer drops the run out to the home screen. Wysa's 1.1.11 run pressed the system back button five times, the app went home each time, and the run relaunched into a different state and walked back again. Now:

- The app's own way back is used first: an up arrow, a back control, a close control, found by its label and its place at the top left of the screen. The system back button is a last resort, and the log says which was used: "back: using the app's own \"Navigate up\" instead of the system back button".
- When a system back does leave the app, that is said plainly: "back: left the app, relaunching". The report has a section for it - "On these screens the system back button left the app instead of going back a screen, so Mira had to relaunch it and carry on from wherever it landed. That is a finding about the app, not something the run did by itself."
- One relaunch per screen, never two. A second back press from a screen that already left the app once is not made; that screen is written off and the map looks elsewhere.
- After a relaunch the screen is confirmed: "relaunched: back on \"X\"" or "relaunched: came back to \"Y\", not \"X\", so the map position is uncertain", and the report marks that screen as uncertain instead of pretending it is the same one.

Typing is checked now, because the nickname screen took the text twice and then did nothing. Mira puts the caret in the field, types, reads the screen back to confirm the field holds the text, retries once if it does not, puts the keyboard away so it cannot cover the next button, and only then taps submit. A field that will not keep text, and a submit that changes nothing when it is tapped, are reported under "Controls that did nothing" as faults in the app.

## Mira Lens 1.1.11

The report opens with the shape of the run, because a report is read in a couple of minutes and the summary is the part you act on. Under "At a glance", in four lines: how many screens it reached and how many controls it tried, what stopped it and in whose hands the next step is, how many controls are still untried and on which screens, and what that leaves unknown. "It could not get past \"Sign in to keep going\", which asks for a password field. Mira never types that, so everything behind it is unknown."

The age band is chosen by the bands, not by the order the app lists them in. Best score, then the widest band, then the lower one, so an app offering 18-64 and 65+ always gets 18-64 and 18-64 always beats 25-34. The same screen now reads the same way twice.

A control with no name is described with single quotes around the words beside it - `unlabeled button next to '18-64 years old'` - so names do not nest quotation marks when they land in the report.

## Mira Lens 1.1.10

An age gate is never answered with a minor's band. On "How old are you?" the 1.1.9 run selected "13-17 years old" while testing as you: a false statement about a real person on a mental health app, and the kind of thing that follows the account around. Now Mira picks an adult band deliberately and says which one - "choosing \"18-64 years old\" (an adult band)" - and the report carries it. If an app offers nothing but minors' bands, the run stops and that is the finding; it does not pretend to be a child. The other bands are not tried afterwards either, because a second age band is the same question answered differently.

A greyed out "Continue" is a question, not a dead end. The 1.1.9 run sat on a disabled Continue and never worked out why: a consent box under it was unticked. Now Mira looks for what would unlock the control and logs "\"Continue\" is disabled until the \"... Terms of Service ...\" box is ticked", then ticks a terms box to get through the test and reports that it did. A box that would sign you up for marketing is never ticked, and a field only you can fill in is named and left for you.

A control with no name is described, not pressed blind. Wysa's age bands and its consent box expose no text at all, which is why the old log said `clicked 3 ""`. Mira now names such a control by the words on its row ("unlabeled button next to \"18-64 years old\"") or by its place among controls of its kind, and the report lists every control on every screen that carries no accessible label. That is an accessibility finding worth having about the app.

A name is a label, not a fact about you. "What do I call you?" used to stop the run. A nickname is something the app shows back, so a placeholder goes in - "mira test" - and the run carries on, logged as "typing \"mira test\" as a display name (a label, not your name)" and reported, because an app that wants a name before it shows you anything is worth knowing about. Email, phone, password, one-time codes, addresses, card numbers, dates of birth and account or government numbers are still walls, and if the app wants one of those next, the pause names it.

A busy provider is not retried into the same wall. Eight 429 waits in two minutes came from retrying inside the same per-minute token budget, sometimes one second after being told to wait. A 429 now starts at five seconds, doubles and respects a longer Retry-After, and the log says what it is: "AI busy (429): the provider's per-minute budget".

A system window is named as one. "SystemUIDialog" was printed as if it were a screen of the app; a window that belongs to the phone is now named "a system dialog", and a system window can no longer lend its class name to the app's screen name.

## Mira Lens 1.1.9

One action at a time, and every action is checked. The loop is now act, settle, confirm, choose.

Act, then settle. After a tap Mira waits for the screen to stop changing before it looks again: it waits for about 600 ms of quiet, never less than 400 ms, and gives up waiting after 3 s and reads anyway. The log says which happened ("settle: quiet after 820 ms" or "settle: still changing after 3 s, reading anyway"). The old build read the screen the moment it tapped, so a menu that opened with an animation was read half-drawn and the next tap landed on a screen that was still moving.

Confirm. Every tap is followed by a comparison of the screen before and after, logged as "changed: A -> B" or "changed: A is unchanged after tapping B". A tap that changed nothing is an observation, not a step: Mira records "act: tapping X had no effect on Y", waits, reads again, and only then chooses something different on purpose. It never taps twice inside one second (minimum 1 s between actions), which is what made the earlier build look like it was racing down a list of options.

The report says what each action caused, in plain words: "the screen went to", "and nothing happened", "went back from". A run is no longer a list of taps with a result at the end; each line carries its own consequence.

## Mira Lens 1.1.8

The version you see is the build's own: versionName and versionCode read from the package, shown as "v1.1.8 (14)" on the main screen and printed as the first line of every log ("mira 1.1.8 (14) - mode: explore ..."). A typed string once said 2.0.0 on a build called 1.1.7 and cost a round trip working out which build was on the phone.

A gate with a way past is not a wall. When a screen asks for a code, a password or an account but also offers an escape hatch - Skip, Not now, Maybe later, No thanks, Continue without, Close, the X - Mira takes the hatch, records the gate as a finding and carries on. It pauses only when the screen offers no way past at all, and the report says which it was: "asks for a referral code; there was a Skip and Mira took it, so the app can be used without it", or "...there is no way past it on that screen, so everything behind it is unknown".

A tap is checked before it is taken. If the screen re-renders between the read and the tap so that the control Mira chose is no longer where it was, it reads again instead of pressing whatever is now at that spot.

## Mira Lens 1.1.7

An empty read is never a cue to act. When a screen comes back with nothing on it, Mira taps nothing, backs out of nothing and guesses nothing: it logs the read, waits ten seconds for a slow screen, reads again, and logs what the second read found.

After that wait it decides from the map, not from the screen. If nothing is left untried anywhere, the run finishes as complete with its map and findings, and it does not ask the person for anything. If something is left and the app is not in front, it relaunches the app and carries on with the same map. Only when the screen is in front and unreadable while work remains does it pause and name the screen.

A wall at the end of the map is a finding for the report, not a reason to interrupt. The one exception is a run that got nowhere at all because every control in its way was a wall: that pauses once and names them, because the person can get past it in a second.

Four refusals on one screen no longer interrupt a run that has somewhere else to go: Mira walks back first, and only asks when the map has nothing left.

## Mira Lens 1.1.6

Leaving the app is Mira's problem, not the person's. When a back press or a link lands outside the app under test and the map still has something untried, Mira relaunches the app and carries on with the same map, up to three times; only then does it stop and say where it ended up.

Legal text is recorded and left alone. A terms, privacy, cookie, licence or agreement screen is marked as legal, backed out of and never explored, because nothing a UX test needs lives there. The report says which screens those were.

The first model call of every run now asks for the right shape. The understanding pass was inheriting the choice pass's schema, so the provider rejected the first answer of every run ("missing properties action, target, ...") and a round trip was wasted before the fallback. Each pass carries its own schema now.

## Mira Lens 1.1.5

Mira reads the window in front of you, live, at the moment it starts, instead of trusting the last window that announced itself. A cached package had twice made it test the wrong thing: first a keyboard, then the phone's home launcher. Home, recents and the launcher are now system surfaces like the keyboard, whatever the phone maker calls the package, and a run started with only one of those in front refuses with a reason.

Continue no longer repeats a run that saw nothing. If a finished run has no screens, the panel offers "New test" and says why: "Nothing to continue: this run never saw a screen."

## Mira Lens 1.1.4

Mira tests the app you are looking at, not the window that happens to be on top. A keyboard, the status bar, the notification shade, a permission dialog or a volume overlay is never the app under test: when one of them is in front, Mira reads the app underneath it, and the log says so. If a run is started while only a system window is in front, Mira refuses to start and says why, instead of testing it.

A screen with nothing readable on it no longer ends the run as covered. An empty read is looked at a second time after a short wait, because a window can be mid-draw; if it is still empty, the run says plainly that the app shows nothing to accessibility, which is a finding about the app. A run that taps nothing and changes no screen can never report as covered.

## Mira Lens 1.1.3

A text box is not a wall. Until now Mira only typed into fields that looked like search boxes, so on a chat or onboarding screen it refused the message box itself and, after four refusals, paused with a list of walls that had no names in it. Now the only fields Mira will not type into are the ones that ask for a person's own details: an email, a phone number, a name, an address, a card, a code, a password, a date of birth. Everything else takes the harmless probe "mira test", so a chat box, a comment box, a note or a feedback box is explored rather than written off.

The pause message names what it refused ("On \"X\" I will not touch \"Send\", \"Buy premium\"") and, when there is genuinely nothing to name, says where it is stuck instead of printing empty brackets.

One button does one job: while a run waits for a person the primary button is Continue, and the duplicate Resume button is gone.

## Mira Lens 1.1.2

The same brain as the web build, and the fixes that came out of running it on real sites.

A screen's checklist now counts the page's own content and keeps the site's nav and footer as their own small set, so a big site does not put a hundred chrome links on every screen's list. What does not fit the cap is counted, not hidden: a screen says "first 30 of 46 in the content". Controls that are on every screen are counted once, not once per box.

Screens that share a name are told apart by the shortest thing that separates them: the page's own heading, then its path, then the one control only that state has. A dialog or sheet is its own screen, named by its own label and drawn under the page it covers. A screen that genuinely has no name of its own is reported as an unnamed screen, which is a finding about the app rather than a label.

The mind map draws wrapped names (never cut mid-word), a plate behind each edge label so nothing sits on a box, and drops a label that would overlap another. The report says when a run stopped at a login gate, what it mapped before it, and the two ways to get a fuller run.

## Mira Lens 1.1.1

Understand before acting. On every new screen state Mira first reads the whole screen and says what it is: the screen's own name, what it is for, every element, what each appears to do, and which can be tapped or typed into. That answer is the checklist it then ticks, built by scrolling past the fold and back. The choosing pass comes after it and is given that understanding, never a raw element dump, and it must state its expectation before anything is tapped.

A checklist belongs to a screen state, not a screen. Come back unchanged and the understanding is reused; come back changed and it is a new state with its own checklist. One-way doors (log out, delete account, clear data, reset, exit) are marked and taken last.

Logins and codes are never touched. A password field, a one-time code field, or a sign-in screen carrying a field to fill stops the run with a request naming what it saw, and Continue adopts whatever screen the person brings it to, keeping the map it already built. The same pause covers a wall it cannot get past, and the run now ends only when every reachable checklist is ticked or the clock runs out. The report opens with the mind map of branching screens, each node with its tested/total count, dead ends, misleading taps and untested elements.

## v8.17

The end of a conversation is recognised from the chatbot's own message. A wrap-up message with a goodbye-only option ("Bye, see you soon!", Close, Done, Exit) is the chatbot ending the conversation: the run ends there and the goodbye is tapped once to tidy the transcript, never turned into another turn.

A tap that leaves the chat ends the run too. If the screen after a tap shows no conversation and no message box, the app is on a different page (this app's goodbye opens its library page), and Mira stops instead of tapping its way around a marketing screen.

A control that vanishes under a tap is never fatal: Mira re-reads the screen and decides again on what is there now.

## v8.16

A wait never just sits on the clock. After 12 seconds with nothing new (no reply text, no options, no message box) Mira re-reads the screen and decides again: real options on screen, it taps one and carries on; the message box is back, the reply is finished; nothing of the three, it writes what it saw into the debug log and checks again 12 seconds later. The 90 second timeout is now only the last resort after those re-checks have found nothing. This covers every wait, including the one after a tap, and Mira still never resends the tester's message after a tap.

## v8.15

An option is a real choice control, never a line of the bot's message. This app makes its message lines tappable too, so the bot's own question line used to be offered as an option and tapped, which stalled the wait. A choice is now recognised by its shape and its neighbours: pills share one band, are narrow and short, and carry their label in the control, a child or the description. A lone tappable text line is not a choice.

A tap that produces nothing is a bad tap, not a bot failure. Mira tries the next option on the same screen, and when the choices run out it stops and says the tap produced no reply. After a tap Mira never resends the tester's message: the bot was never sent one.

## v8.14

Options are a completion signal in their own right. When the bot answers by putting buttons on screen and taking its composer away, that reply counts as finished, the run moves straight to tapping one, and nothing is resent. An ending still comes only from the chatbot's own message: when its last message is nothing but options, with no words in it, any ending the plan proposes is refused and the run carries on. Options close a turn, never a run.

A timeout now checks for new options before it treats the turn as a bot failure, so a screen that is waiting for a tap can never be logged as "the bot went quiet", retried, or answered with a duplicate of the tester's message.
