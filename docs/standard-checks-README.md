# Standard checks, per screen type

`standard-checks.tsv` is the checklist a Lens run would be measured against: one check per line, the screen
type it applies to, what counts as passing, and the public standard it comes from with a link.

Nothing here is invented. Every line points at a clause of a published standard:

- **WCAG 2.2** (W3C) for the accessibility and form checks - https://www.w3.org/TR/WCAG22/
- **Android core app quality guidelines** (Google) for behaviour a person expects of any Android app -
  https://developer.android.com/docs/quality-guidelines/core-app-quality
- **Android runtime permissions** (Google) for when and how a permission is asked -
  https://developer.android.com/training/permissions/requesting
- **OWASP MASVS** for the security checks - https://mas.owasp.org/MASVS/
- **Nielsen's ten usability heuristics** for the UX checks -
  https://www.nngroup.com/articles/ten-usability-heuristics/

## Columns

| column | meaning |
| --- | --- |
| `id` | stable id, `SCREEN-##`; the report cites it so a check can be looked up |
| `screen_type` | `any`, `onboarding`, `forms`, `lists`, `checkout`, `settings`, `error`, `empty`, `permissions`, `offline`, `security` |
| `check` | the check in one sentence, in the words a person would use |
| `passes_when` | what has to be true on the screen for it to pass |
| `standard` | the clause it comes from |
| `link` | the public source |

## What is deliberately not in here

A check is only included when a run can decide it from what accessibility exposes: the text, the role, the
label, whether a control is clickable, editable, enabled or visible, its bounds, and whether the screen changed.
That rules out, on purpose:

- **Colour contrast** (WCAG 1.4.3, 1.4.11). It needs the rendered pixels, which an accessibility-driven run
  does not have. It belongs in a later version that samples a screenshot; putting it in now would mean claiming
  a measurement the app cannot make.
- **Anything that needs a rooted device or a real payment.** The owner's phone is not a test lab.
- **Performance timings** (cold start, frame drops). Those need instrumentation, not a screen reader.

Touch target size (ANY-03) is included because bounds come through the accessibility tree; the check converts
pixels to dp with the screen density the service reports.

## How a run would use it

Every screen the run reaches is classified into a screen type, then each check for that type is marked one of
three ways:

- **passes** - the condition in `passes_when` held on that screen;
- **fails** - the screen was reached and the condition did not hold, with the evidence quoted;
- **untested** - the screen was never reached, or the check needs something the run did not do.

"Untested" is a first-class result. A report that says "9 of 14 checks untested because the flow stopped at
sign-in" is worth more than one that quietly scores 100 percent on the five it managed.
