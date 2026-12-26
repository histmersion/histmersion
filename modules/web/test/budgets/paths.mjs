import { openSession } from '../oracle/key.mjs';

export function probe() {
  const recorded = window.__budgets = {
    longTasks: [], inputs: [], frames: [], recording: false,
    reset() { this.longTasks = []; this.inputs = []; this.frames = []; },
  };
  if ((PerformanceObserver.supportedEntryTypes || []).includes('longtask'))
    new PerformanceObserver(list => { for (const entry of list.getEntries()) recorded.longTasks.push({ start: entry.startTime, duration: entry.duration }); })
      .observe({ type: 'longtask', buffered: true });
  const nextPaint = done => requestAnimationFrame(() => {
    const channel = new MessageChannel();
    channel.port1.onmessage = () => done(performance.now());
    channel.port2.postMessage(0);
  });
  recorded.nextPaint = () => new Promise(resolve => nextPaint(resolve));
  for (const type of ['pointerdown', 'pointerup', 'pointermove', 'click', 'keydown', 'input', 'change', 'wheel'])
    window.addEventListener(type, event => {
      if (!recorded.recording) return;
      const at = event.timeStamp;
      nextPaint(painted => recorded.inputs.push({ type, latency: painted - at }));
    }, { capture: true, passive: true });
  const tick = at => { if (recorded.recording) recorded.frames.push(at); requestAnimationFrame(tick); };
  requestAnimationFrame(tick);
}

export const cpuThrottle = () => Number(process.env.HISTMERSION_CPU_THROTTLE || 1);

const tenth = x => Math.round(x * 10) / 10;
const whole = x => (x === null ? null : Math.round(x));

export function percentile(values, p) {
  if (!values.length) return 0;
  const sorted = [...values].sort((a, b) => a - b);
  return sorted[Math.min(sorted.length - 1, Math.max(0, Math.ceil(p / 100 * sorted.length) - 1))];
}

export function framesOf(inputs, frames, longTasks) {
  const latencies = inputs.map(input => input.latency);
  const gaps = frames.slice(1).map((at, i) => at - frames[i]);
  const period = Math.max(percentile(gaps, 25) || 16.7, 16.7);
  return {
    inputs: latencies.length,
    inputP50: tenth(percentile(latencies, 50)), inputP95: tenth(percentile(latencies, 95)),
    inputMax: tenth(Math.max(0, ...latencies)),
    longTasks: longTasks.length,
    longTaskMs: tenth(longTasks.reduce((sum, task) => sum + task.duration, 0)),
    longTaskMax: tenth(Math.max(0, ...longTasks.map(task => task.duration))),
    frames: gaps.length,
    droppedPct: gaps.length ? tenth(100 * gaps.filter(gap => gap > 1.5 * period).length / gaps.length) : 0,
  };
}

export async function newBudgetPage(browser, origin, key, viewport = { width: 1440, height: 900 }) {
  const context = await browser.newContext({ viewport });
  await openSession(context, origin, key);
  const page = await context.newPage();
  await page.addInitScript(probe);
  const blocked = [];
  await page.route('**/*', route => {
    const request = route.request();
    const url = new URL(request.url());
    if (url.origin !== origin) return route.abort();
    if (request.method() !== 'GET' && request.method() !== 'HEAD') { blocked.push(`${request.method()} ${url.pathname}`); return route.abort(); }
    return route.continue();
  });
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  const cdp = await context.newCDPSession(page);
  await cdp.send('Performance.enable');
  if (cpuThrottle() > 1) await cdp.send('Emulation.setCPUThrottlingRate', { rate: cpuThrottle() });
  return { context, page, cdp, errors, blocked };
}

const surface = '.map-surface';

async function valueOf(page, predicate, argument, options = {}) {
  const handle = await page.waitForFunction(predicate, argument, { timeout: 60000, ...options });
  try { return await handle.jsonValue(); } finally { await handle.dispose(); }
}

const idleCount = page => page.evaluate(selector => Number(document.querySelector(selector)?.dataset.mapIdle ?? 0), surface);

async function idleAfter(page, count) {
  return valueOf(page, ([selector, seen]) => Number(document.querySelector(selector)?.dataset.mapIdle ?? 0) > seen && performance.now(), [surface, count]);
}

export async function measure(page, gesture) {
  await page.evaluate(() => { window.__budgets.reset(); window.__budgets.recording = true; });
  const started = Date.now();
  await gesture();
  await page.evaluate(() => window.__budgets.nextPaint());
  const wallMs = Date.now() - started;
  const raw = await page.evaluate(() => {
    const recorded = window.__budgets;
    recorded.recording = false;
    return { inputs: recorded.inputs, frames: recorded.frames, longTasks: recorded.longTasks };
  });
  return { wallMs, ...framesOf(raw.inputs, raw.frames, raw.longTasks) };
}

export async function firstRender(page, { serverUrl }) {
  await page.goto(serverUrl);
  const shell = await page.waitForFunction(() => document.querySelector('#app')?.childElementCount > 0 && performance.now(), null, { timeout: 60000 });
  const shellMs = await shell.jsonValue();
  await shell.dispose();
  const mapMs = await idleAfter(page, 0);
  await page.waitForLoadState('networkidle');
  const fcp = await page.evaluate(() => performance.getEntriesByName('first-contentful-paint')[0]?.startTime ?? null);
  const longTasks = await page.evaluate(() => window.__budgets.longTasks);
  return {
    fcpMs: whole(fcp), shellMs: whole(shellMs), mapMs: whole(mapMs), markersMs: null, listMs: null,
    longTasks: longTasks.length,
    longTaskMs: whole(longTasks.reduce((sum, task) => sum + task.duration, 0)),
    longTaskMax: whole(Math.max(0, ...longTasks.map(task => task.duration))),
  };
}

