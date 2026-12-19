# v8.5 theme postmortem

v8.5 added a Soft/Blue theme switch. On Pratik's phone the Soft theme drew hard-edged translucent panes over the setup page instead of a soft bloom, and the cards underneath washed grey. He asked to roll back to blue only. v8.6 removes the theme work completely: no switch, no pref, no soft drawing code, no leftover overlay.

## What broke

The bloom was drawn by painting a radial gradient and two elliptical crests into an offscreen bitmap a quarter of the final size, box-blurring it twice, then drawing that bitmap scaled up into a view. Three things about Android's canvas were never exercised by anything before shipping:

1. **Gradient radius versus bitmap bounds.** Outside its radius a radial gradient clamps to its last colour. If the radius is smaller than the bitmap, the bitmap's own rectangle becomes visible as a translucent pane with straight edges and corners. That is the shape in his screenshot.
2. **Several shapes in one bitmap.** The crest ellipse and the sheen were painted into the same bitmap, so their rectangular bounds stacked on the first one instead of blending into one falloff.
3. **Card shadows drawn the same way.** SoftShape built depth from stacks of offset rounded rects with alpha. That composites differently at real pixel density than it does in a small preview, and combined with `clipChildren(false)` it let layers escape their parent's bounds.

## Why the mock and the build disagreed

The approved look came from a Python twin (`/tmp/prev/twin.py`, Pillow) that re-implemented the same maths and wrote a PNG. It proved the numbers were right. It did not prove the Android code drew them: different rasteriser, different alpha compositing, different bitmap scaling filter, no hardware layer, no view clipping, no real density. A twin is a way to check a spec, not a way to check the renderer.

Then the build was never rendered. There is no device or emulator in this environment, so v8.5 went from "compiles, 315 tests pass" straight to his phone. Every one of those tests asserted values (token sets, contrast ratios, which theme owns which colour). None of them drew a pixel, and the failures were all in pixels.

The soft theme also changed the layout tree in ways only visible at runtime: `clipChildren(false)` so shadows could escape their parents, and a second overlay window for the panel bloom. That class of change is outside what a numeric test can cover.

## If this is ever revisited

- Render the real Android drawing code before shipping, and compare that image. A hand-written twin is not evidence about the app.
- Draw the bloom as a single RadialGradient with a transparent outer stop, sized to the view and clamped to the view's own bounds, with no offscreen bitmap, so no rectangular edge can exist.
- Keep the crest inside the same shader; never paint a second ellipse into the same bitmap and scale it.
- Never turn off clipChildren for shadows. Draw depth inside the view's own padding.
- Anything that changes pixels needs a device or emulator in the loop. If there is none, say so before shipping rather than after.
