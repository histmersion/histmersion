import { inputToUpdate, measure, memory, quiet } from './perf-lib.mjs';

export async function valueOf(page, fn, arg, opts = {}) {
  const h = await page.waitForFunction(fn, arg, { timeout: 60000, ...opts });
  try { return await h.jsonValue(); } finally { await h.dispose(); }
}
const ready = page => valueOf(page, () => !!window.__testMap);
export const settled = async page => {
  await quiet(page);
  await page.waitForFunction(() => !document.querySelector('#count.is-loading'));
};

export async function firstRender(page, url, { markers = true } = {}) {
  await page.goto(url);
  const at = (fn, arg) => valueOf(page, fn, arg);
  const mapMs = await at(() => window.__testMap && performance.now());
  const markersMs = markers
    ? await at(() => window.__testMap?.markersIn() > 0 && performance.now()) : null;
  const listMs = await at(() => document.querySelector('#list .hit, #list .empty') && performance.now());
  const fcp = await page.evaluate(() => performance.getEntriesByName('first-contentful-paint')[0]?.startTime ?? null);
  const lt = await page.evaluate(() => window.__perf.longTasks);
  const r = x => x === null ? null : Math.round(x);
  return { fcpMs: r(fcp), mapMs: r(mapMs), markersMs: r(markersMs), listMs: r(listMs),
    longTasks: lt.length, longTaskMs: r(lt.reduce((s, t) => s + t.duration, 0)),
    longTaskMax: r(Math.max(0, ...lt.map(t => t.duration))) };
}

export async function mapPan(page) {
  await ready(page);
  await settled(page);
  const box = await page.locator('#map').boundingBox();
  const cx = box.x + box.width / 2, cy = box.y + box.height / 2;
  return measure(page, async () => {
    await page.mouse.move(cx, cy);
    await page.mouse.down();
    for (let i = 1; i <= 40; i++) { await page.mouse.move(cx - i * 12, cy + (i % 5)); await page.waitForTimeout(16); }
    await page.mouse.up();
    for (const dy of [-200, -200, 200, 200]) { await page.mouse.wheel(0, dy); await page.waitForTimeout(300); }
  });
}

async function overviewX(page, y) {
  return page.evaluate(async year => {
    const cfg = await (await fetch('/api/config')).json();
    const t = cfg.time ?? cfg.ui?.time;
    const r = document.querySelector('.tl-overview-svg').getBoundingClientRect();
    return r.left + (year - t.min) / (t.max - t.min) * r.width;
  }, y);
}

export async function timelineDrag(page, from, to) {
  await ready(page);
  await settled(page);
  const svg = await page.locator('.tl-overview-svg').boundingBox();
  const x = await overviewX(page, (from + to) / 2), y = svg.y + svg.height / 2;
  const drag = await measure(page, async () => {
    await page.mouse.move(x, y);
    await page.mouse.down();
    for (let i = 1; i <= 40; i++) { await page.mouse.move(x + i * 4, y); await page.waitForTimeout(16); }
    for (let i = 39; i >= 20; i--) { await page.mouse.move(x + i * 4, y); await page.waitForTimeout(16); }
  });
  const releaseToList = await inputToUpdate(page, '#list', () => page.mouse.up());
  return { ...drag, releaseToListMs: releaseToList };
}

