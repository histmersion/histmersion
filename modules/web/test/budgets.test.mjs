import { after, before, test } from 'node:test';
import assert from 'node:assert/strict';
import { chromium } from 'playwright';
import { budgets, builtBudget, firstRenderParts, isBuilt, overBudget, suites } from './budgets/figures.mjs';
import { cpuThrottle, measured, newBudgetPage } from './budgets/paths.mjs';
import { readSlices } from './oracle/frozen.mjs';

const serverUrl = process.env.HISTMERSION_BUDGETS_SERVER_URL;
const key = process.env.HISTMERSION_TOKEN;
const report = !!process.env.HISTMERSION_PERF_REPORT;
const unavailable = !serverUrl
  ? 'HISTMERSION_BUDGETS_SERVER_URL is unset: the budgets are measured locally, at live density on a restored *_test copy, every layer on'
  : !key ? 'HISTMERSION_BUDGETS_SERVER_URL needs HISTMERSION_TOKEN, the owner key that server wrote to owner.key'
  : null;
const { built } = readSlices();

let browser;
before(async () => {
  if (unavailable) return;
  browser = await chromium.launch({ headless: true, args: process.platform === 'darwin' ? ['--enable-gpu', '--ignore-gpu-blocklist', '--use-angle=metal'] : [] });
  console.log(`# budgets: CPU ${cpuThrottle() > 1 ? `throttled ${cpuThrottle()}×` : 'at full speed'}`);
});
after(async () => { await browser?.close(); });

for (const suite of suites) {
  const waiting = suite.figures.filter(([, slice]) => !isBuilt(slice, built));
  const measurable = suite.figures.filter(([, slice]) => isBuilt(slice, built));
  const skip = unavailable ?? (measurable.length === 0 ? `notYet: ${[...new Set(waiting.map(([, slice]) => slice))].join(', ')} not built on next` : false);
  test(suite.name, { skip, timeout: 15 * 60 * 1000 }, async () => {
    for (const [figure, slice] of waiting) console.log(`# notYet ${figure}: ${slice} is not built on next`);
    const session = await newBudgetPage(browser, new URL(serverUrl).origin, key);
    try {
      const problems = [];
      for (const [figure] of measurable) {
        const path = measured[figure];
        assert.ok(path, `${figure}'s slice is built, but the budget suite has no path that measures it`);
        const figures = await path(session.page, { ...session, serverUrl });
        if (report) console.log(`# ${figure} ${JSON.stringify(figures)}`);
        const budget = figure === 'firstRender' ? builtBudget(budgets.firstRender, firstRenderParts, built) : budgets[figure];
        problems.push(...overBudget(figure, figures, budget));
      }
      assert.deepEqual(session.errors, [], 'application JavaScript errors');
      assert.deepEqual(session.blocked, [], 'requests that would write');
      assert.deepEqual(problems, []);
    } finally {
      await session.context.close();
    }
  });
}
