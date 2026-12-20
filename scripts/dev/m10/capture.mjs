import { createHash } from 'node:crypto';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { homedir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { gzipSync } from 'node:zlib';

const env = name => {
  const value = process.env[name];
  if (!value) throw new Error(`set ${name}`);
  return value;
};

const serverUrl = env('HISTMERSION_SERVER_URL');
const playwrightHome = resolve(env('HISTMERSION_PLAYWRIGHT_DIR'));
const answersDir = resolve(env('HISTMERSION_M10_ANSWERS'));
const screensDir = resolve(env('HISTMERSION_M10_SCREENS'));
const scenariosFile = resolve(process.argv[3] ?? join(dirname(new URL(import.meta.url).pathname), 'scenarios.json'));
const items = JSON.parse(readFileSync(resolve(process.argv[2] ?? env('HISTMERSION_M10_ITEMS')), 'utf8')).items;
const itemised = text => text.replace(/\{([A-Z]+)\}/g, (_, key) => {
  if (!(key in items)) throw new Error(`no item ${key} in the items file`);
  return encodeURIComponent(items[key]);
});
const only = process.env.HISTMERSION_M10_ONLY ? new Set(process.env.HISTMERSION_M10_ONLY.split(',')) : null;

const redactions = [
  [resolve(playwrightHome, '../..'), '{MASTER}'],
  ...(process.env.HISTMERSION_M10_SCRATCH ? [[resolve(process.env.HISTMERSION_M10_SCRATCH), '{SCRATCH}']] : []),
  [homedir(), '{HOME}'],
];

const { chromium } =createRequire(join(playwrightHome, 'package.json'))('playwright');
const origin = new URL(serverUrl).origin;

const viewports = [
  { name: 'phone', width: 390, height: 844 },
  { name: 'tablet', width: 820, height: 1180 },
  { name: 'desktop', width: 1440, height: 900 },
];

const quietMs = 1000;
const settleCapMs = 20000;

const staticAsset = path => path.startsWith('/web/') || path === '/favicon.ico' || path === '/';

function requestLine(request, status) {
  const url = new URL(request.url());
  const body = request.postData();
  const query = [...url.searchParams.entries()].map(([k, v]) => `${k}=${v}`).join('&');
  return `${request.method()} ${url.pathname}${query ? `?${query}` : ''}${body ? ` body=${body}` : ''} -> ${status}`;
}

async function settle(page, inflight) {
  const started = Date.now();
  let quietSince = Date.now();
  while (Date.now() - started < settleCapMs) {
    if (inflight.size > 0) quietSince = Date.now();
    else if (Date.now() - quietSince >= quietMs) return 'quiet';
    await page.waitForTimeout(100);
  }
  return 'capped';
}

async function runStep(page, step) {
  if (step.goto) {
    await page.goto(new URL(step.goto, serverUrl).href);
  } else if (step.hash) {
    await page.evaluate(hash => { window.location.hash = hash; }, step.hash);
  } else if (step.click) {
    await page.getByRole(step.click.role, { name: step.click.name, exact: step.click.exact ?? false }).first().click();
  } else if (step.fill) {
    await page.getByRole(step.fill.role, { name: step.fill.name }).first().fill(step.fill.text);
  } else if (step.press) {
    await page.keyboard.press(step.press);
  } else {
    throw new Error(`unknown step ${JSON.stringify(step)}`);
  }
}

async function captureViewport(browser, scenario, viewport) {
  const context = await browser.newContext({
    viewport: { width: viewport.width, height: viewport.height },
    isMobile: viewport.width < 760,
    hasTouch: true,
    reducedMotion: 'reduce',
    timezoneId: 'UTC',
    locale: 'en-GB',
  });
  const outside = new Set();
  const errors = [];
  try {
    if (!scenario.setup) await context.addInitScript(() => { try { sessionStorage.setItem('histmersion.setupLeft', '1'); } catch { } });
    await context.route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.origin !== origin) {
        outside.add(`${url.origin}${url.pathname}`);
        return route.abort();
      }
      if (url.pathname === '/api/config') {
        const res = await route.fetch();
        return route.fulfill({ response: res, json: { ...(await res.json()), setupDue: scenario.setup === true } });
      }
      return route.continue();
    });
    const page = await context.newPage();
    page.on('pageerror', error => errors.push(error.message.split('\n')[0]));
    const inflight = new Set();
    let seen = new Set();
    page.on('request', request => { if (!staticAsset(new URL(request.url()).pathname)) inflight.add(request); });
    page.on('requestfinished', async request => {
      if (!inflight.delete(request)) return;
      const response = await request.response();
      seen.add(requestLine(request, response ? response.status() : 'none'));
    });
    page.on('requestfailed', request => {
      if (inflight.delete(request)) seen.add(requestLine(request, `failed ${request.failure()?.errorText ?? ''}`.trim()));
    });
    const steps = [];
    for (const [index, step] of scenario.steps.entries()) {
      seen = new Set();
      await runStep(page, step);
      const settled = await settle(page, inflight);
      const aria = await page.locator('body').ariaSnapshot({ timeout: 30000 });
      const shot = join(screensDir, scenario.area, `${scenario.name}.${index + 1}.${viewport.name}.jpg`);
      mkdirSync(dirname(shot), { recursive: true });
      await page.screenshot({ path: shot, type: 'jpeg', quality: 70 });
      steps.push({ step, settled, address: new URL(page.url()).pathname + new URL(page.url()).hash, requests: [...seen].sort(), aria });
    }
    return { viewport, steps, outside: [...outside].sort(), errors };
  } finally {
    await context.close();
  }
}