export async function rangeAreas(page, baseURL, from, to) {
  await page.evaluate(() => {
    localStorage.setItem('histmersion.ui.layers', '["boundaries"]');
    localStorage.setItem('histmersion.ui.areaPick', '["latest"]');
  });
  await page.goto(new URL(`/#from=${from}&to=${to}`, baseURL).href);
  await page.reload();
  await ready(page);
  const t0 = await page.evaluate(() => performance.now());
  await quiet(page);
  const drawn = await valueOf(page, () => {
    const n = window.__testMap.shapes('polities').length;
    const P = window.__perf;
    if (n > 0 && n === P._lastN) { P._same = (P._same || 0) + 1; } else { P._same = 0; P._lastN = n; P._at = performance.now(); }
    return P._same >= 10 && { n, at: P._at };
  }, null, { polling: 50 });
  const shapes = drawn.n;
  const lt = await page.evaluate(() => window.__perf.longTasks);
  const loadLong = { longTasks: lt.length, longTaskMs: Math.round(lt.reduce((s, t) => s + t.duration, 0)),
    longTaskMax: Math.round(Math.max(0, ...lt.map(t => t.duration))) };
  const drag = await timelineDrag(page, from, to);
  return { shapes, drawnMs: Math.round(drawn.at), sinceMapMs: Math.round(drawn.at - t0), load: loadLong, drag };
}

export async function hoverCards(page, n = 6) {
  await ready(page);
  await settled(page);
  await page.locator('#list [data-ck]').first().waitFor();
  const links = page.locator('#list .hit [data-ck]');
  const count = Math.min(n, await links.count());
  const shown = [], filled = [], warm = [];
  const away = async () => { await page.mouse.move(5, 5); await page.waitForFunction(() => !document.querySelector('.cite-tooltip')); };
  for (let i = 0; i < count; i++) {
    const link = links.nth(i);
    await link.scrollIntoViewIfNeeded();
    const at = x => () => link.hover({ position: { x, y: 4 } });
    await away();
    shown.push(await inputToUpdate(page, '.cite-tooltip', at(4)));
    await away();
    filled.push(await inputToUpdate(page, '.cite-tooltip', at(5), { lacks: 'loading' }));
    await away();
    warm.push(await inputToUpdate(page, '.cite-tooltip', at(4), { lacks: 'loading' }));
  }
  await away();
  const max = xs => Math.max(0, ...xs);
  return { links: count, shownMax: max(shown), filledMax: max(filled), warmMax: max(warm) };
}

export async function filterTyping(page, text, chipPrefix) {
  await ready(page);
  await settled(page);
  const box = page.locator('#f-q');
  await box.click();
  const keys = await measure(page, async () => { await box.pressSequentially(text.slice(0, -1), { delay: 60 }); });
  const wait = await page.evaluate(async () => { const d = (await (await fetch('/api/config')).json()).debounce;
    return d.searchMs + d.reloadMs + 100; });
  await page.waitForTimeout(wait);
  await quiet(page);
  const toList = await inputToUpdate(page, '#list', () => box.press(text.slice(-1)));
  await box.fill('');
  if (await page.locator('#f-more').isHidden()) await page.locator('#f-more-toggle').click();
  const chip = page.locator('#f-more .chip-input').first();
  await chip.click();
  const suggest = await inputToUpdate(page, '#f-more .chip-suggest', () => chip.pressSequentially(chipPrefix, { delay: 30 }),
    { hidden: false, has: 'li' });
  let preview = null;
  const opt = page.locator('#f-more .chip-suggest li').first();
  if (await opt.count()) {
    const ob = await opt.boundingBox();
    preview = await inputToUpdate(page, '#list', () => page.mouse.move(ob.x + 6, ob.y + ob.height / 2));
  }
  await chip.fill('');
  await page.keyboard.press('Escape');
  return { keystrokes: keys.inputs, keyP95: keys.inputP95, keyMax: keys.inputMax, keyLongTasks: keys.longTasks,
    lastKeyToListMs: toList, suggestMs: suggest, previewToListMs: preview };
}

export async function articleOpen(page, baseURL) {
  await page.goto(new URL('/explore#tab=articles', baseURL).href);
  await page.reload();
  await ready(page);
  await page.locator('.articles-list .article-link').first().waitFor();
  const link = page.locator('.articles-list .article-link').first();
  const shown = await inputToUpdate(page, '.result-detail', () => link.click());
  const result = { windowMs: shown };
  result.contentMs = await inputToUpdate(page, '.wm-window .wm-content', () => page.locator('.result-detail .detail-pin').click(),
    { has: 'h1, h2' });
  await page.locator('.wm-window .wm-close').click();
  await page.locator('#detail-back').click();
  return result;
}

