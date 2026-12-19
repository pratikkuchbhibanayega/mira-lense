# Mira Lens for the web

The same brain as the Android app, driven against a real web page at a phone size.

- `build.sh` compiles the map, audit and core packages **out of the Android tree** (`../java/com/mira/tester`)
  plus the five web files here. Nothing is copied, so the two builds cannot drift apart.
- `driver/driver.mjs` is the hands: headless Chrome through Playwright at 390x844, mobile user agent, touch.
  It reads the page into named elements, taps by index, types, scrolls, goes back, screenshots.
- `java/com/mira/web/WebAppUi.java` implements the same `AppUi` the phone implements with the accessibility
  service. Above it, nothing knows the difference between a phone screen and a web page.
- `WebRun` is one headless run from the command line. `WebPanel` is the browser panel: Start, live view, log,
  Continue, report.

Two things are web-specific by design:

- **The site is the app.** The registrable domain is the boundary, exactly as the package name is on the
  phone, so a link to another domain ends the run as leaving the product instead of wandering the internet.
- **A screen state is keyed on address, page title and the controls on it**, not on element ordinals, because
  live pages rewrite text constantly and a ticking counter must not look like a new screen.

Run it:

```
npm i playwright-core        # or point MIRA_CHROME at an installed Chrome
node driver/driver.mjs &     # port 7777
./build.sh
java -cp out com.mira.web.WebPanel 8099     # panel at http://127.0.0.1:8099
# or one headless run:
java -cp out com.mira.web.WebRun https://example.com 5 /tmp/mira-web/runs 40
```

With no `MIRA_KEY` in the environment the model passes are answered by a deterministic stand-in, which proves
the machinery and nothing about the model's judgement. Every log and report says which one was used.
