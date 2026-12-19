# "Did the app finish?" as a measurement, not an opinion

Today a scripted run ends by asking the model: does this screen show that the flow finished? That is the one
place in an otherwise measured product where the answer is an opinion, and it is the place a demo will get
caught. This note is what a measurement would look like instead.

## 1. An expectation settles it, and nothing else should be allowed to

If the last line of the script is `expect Your order is confirmed`, the answer is a comparison: those words are
on the screen or they are not. No model, no judgement, and the report can quote the screen text next to the
expectation so the reader checks it themselves.

So the format should end with an expectation, and the app should say so where he writes the steps: "finish with
a line that says what you should see". A script with no expectation at the end is not a failure - it is a run
that cannot claim a pass, and the report should say exactly that.

## 2. Without an expectation, three separate measurements, never merged

Each of these is a fact about the run, and each is worth more on its own than a single "done":

| measurement | how it is decided | what it proves |
| --- | --- | --- |
| every step landed | for each step, its own effect was observed: the screen changed, or the field kept the text | the actions the person asked for were carried out |
| the last screen is terminal | it has no forward control: no Continue, Next, Submit, Pay, Save, Done, and no control that leads further into the flow | the app is not waiting for the next thing |
| the last screen says it finished | its text contains a word from a short published list: confirmed, placed, sent, received, thank you, booked, complete, or a reference-number pattern | the app itself claims completion |

The third is a lexicon, not a judgement, and the report should print the words it matched, so the reader can
disagree with the list rather than with a score. A screen that says "Order confirmed" over a broken basket still
passes the third measurement - which is exactly why the three are reported separately and never collapsed into
"the app finished".

## 3. What to delete

The model call at the end of a scripted run. It is the only step in the product whose answer cannot be checked
against something on the screen, and the three measurements above cover the same ground with evidence attached.

## 4. What this does not solve

- An app that uses none of the completion words, and shows no forward control, reads as "terminal but silent":
  honest, and rare enough to live with.
- The lexicon is English only, and needs to be a file he can extend rather than a string in the code.
- "Terminal" by structure can be wrong on a screen that is simply stuck. The step measurements above it will
  usually show that, which is why they sit first in the report.