export async function mapZoom(page) {
  await ready(page);
  await settled(page);
  const box = await page.locator('#map').boundingBox();
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
  return measure(page, async () => {
    for (const dy of [-200, -200, -200, 200, 200, 200]) { await page.mouse.wheel(0, dy); await page.waitForTimeout(400); }
  });
}

export const median = xs => [...xs].sort((a, b) => a - b)[Math.floor(xs.length / 2)];

export const medianOf = runs => Object.fromEntries(Object.keys(runs[0]).map(k =>
  [k, runs.every(r => typeof r[k] === 'number') ? median(runs.map(r => r[k])) : runs[0][k]]));

export async function eventLayer(page, baseURL, from, to, { atLeast = 1, runs = 1 } = {}) {
  await page.evaluate(() => localStorage.setItem('histmersion.ui.layers', '["events"]'));
  await page.goto(new URL(`/#from=${from}&to=${to}`, baseURL).href);
  const draws = [];
  for (let i = 0; i < runs; i++) {
    await page.reload();
    await ready(page);
    const t0 = await page.evaluate(() => performance.now());
    await page.evaluate(() => window.__testMap.setView([30, 20], 3, { animate: false }));
    await quiet(page);
    const drawn = await valueOf(page, min => {
      const n = window.__testMap.points();
      const P = window.__perf;
      if (n >= min && n === P._lastE) { P._sameE = (P._sameE || 0) + 1; } else { P._sameE = 0; P._lastE = n; P._atE = performance.now(); }
      return P._sameE >= 10 && { n, at: P._atE };
    }, atLeast, { polling: 50 });
    const lt = await page.evaluate(() => window.__perf.longTasks);
    draws.push({ n: drawn.n, ms: Math.round(drawn.at - t0), longTaskMax: Math.round(Math.max(0, ...lt.map(t => t.duration))) });
  }
  const pans = [], zooms = [];
  for (let i = 0; i < runs; i++) {
    await page.evaluate(() => window.__testMap.setView([30, 20], 3, { animate: false }));
    pans.push(await mapPan(page));
    await page.evaluate(() => window.__testMap.setView([30, 20], 3, { animate: false }));
    zooms.push(await mapZoom(page));
  }
  const pan = medianOf(pans), zoom = medianOf(zooms);
  return { markers: Math.min(...draws.map(d => d.n)), drawnMs: median(draws.map(d => d.ms)),
    drawnRuns: draws.map(d => d.ms), longTaskMax: median(draws.map(d => d.longTaskMax)), pan, zoom };
}

export async function vectorMap(page, baseURL, style, { lat = 37.9, lon = 25.4, zoom = 7, overlays = true } = {}) {
  await page.evaluate(([s, o]) => {
    localStorage.setItem('histmersion.ui.baseMap', `["${s}"]`);
    if (o) { localStorage.setItem('histmersion.ui.layers', '["boundaries","events"]'); localStorage.setItem('histmersion.ui.areaPick', '["latest"]'); }
  }, [style, overlays]);
  await page.goto(new URL('/explore#from=-3000&to=1500', baseURL).href);
  await page.reload();
  await ready(page);
  await settled(page);
  const drawn0 = await page.evaluate(() => window.__testMap.baseMapsDrawn());
  const t0 = await page.evaluate(() => performance.now());
  await page.evaluate(([la, lo, z]) => window.__testMap.setView([la, lo], z), [lat, lon, zoom]);
  await valueOf(page, n => window.__testMap.baseMapsDrawn() > n || (!window.__testMap.isMoving() && window.__testMap.names().length > 0), drawn0);
  await quiet(page);
  const drawnMs = Math.round(await page.evaluate(() => performance.now()) - t0);
  const lt = (await page.evaluate(() => window.__perf.longTasks)).filter(t => t.start >= t0);
  const load = await page.evaluate(() => ({ points: window.__testMap.points(), shapes: window.__testMap.shapes('polities').length }));
  const pan = await mapPan(page);
  await page.evaluate(([la, lo, z]) => window.__testMap.setView([la, lo], z - 1), [lat, lon, zoom]);
  const zoomed = await mapZoom(page);
  if (await page.locator('#layers-btn').isVisible() && !(await page.locator('#layers-panel').isVisible())) await page.locator('#layers-btn').click();
  await page.locator('.map-options-btn').click();
  await page.locator('.map-options').waitFor();
  const options = await measure(page, async () => {
    for (const act of [() => page.locator('.map-option-names').uncheck(), () => page.locator('.map-option-names').check(),
      () => page.locator('.map-language-select').selectOption('local'), () => page.locator('.map-language-select').selectOption('en')]) {
      await act(); await page.waitForTimeout(500);
    }
  });
  await page.keyboard.press('Escape');
  return { drawnMs, longTaskMax: Math.round(Math.max(0, ...lt.map(t => t.duration))), ...load, pan, zoom: zoomed, options };
}