async function centre(page) {
  const box = await page.locator('.explore-map').boundingBox();
  return { x: box.x + box.width / 2, y: box.y + box.height / 2 };
}

export async function mapPan(page) {
  await idleAfter(page, 0);
  await page.waitForLoadState('networkidle');
  const { x, y } = await centre(page);
  return measure(page, async () => {
    await page.mouse.move(x, y);
    await page.mouse.down();
    for (let i = 1; i <= 40; i++) { await page.mouse.move(x - i * 12, y + (i % 5)); await page.waitForTimeout(16); }
    await page.mouse.up();
    for (const dy of [-200, -200, 200, 200]) { await page.mouse.wheel(0, dy); await page.waitForTimeout(300); }
  });
}

export async function mapZoom(page) {
  await page.waitForLoadState('networkidle');
  const { x, y } = await centre(page);
  await page.mouse.move(x, y);
  return measure(page, async () => {
    for (const dy of [-200, -200, -200, 200, 200, 200]) { await page.mouse.wheel(0, dy); await page.waitForTimeout(400); }
  });
}

async function drawnRegions(page) {
  return valueOf(page, selector => {
    const element = document.querySelector(selector);
    const counted = element?.dataset.drawnHmRegionsFill;
    if (counted === undefined) return false;
    const drawn = Number(counted);
    const seen = window.__budgets;
    if (drawn === seen.lastDrawn) seen.sameDrawn = (seen.sameDrawn || 0) + 1;
    else { seen.sameDrawn = 0; seen.lastDrawn = drawn; seen.drawnAt = performance.now(); }
    return seen.sameDrawn >= 10 && { drawn, at: seen.drawnAt };
  }, surface, { polling: 50 });
}

export async function rangeAreas(page, { serverUrl }) {
  await page.goto(new URL('/explore', serverUrl).href);
  await idleAfter(page, 0);
  await page.waitForLoadState('networkidle');
  const regions = await drawnRegions(page);
  const longTasks = await page.evaluate(() => window.__budgets.longTasks);
  const load = {
    longTasks: longTasks.length,
    longTaskMs: whole(longTasks.reduce((sum, task) => sum + task.duration, 0)),
    longTaskMax: whole(Math.max(0, ...longTasks.map(task => task.duration))),
  };
  const drag = await mapPan(page);
  return { shapes: regions.drawn, drawnMs: whole(regions.at), load, drag };
}

async function vectorMap(page, serverUrl, base, { at = '37.9,25.4,7' } = {}) {
  await page.goto(new URL(`/explore#base=${base}&at=${at}`, serverUrl).href);
  const navigated = await page.evaluate(() => performance.now());
  const idle = await idleAfter(page, 0);
  await page.waitForLoadState('networkidle');
  const drawnMs = whole(idle - navigated);
  const longTasks = (await page.evaluate(() => window.__budgets.longTasks)).filter(task => task.start >= navigated);
  const pan = await mapPan(page);
  const zoom = await mapZoom(page);
  const fold = page.getByRole('button', { name: /^Map and layers/ });
  if (await fold.getAttribute('aria-expanded') === 'false') await fold.click();
  const names = page.getByRole('button', { name: 'Place names' });
  const language = page.getByRole('combobox', { name: 'Names in' });
  const options = await measure(page, async () => {
    const current = await language.inputValue();
    const other = current === 'en' ? 'local' : 'en';
    for (const act of [() => names.click(), () => names.click(), () => language.selectOption(other), () => language.selectOption(current)]) {
      const seen = await idleCount(page);
      await act();
      await idleAfter(page, seen);
      await page.waitForTimeout(200);
    }
  });
  return { drawnMs, longTaskMax: whole(Math.max(0, ...longTasks.map(task => task.duration))), pan, zoom, options };
}

export async function memory(cdp) {
  for (let round = 0; round < 2; round++) await cdp.send('HeapProfiler.collectGarbage');
  const { metrics } = await cdp.send('Performance.getMetrics');
  const named = Object.fromEntries(metrics.map(metric => [metric.name, metric.value]));
  const counters = await cdp.send('Memory.getDOMCounters');
  return {
    heapMB: tenth(named.JSHeapUsedSize / 1048576),
    heapTotalMB: tenth(named.JSHeapTotalSize / 1048576),
    nodes: counters.nodes, documents: counters.documents, listeners: counters.jsEventListeners,
    layoutObjects: named.LayoutObjects,
  };
}

const memoryAfter = (_, { cdp }) => memory(cdp);

export const measured = {
  firstRender,
  memoryAfterLoad: memoryAfter,
  mapPan: page => mapPan(page),
  rangeAreas,
  memoryRangeAreas: memoryAfter,
  readableMap: (page, { serverUrl }) => vectorMap(page, serverUrl, 'readable'),
  memoryReadableMap: memoryAfter,
  physicalMap: (page, { serverUrl }) => vectorMap(page, serverUrl, 'physical'),
  memoryPhysicalMap: memoryAfter,
};