function render(scenario, captures) {
  const lines = [`scenario ${scenario.area}/${scenario.name}`, `slice ${scenario.slice}`];
  for (const capture of captures) {
    lines.push('', `== ${capture.viewport.name} ${capture.viewport.width}x${capture.viewport.height}`);
    if (capture.errors.length) lines.push(...capture.errors.map(e => `page-error ${e}`));
    if (capture.outside.length) lines.push(...capture.outside.map(u => `blocked ${u}`));
    for (const [index, step] of capture.steps.entries()) {
      lines.push('', `-- step ${index + 1} ${JSON.stringify(step.step)}`, `address ${step.address}`, `settled ${step.settled}`, '-- requests');
      lines.push(...step.requests);
      lines.push('-- aria', step.aria);
    }
  }
  return redacted(`${lines.join('\n')}\n`);
}

function redacted(text) {
  return redactions.reduce((acc, [path, token]) => acc.split(path).join(token), text);
}

const scenarios = JSON.parse(readFileSync(scenariosFile, 'utf8')).scenarios
  .filter(s => [...JSON.stringify(s.steps).matchAll(/\{([A-Z]+)\}/g)].every(([, key]) => key in items));
const browser = await chromium.launch({ headless: true, args: process.platform === 'darwin' ? ['--enable-gpu', '--ignore-gpu-blocklist', '--use-angle=metal'] : [] });
const index = [];
try {
  for (const written of scenarios) {
    if (only && !only.has(`${written.area}/${written.name}`)) continue;
    const scenario = { ...written, steps: written.steps.map(step => JSON.parse(itemised(JSON.stringify(step)))) };
    const captures = [];
    for (const viewport of viewports) captures.push(await captureViewport(browser, scenario, viewport));
    const text = render(scenario, captures);
    const file = join(answersDir, scenario.area, `${scenario.name}.txt.gz`);
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, gzipSync(text, { level: 9 }));
    const sha = createHash('sha256').update(text).digest('hex');
    const capped = captures.flatMap(c => c.steps).filter(s => s.settled === 'capped').length;
    const errors = captures.flatMap(c => c.errors).length;
    index.push(`${scenario.area}/${scenario.name}.txt.gz ${sha} ${scenario.slice}`);
    console.log(`${scenario.area}/${scenario.name}: ${text.length} bytes, ${capped} capped, ${errors} page errors`);
  }
} finally {
  await browser.close();
}
if (!only) writeFileSync(join(answersDir, 'index.txt'), `${index.join('\n')}\n`);
