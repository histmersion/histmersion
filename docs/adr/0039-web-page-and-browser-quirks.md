# 0039. The web page meets each browser's quirks in one place, and the browser tests name what an engine cannot measure

- Status: accepted
- Date: 2026-11-29

## Context

The page is Scala.js (Laminar) with a vendored MapLibre GL JS drawing the map in WebGL. Browsers differ in how they
report the GPU, how many context kinds a canvas allows, which warnings they print and in what order they fire events.
The browser tests run in Chromium by default and in Firefox, which lacks the Chrome DevTools Protocol.

## Decision

**MapLibre on the page**
- MapLibre GL JS is ES modules only. `web/index.html` imports it before the application's script (module scripts run in
  order) and puts it on `window.maplibregl`; the Scala.js facade reads that global, so the application's bundle has no
  import a test runner would have to resolve. The facade declares only what the application uses.
- The page follows the map container's size itself (from the map view's resize observer) and switches MapLibre's own
  observer off (`trackResize = false`): MapLibre resized a second time, 50 ms later, and sent every move event again.
- A fetch cut short by leaving the page (Firefox answers `NetworkError` before `pagehide`) or by a newer choice is no
  failure: it is asked once more a moment later and reported only when that fails too.

**What the browser can draw** (`Capabilities`, `MapLibreEngine`)
- A browser whose WebGL is rasterised on the CPU (SwiftShader, llvmpipe…) breaks the interaction budgets, so the page
  draws its cheapest map there.
- The renderer name: `RENDERER` names the GPU in Firefox (which warns that the debug extension is going away); Chromium
  and Safari answer a generic name there and the GPU only through the debug extension, which is asked when the plain
  name hides the GPU.
- A canvas gives one kind of context, so WebGL 1 is asked of another canvas than WebGL 2.
- The probe's context is left to the garbage collector: losing it on purpose makes Firefox warn.

**Page behaviour**
- A chip's suggestion is a plain text node: Laminar escapes it, so it is never HTML-escaped first (that showed `&amp;`
  literally).
- On a phone the drawer takes an Escape before the window's handler (which runs after, on `window`), unless a panel
  opened inside the drawer (the map options) is open: that Escape is the panel's alone.
- A shared test runs on the JVM and under Scala.js (`LpfTimeSuite`), so a regex the JS backend cannot compile (a
  look-behind) fails there rather than in the browser.

**The browser tests** (`modules/web/test/`)
- `HISTMERSION_TEST_BROWSER` chooses Chromium (the default) or Firefox. Chromium runs on the GPU on macOS (Metal)
  unless `HISTMERSION_TEST_GPU=0` (its software rasteriser, the map's no-GPU path); without a GPU the regressions of the
  GPU path tell their pages a GPU renderer, so that path is tested too, drawn by the CPU. Firefox draws WebGL as it
  would for a person.
- Firefox has no mobile emulation: a narrow viewport with touch is its phone. It has no CDP: touch drags use the real
  mouse (real pointer events, which pointer capture needs), and the heap, listener count, layout-object count and
  forced garbage collection are answered as `null`. Only those figures are skipped, only in Firefox; any other missing
  figure fails, and in Chromium every figure is required.
- Firefox has no Long Tasks API: a 10 ms timer that arrives more than 50 ms late stands in for a long task (the same
  threshold, measured from outside the task). Zooms with the map still measure 52–60 ms there at 1920×1080, so the
  budget holds that animation adds no long task of its own: within 50 ms, or within 20 ms of the same zooms held still.
- The frame period is never shorter than 60 Hz's: the budgets are set for 60 frames a second, and a browser painting
  headless at 120 Hz (Firefox) would otherwise count a 60 Hz frame as dropped.
- Waiting for quiet is our own: Playwright's `networkidle` is a load state, never waited for again once reached. A
  request that has had its response for 5 s counts as finished, since a cancelled one is not always reported.
- A test hovers a marker only when it stands still (the same element at the same place for 400 ms, the map not moving,
  the list not loading): the hover card waits 180 ms of rest, and a marker moved or redrawn in that time drops its
  pending card, while a pointer that does not move sends no second `mouseover` (#2705).

## Consequences

- A browser that hides its GPU or rasterises WebGL in software gets a map it can draw within the budgets.
- A budget figure missing in Firefox is expected for the CDP-only figures and a failure for every other.

## Code

`modules/web/index.html`, `modules/web/src/main/scala/com/histmersion/web/map/maplibre/` (`MapLibre`, `MapLibreEngine`,
`MapLibreSurface`), `modules/web/.../web/map/Capabilities.scala`, `modules/web/.../web/ChipInput.scala`,
`modules/web/.../web/MobileChrome.scala`, `modules/api/src/test/.../api/LpfTimeSuite.scala`, `modules/web/test/`
(`engine.mjs`, `browser.test.mjs`, `perf-lib.mjs`, `perf.test.mjs`).
