import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { writeFileSync } from 'node:fs';
import { engineName, isChromium, launch, renderMode, wantsGpu } from './engine.mjs';
import { cpuThrottle, inputToUpdate, memory, newPerfPage, quiet } from './perf-lib.mjs';
import * as paths from './perf-paths.mjs';
import { eventsIn, routeFixtures, routeFullLoad } from './perf-fixtures.mjs';
import { soak } from './perf-soak.mjs';
import { routeLibrary } from './library-fixtures.mjs';

const baseURL = process.env.HISTMERSION_SERVER_URL;
assert.ok(baseURL, 'Set HISTMERSION_SERVER_URL to the test server');
const origin = new URL(baseURL).origin;
const report = !!process.env.HISTMERSION_PERF_REPORT;
const rounds = Number(process.env.HISTMERSION_SOAK_ROUNDS || 100);

const INPUT = 100;
const BUDGETS = {
  firstRender: { mapMs: 1500, markersMs: 2000, listMs: 2000, longTaskMax: 200 },
  memoryAfterLoad: { heapMB: 45, listeners: 1200 },
  mapPan: { inputP95: INPUT, longTaskMax: 150, droppedPct: 15 },
  timelineDrag: { inputP95: INPUT, longTaskMax: 150, droppedPct: 15, releaseToListMs: 600 },
  hoverCards: { shownMax: INPUT, filledMax: INPUT, warmMax: INPUT },
  filterTyping: { keyP95: INPUT, keyMax: 150, suggestMs: 400, previewToListMs: 250 },
  articleOpen: { windowMs: INPUT, contentMs: 300 },
  rangeAreas: { drawnMs: 3000, 'load.longTaskMax': 200, 'drag.inputP95': INPUT, 'drag.droppedPct': 15 },
  memoryRangeAreas: { heapMB: 110 },
  eventLayer: { drawnMs: 2500, longTaskMax: 200, 'pan.inputP95': 200, 'pan.longTaskMax': 250, 'pan.droppedPct': 12,
    'zoom.longTaskMax': 150, 'zoom.droppedPct': 8 },
  memoryEventLayer: { heapMB: 75, nodes: 12000, listeners: 2000 },
  readableMap: { drawnMs: 4000, longTaskMax: 200, 'pan.inputP95': INPUT, 'pan.longTaskMax': 150, 'pan.droppedPct': 15,
    'zoom.longTaskMax': 150, 'zoom.droppedPct': 15, 'options.inputP95': INPUT, 'options.longTaskMax': 150 },
  memoryReadableMap: { heapMB: 110 },
  physicalMap: { drawnMs: 4000, longTaskMax: 200, 'pan.inputP95': INPUT, 'pan.longTaskMax': 150, 'pan.droppedPct': 15,
    'zoom.longTaskMax': 150, 'zoom.droppedPct': 15, 'options.inputP95': INPUT, 'options.longTaskMax': 150 },
  memoryPhysicalMap: { heapMB: 110 },
  eventLayerSoftware: { drawnMs: 2500, longTaskMax: 200, 'pan.inputP95': 200, 'pan.longTaskMax': 250, 'zoom.longTaskMax': 150 },
  readableMapSoftware: { drawnMs: 4000, longTaskMax: 200, 'pan.inputP95': INPUT, 'pan.longTaskMax': 150,
    'zoom.longTaskMax': 150, 'options.inputP95': INPUT, 'options.longTaskMax': 150 },
  physicalMapSoftware: { drawnMs: 4000, longTaskMax: 200, 'pan.inputP95': INPUT, 'pan.longTaskMax': 150,
    'zoom.longTaskMax': 150, 'options.inputP95': INPUT, 'options.longTaskMax': 150 },
  playback: { longTaskMax: 150, droppedPct: 15, findingsRequestsPerSecond: 1, outlineUploadsPerSecond: 6,
    stillFramesPct: 60 },
  clusterZoom: { notAnimated: 0, longTaskMax: 50, droppedPct: 15 },
  fullLoadZoom: { longTaskMax: 50, droppedPct: 15 },
  library: { clickMs: INPUT, keyMs: INPUT, pageMs: INPUT, rows: 50 },
  soak: { heapMB: 6, nodes: 150, listeners: 20, mapMarkers: 0 },
};

