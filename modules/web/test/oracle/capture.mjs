import { homedir } from 'node:os';
import { resolve } from 'node:path';
import { render } from './answer.mjs';
import { openSession } from './key.mjs';

export const viewports = [
  { name: 'phone', width: 390, height: 844 },
  { name: 'tablet', width: 820, height: 1180 },
  { name: 'desktop', width: 1440, height: 900 },
];

const quietMs = 1000;
const settleCapMs = 20000;

const staticAsset = path => path.startsWith('/web/') || path === '/favicon.ico' || path === '/';

export function itemised(scenario, items) {
  const fill = text => text.replace(/\{([A-Z]+)\}/g, (_, key) => {
    if (!(key in items)) throw new Error(`no item ${key} in the items`);
    return encodeURIComponent(items[key]);
  });
  return { ...scenario, steps: scenario.steps.map(step => JSON.parse(fill(JSON.stringify(step)))) };
}

export function needsOnly(scenario, items) {
  return [...JSON.stringify(scenario.steps).matchAll(/\{([A-Z]+)\}/g)].every(([, key]) => key in items);
}

export function redactions({ repository, scratch }) {
  return [
    [resolve(repository), '{MASTER}'],
    ...(scratch ? [[resolve(scratch), '{SCRATCH}']] : []),
    [homedir(), '{HOME}'],
  ];
}

export function redacted(text, pairs) {
  return pairs.reduce((acc, [path, token]) => acc.split(path).join(token), text);
}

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

async function runStep(page, serverUrl, step) {
  if (step.goto) await page.goto(new URL(step.goto, serverUrl).href);
  else if (step.hash) await page.evaluate(hash => { window.location.hash = hash; }, step.hash);
  else if (step.click) await page.getByRole(step.click.role, { name: step.click.name, exact: step.click.exact ?? false }).first().click({ timeout: 10000 });
  else if (step.fill) await page.getByRole(step.fill.role, { name: step.fill.name }).first().fill(step.fill.text, { timeout: 10000 });
  else if (step.press) await page.keyboard.press(step.press);
  else throw new Error(`unknown step ${JSON.stringify(step)}`);
}

async function captureViewport(browser, serverUrl, key, scenario, viewport) {
  const origin = new URL(serverUrl).origin;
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
    await openSession(context, serverUrl, key);
    if (!scenario.setup) await context.addInitScript(() => { try { sessionStorage.setItem('histmersion.setupLeft', '1'); } catch { } });
    await context.route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.origin !== origin) {
        outside.add(`${url.origin}${url.pathname}`);
        return route.abort();
      }
      if (url.pathname === '/api/config') {
        const response = await route.fetch();
        if (!response.ok()) return route.fulfill({ response });
        return route.fulfill({ response, json: { ...(await response.json()), setupDue: scenario.setup === true } });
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
      let failed = null;
      try {
        await runStep(page, serverUrl, step);
      } catch (error) {
        failed = error.message.split('\n')[0];
      }
      const settled = failed ? `failed ${failed}` : await settle(page, inflight);
      const aria = await page.locator('body').ariaSnapshot({ timeout: 30000 });
      const address = new URL(page.url());
      steps.push({ number: index + 1, step: JSON.stringify(step), settled, address: address.pathname + address.hash, requests: [...seen].sort(), aria });
    }
    return { ...viewport, steps, blocked: [...outside].sort(), errors };
  } finally {
    await context.close();
  }
}

export async function capture(browser, serverUrl, key, scenario, pairs) {
  const captured = [];
  for (const viewport of viewports) captured.push(await captureViewport(browser, serverUrl, key, scenario, viewport));
  const text = render({ scenario: `${scenario.area}/${scenario.name}`, slice: scenario.slice, viewports: captured });
  return redacted(text, pairs);
}
