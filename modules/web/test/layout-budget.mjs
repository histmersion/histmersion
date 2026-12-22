import assert from "node:assert/strict";

export const layoutGestures = {
  filters: { open: '[aria-label="Filters"]', shown: ".drawer-filters.is-open", back: 1 },
  tools: { open: '[aria-label="Map and layers"]', shown: ".drawer-maptools.is-open", back: 1 },
  timeline: { open: '[aria-label="Timeline"]', shown: ".explore-grid.timeline-open", back: 1 },
  sheet: { open: ".sheet-handle", shown: ".explore-sidebar.sheet-half", back: 2 },
};

export const measureLayoutGestures = async (page, { maximumMs, rounds = 10, asserted = Object.keys(layoutGestures) }) => {
  assert.ok(await page.locator(".shell.is-phone").count(), "the layout budget runs at a phone's width");
  await page.waitForLoadState("networkidle");
  const figures = {};
  for (const [name, gesture] of Object.entries(layoutGestures)) {
    const samples = await page.evaluate(async ({ gesture, rounds }) => {
      const frame = () => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
      const taken = [];
      for (let round = -1; round < rounds; round++) {
        const control = document.querySelector(gesture.open);
        if (!control) throw new Error(`no control ${gesture.open}`);
        const start = performance.now();
        control.click();
        await frame();
        if (!document.querySelector(gesture.shown)) throw new Error(`${gesture.open} did not show ${gesture.shown}`);
        if (round >= 0) taken.push(performance.now() - start);
        for (let step = 0; step < gesture.back; step++) control.click();
        await frame();
      }
      return taken;
    }, { gesture, rounds });
    figures[name] = Math.max(...samples);
  }
  for (const name of asserted)
    assert.ok(figures[name] <= maximumMs, `${name} took ${figures[name].toFixed(1)} ms, above ${maximumMs} ms`);
  return figures;
};