let browser;
const recordTo = process.env.HISTMERSION_BUDGETS_RECORD;
const recorded = {};
const seen = {};

before(async () => {
  browser = await launch();
  console.log(`# budgets: CPU ${cpuThrottle() > 1 ? `throttled ${cpuThrottle()}×` : 'at full speed'}`);
  if (recordTo) console.log(`# budgets: recorded to ${recordTo}, none held here (compared with the merge base: budgets-compare.mjs)`);
  else await renderMode(browser, 'budgets');
});
after(async () => {
  await browser?.close();
  if (recordTo) writeFileSync(recordTo, JSON.stringify(recorded, null, 1));
});

/** The figures an engine cannot measure from a page (engine.mjs): Firefox has no CDP, so no heap, no
  * listener count and no layout-object count. Only these are skipped, only there; any other missing figure
  * fails, and in Chromium every figure is required. */
const UNMEASURABLE = isChromium ? new Set() : new Set(['heapMB', 'heapTotalMB', 'listeners', 'layoutObjects']);

const get = (o, path) => path.split('.').reduce((v, k) => v?.[k], o);

function within(name, measured, budget = BUDGETS[name]) {
  if (report) console.log(`# ${name} ${JSON.stringify(measured)}`);
  if (recordTo) {
    seen[name] = (seen[name] ?? 0) + 1;
    const as = seen[name] === 1 ? name : `${name}#${seen[name]}`;
    for (const k of Object.keys(budget)) recorded[`${as}.${k}`] = get(measured, k) ?? null;
    return;
  }
  for (const [k, max] of Object.entries(budget)) {
    const v = get(measured, k);
    if (v === null && UNMEASURABLE.has(k.split('.').at(-1))) { if (report) console.log(`# ${name}.${k}: not measurable in ${engineName}`); continue; }
    assert.equal(typeof v, 'number', `${name}.${k} was measured (${JSON.stringify(measured)})`);
    assert.ok(v <= max, `${name}.${k} = ${v}, over its budget of ${max} (${JSON.stringify(measured)})`);
  }
}

async function withPerfPage(run, viewport, { source = 'online' } = {}) {
  const s = await newPerfPage(browser, origin, viewport, { source });
  try {
    await routeFixtures(s.page);
    await s.page.goto(baseURL);
    await s.page.evaluate(() => localStorage.clear());
    await run(s);
    assert.deepEqual(s.errors, [], 'application JavaScript errors');
    assert.deepEqual(s.blocked, [], 'requests that would write');
  } finally {
    await s.context.close();
  }
}

test('budgets: first render, map pan, timeline drag, hover cards, filter typing, article open', async () => {
  await withPerfPage(async ({ page, cdp }) => {
    const first = await paths.firstRender(page, baseURL);
    if (report) console.log(`# browser ${JSON.stringify(await page.evaluate(() => ({ version: navigator.userAgent,
      cores: navigator.hardwareConcurrency, map: window.histmersionMap.capabilities() })))}`);
    within('firstRender', first);
    await quiet(page);
    within('memoryAfterLoad', await memory(page, cdp));
    within('mapPan', await paths.mapPan(page));
    within('timelineDrag', await paths.timelineDrag(page, -3500, -500));
    within('hoverCards', await paths.hoverCards(page));
    within('filterTyping', await paths.filterTyping(page, 'bronze age', 'b'));
    within('articleOpen', await paths.articleOpen(page, baseURL));
  });
});

test('budgets: the boundaries over a whole range (1 600 shapes) load and drag without long stalls', async () => {
  await withPerfPage(async ({ page, cdp }) => {
    within('rangeAreas', await paths.rangeAreas(page, baseURL, -3000, 2000));
    const m = await memory(page, cdp);
    within('memoryRangeAreas', m);
    const geo = m.caches['places.geo'];
    assert.ok(geo.entries <= geo.maxEntries && (geo.weight <= geo.maxWeight || geo.entries === 1), JSON.stringify(geo));
  });
});