export { memory };

export async function clusterZoom(page, baseURL, { at = [40, 22], from = 4, zooms = [5, 6, 5, 4] } = {}) {
  await page.evaluate(() => localStorage.setItem('histmersion.ui.layers', '["events"]'));
  await page.goto(new URL('/explore#from=-3500&to=1500', baseURL).href);
  await page.reload();
  await ready(page);
  await page.evaluate(([c, z]) => window.__testMap.setView(c, z, { animate: false }), [at, from]);
  await settled(page);
  const start = await page.evaluate(() => ({ held: window.__testMap.points(),
    drawn: window.__testMap.markersIn(['events', 'markers']) }));
  const animated = [];
  const m = await measure(page, async () => {
    for (const z of zooms) {
      animated.push(await page.evaluate(zoom => new Promise(resolve => {
        const map = window.__testMap, before = map.clusterAnimations();
        map.once('zoomend', () => setTimeout(() => resolve(map.clusterAnimations() > before), 500));
        map.setZoom(zoom);
      }), z));
      await quiet(page, 300);
    }
  });
  return { ...m, ...start, zooms: zooms.length, notAnimated: animated.filter(a => !a).length };
}

export async function playback(page, baseURL, from, to, seconds = 4) {
  await page.goto(new URL(`/#from=${from}&to=${to}`, baseURL).href);
  await ready(page);
  await settled(page);
  const asked = { findings: 0, places: 0 };
  const onRequest = r => {
    const p = new URL(r.url()).pathname;
    if (p === '/api/findings') asked.findings++;
    if (p === '/api/places/geo') asked.places++;
  };
  page.on('request', onRequest);
  const looks = page.evaluate(ms => new Promise(res => {
    const map = window.__testMap, out = { frames: 0, changed: 0, uploads0: map.shapeUploads('polities') };
    let prev = null; const t0 = performance.now();
    const f = () => {
      const look = map.shapes('polities').map(id => { const s = map.shapeStyle('polities', id); return s ? `${s.colour}/${s.alpha}` : ''; }).join('|');
      if (prev !== null) { out.frames++; if (look !== prev) out.changed++; }
      prev = look;
      if (performance.now() - t0 < ms) requestAnimationFrame(f);
      else res({ ...out, uploads: map.shapeUploads('polities') - out.uploads0 });
    };
    requestAnimationFrame(f);
  }), seconds * 1000);
  const m = await measure(page, async () => {
    await page.locator('#tl-play').click();
    await page.waitForTimeout(seconds * 1000);
  });
  const l = await looks;
  await page.locator('#tl-play').click();
  page.off('request', onRequest);
  const per = n => Math.round(10 * n / seconds) / 10;
  return { ...m, states: l.frames ? (await page.evaluate(() => window.__testMap.shapes('polities').length)) : 0,
    stillFramesPct: l.frames ? Math.round(1000 * (l.frames - l.changed) / l.frames) / 10 : 100,
    findingsRequestsPerSecond: per(asked.findings), placesRequestsPerSecond: per(asked.places),
    outlineUploadsPerSecond: per(l.uploads) };
}