test('budgets: the events layer draws 2 400 markers, pans and zooms smoothly', async () => {
  await withPerfPage(async ({ page, cdp }) => {
    const measured = await paths.eventLayer(page, baseURL, -3500, 1500, { atLeast: 2000, runs: 3 });
    const software = await page.evaluate(() => window.histmersionMap.capabilities().software);
    within(software ? 'eventLayerSoftware' : 'eventLayer', measured);
    within('memoryEventLayer', await memory(page, cdp));
  });
});

for (const [style, name] of [['readable', 'Readable'], ['physical', 'Physical']]) {
  test(`budgets: ${name} with the full overlay load draws, pans and zooms within the pan's budget`, async t => {
    const status = await (await fetch(new URL('/api/basemap', baseURL))).json();
    if (!status.available) { t.skip('the test server has no extract (HISTMERSION_BASEMAP_DIR=modules/web/test/fixtures/basemap)'); return; }
    await withPerfPage(async ({ page, cdp }) => {
      const m = await paths.vectorMap(page, baseURL, style);
      assert.ok(m.points >= 400 && m.shapes >= 1000, `the full load: ${m.points} points, ${m.shapes} shapes`);
      const software = await page.evaluate(() => window.histmersionMap.capabilities().software);
      assert.equal(software, !wantsGpu(), `the map took the ${software ? 'software' : 'GPU'} path`);
      within(software ? `${style}MapSoftware` : `${style}Map`, m);
      within(`memory${name}Map`, await memory(page, cdp));
    }, undefined, { source: 'local' });
  });
}

test('budgets: playback draws every frame from what it holds, the states restyled in place', async () => {
  await withPerfPage(async ({ page }) => {
    await page.evaluate(() => localStorage.setItem('histmersion.ui.layers', '["boundaries"]'));
    const m = await paths.playback(page, baseURL, -3000, -1000);
    assert.ok(m.states > 0, `states are drawn in playback: ${JSON.stringify(m)}`);
    within('playback', m);
  });
});

test('budgets: in a 1920×1080 window a zoom animates the bubbles without a long frame', async () => {
  await withPerfPage(async ({ page }) => {
    await page.route(/\/api\/events\/geo(\?|$)/, r => r.fulfill({ json: eventsIn(new URL(r.request().url()).searchParams.get('area')) }));
    const m = await paths.clusterZoom(page, baseURL);
    assert.ok(m.held > 1000 && m.drawn < 1000, `a wide window holds over a thousand points and draws fewer markers: ${JSON.stringify(m)}`);
    within('clusterZoom', m);
  }, { width: 1920, height: 1080 });
});

for (const viewport of [{ width: 1920, height: 1080 }, { width: 390, height: 844 }]) {
  test(`budgets: at ${viewport.width}×${viewport.height} with every layer on, an animated zoom holds no long frame`, async () => {
    await withPerfPage(async ({ page }) => {
      await routeFullLoad(page);
      await page.emulateMedia({ reducedMotion: 'no-preference' });
      const start = await paths.fullLoadView(page, baseURL);
      const m = await paths.fullLoadZooms(page);
      if (report) console.log(`# fullLoadZoom ${viewport.width}x${viewport.height} ${JSON.stringify(start)}`);
      assert.ok(m.zooms - m.notAnimated >= 1 && m.motionFrames >= 3, `the zooms animate their regroup: ${JSON.stringify(m)}`);
      if (isChromium) within('fullLoadZoom', m);
      else {
        // Firefox has no Long Tasks API: a 10 ms timer arriving late stands in (perf-lib), and these very zooms
        // with the map still ("Map motion: never") measure 52–60 ms there at 1920×1080. What is held is that the
        // animation adds no long task of its own: within 50 ms, or within 20 ms of the same zooms held still
        await paths.fullLoadView(page, baseURL, { motion: 'never' });
        const still = await paths.fullLoadZooms(page);
        if (report) console.log(`# fullLoadZoom still ${JSON.stringify(still)}`);
        within('fullLoadZoom', m, { ...BUDGETS.fullLoadZoom, longTaskMax: Math.max(BUDGETS.fullLoadZoom.longTaskMax, still.longTaskMax + 20) });
      }
    }, viewport);
  });
}

test('budgets: Library\'s table and reading pane answer within 100 ms, a page at a time', async () => {
  await withPerfPage(async ({ page }) => {
    await routeFullLoad(page);
    await routeLibrary(page);
    await page.goto(new URL('/library', baseURL).href);
    await page.locator('.library-sources-pane .lib-row').first().waitFor();
    await quiet(page);
    const titled = n => ({ includes: `Zz library source ${n}:` });
    const clickMs = await inputToUpdate(page, '.reading-pane .reading-title',
      () => page.locator('.lib-row a.lib-title').nth(3).click(), titled(3));
    await quiet(page);
    const keyMs = await inputToUpdate(page, '.reading-pane .reading-title', () => page.keyboard.press('ArrowDown'), titled(4));
    await quiet(page);
    const pageMs = await inputToUpdate(page, '.library-range', () => page.locator('.library-next').click(),
      { equals: '51–100 of 1,026' });
    const rows = await page.locator('.lib-row').count();
    within('library', { clickMs, keyMs, pageMs, rows });
  });
});

test('every cache the page keeps is bounded', async () => {
  await withPerfPage(async ({ page }) => {
    await page.waitForFunction(() => !!window.__testMap);
    const caches = await page.evaluate(() => window.histmersionDiagnostics().caches);
    const perFeature = new Set(['labels.entries', 'labels.state', 'findings.kept']);
    for (const [name, c] of Object.entries(caches)) {
      if (perFeature.has(name)) continue;
      assert.ok(c.maxEntries > 0, `${name} has an entry ceiling: ${JSON.stringify(c)}`);
      assert.ok(c.entries <= c.maxEntries, `${name} is inside it: ${JSON.stringify(c)}`);
    }
    assert.ok(caches['places.geo'].maxWeight > 0, 'the place GeoJSON is bounded by size too');
  });
});

test('a page left stops polling, and a window\'s page reloaded in place keeps one set of handlers', async () => {
  await withPerfPage(async ({ page, cdp }) => {
    await page.waitForFunction(() => !!window.__testMap);
    let polls = 0;
    page.on('request', r => { if (/\/api\/jobs(\?|$)/.test(new URL(r.url()).pathname + new URL(r.url()).search)) polls++; });
    await page.goto(new URL('/research/activity/all-jobs', baseURL).href);
    await page.locator('.jobs-pane').waitFor();
    await page.locator('.places a[data-nav="explore"]').click();
    await page.waitForFunction(() => !document.querySelector('.jobs-pane'));
    const atClose = polls;
    await page.waitForTimeout(3500);
    assert.equal(polls, atClose, 'no poll after the page was left');

    await page.locator('#list [data-ck]').first().click();
    const win = page.locator('.wm-window');
    await win.locator('a.zz-self').waitFor();
    const counts = [];
    for (let i = 0; i < 6; i++) {
      await win.locator('a.zz-self').click();
      await quiet(page);
      if (cdp) counts.push((await cdp.send('Memory.getDOMCounters')).jsEventListeners);
    }
    if (cdp) assert.ok(counts.at(-1) - counts[1] <= 2, `listeners grow with each in-place reload: ${counts}`);
    let fetched = 0;
    page.on('request', r => { if (new URL(r.url()).pathname.startsWith('/source/')) fetched++; });
    await win.locator('a.zz-self').click();
    await quiet(page);
    assert.equal(fetched, 1, 'one fetch per click');
  });
});

test(`soak: ${rounds} rounds of windows, tabs, span drags, layer toggles and cards leave no growth`, async () => {
  await withPerfPage(async ({ page, cdp }) => {
    await page.waitForFunction(() => !!window.__testMap);
    await quiet(page);
    const r = await soak(page, cdp, rounds);
    if (report) console.log(`# soak ${JSON.stringify(r)}`);
    within('soak', r.growth);
    for (const [name, c] of Object.entries(r.after.caches ?? {}))
      if (c.maxEntries > 0) assert.ok(c.entries <= c.maxEntries, `${name} stayed inside its ceiling: ${JSON.stringify(c)}`);
  });
});