export async function fullLoadView(page, baseURL, { motion = null, at = [40, 24], from = 5, hash = '#from=-1600&to=-1100',
  layers = '["boundaries","sites","media","events"]' } = {}) {
  await page.goto(new URL('/', baseURL).href);
  await page.evaluate(([l, m]) => {
    localStorage.clear();
    localStorage.setItem('histmersion.ui.layers', l);
    if (m) localStorage.setItem('histmersion.ui.mapMotion', JSON.stringify([m]));
  }, [layers, motion]);
  await page.goto(new URL('/' + hash, baseURL).href);
  await page.reload();
  await ready(page);
  await page.evaluate(([c, z]) => window.__testMap.setView(c, z, { animate: false }), [at, from]);
  await settled(page);
  await valueOf(page, () => window.__testMap.markersSettled());
  return page.evaluate(() => ({ held: window.__testMap.points(),
    drawn: window.__testMap.markersIn(['markers', 'events', 'sites']) }));
}

export async function motionTrace(page, zoom, { button = null } = {}) {
  const traced = page.evaluate(([z, viaButton]) => new Promise(resolve => {
    const map = window.__testMap, a0 = map.clusterAnimations();
    const out = { cameraFrames: 0, motionFrames: 0, maxMoved: 0, ghosts: 0, longestFrameMs: 0, frames: 0, jumped: null };
    let prev = new Map(), tPrev = performance.now(), ended = false, tEnd = 0, camPrev = '';
    const start = performance.now();
    map.once('zoomend', () => { ended = true; tEnd = performance.now(); out.zoomMs = Math.round(tEnd - start); });
    const f = () => {
      const now = performance.now(), cur = new Map();
      let moved = 0;
      const spots = map.spots(['markers', 'events', 'sites']);
      for (const s of spots) {
        if (s.offscreen) continue;
        const c = [s.x, s.y];
        cur.set(s.serial, c);
        const p = prev.get(s.serial);
        if (p && Math.hypot(p[0] - c[0], p[1] - c[1]) > 0.5) moved++;
      }
      const c = map.getCenter(), cam = `${map.getZoom()},${c.lat},${c.lng}`;
      const still = cam === camPrev && !map.isMoving();
      out.frames++;
      out.longestFrameMs = Math.max(out.longestFrameMs, Math.round(now - tPrev));
      if (cam !== camPrev) out.cameraFrames++;
      else if (still && ended && moved > 0) { out.motionFrames++; out.maxMoved = Math.max(out.maxMoved, moved); }
      camPrev = cam;
      out.ghosts = Math.max(out.ghosts, spots.filter(s => s.ghost).length);
      prev = cur; tPrev = now;
      if (!ended || now - tEnd < 600) requestAnimationFrame(f);
      else resolve({ ...out, animated: map.clusterAnimations() > a0, reached: Math.round(map.getZoom() * 100) / 100 });
    };
    requestAnimationFrame(f);
    if (!viaButton) { map.setZoom(z); out.jumped = ended; }
  }), [zoom, button]);
  if (button) await page.locator(button === 'in' ? '.maplibregl-ctrl-zoom-in' : '.maplibregl-ctrl-zoom-out').click();
  const r = await traced;
  await quiet(page, 300);
  return r;
}

export async function fullLoadZooms(page, zooms = [6, 7, 6, 5]) {
  const runs = [];
  const m = await measure(page, async () => { for (const z of zooms) runs.push(await motionTrace(page, z)); });
  return { ...m, zooms: zooms.length, notAnimated: runs.filter(r => !r.animated).length,
    motionFrames: runs.reduce((s, r) => s + r.motionFrames, 0), longestFrameMs: Math.max(...runs.map(r => r.longestFrameMs)) };
}
