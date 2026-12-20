import assert from 'node:assert/strict';

export const budgetPaths = Object.freeze([
  { id: 'library-typing', event: 'input', target: '[aria-label="Search the corpus"]', panel: '.library-table-wrap', settled: 'mutation' },
  { id: 'library-reading', event: 'click', target: '.library-row', panel: '.reading-pane', settled: 'mutation' },
  { id: 'library-hover', event: 'pointerover', target: '.library-row', panel: '.library-table', settled: 'frame' },
]);

export async function measureS6(page, { id, act, density, cpuRate, thresholdMs = 100 }) {
  assert.ok(density?.restored && density.sources > 0 && density.articles > 0, 'Use a counted restored live copy');
  assert.ok(density.database.endsWith('_test') && density.port === 55473, 'Use the test cluster');
  assert.ok(cpuRate > 0, 'Record the browser CPU rate');
  const path = budgetPaths.find(path => path.id === id);
  assert.ok(path, `Unknown S6 budget path: ${id}`);
  await page.evaluate(path => {
    const panel = document.querySelector(path.panel);
    if (!panel) throw new Error(`Missing S6 panel: ${path.panel}`);
    const before = panel.textContent;
    const colors = new Map(Array.from(document.querySelectorAll(path.target), row => [row, getComputedStyle(row).backgroundColor]));
    let started;
    let finished = false;
    const finish = row => {
      if (started === undefined || finished) return;
      finished = true;
      requestAnimationFrame(() => {
        if (row && getComputedStyle(row).backgroundColor === colors.get(row)) {
          document.documentElement.dataset.s6Error = 'Hover did not visibly change the row';
        } else {
          document.documentElement.dataset.s6Elapsed = String(performance.now() - started);
        }
      });
      observer.disconnect();
      document.removeEventListener(path.event, begin, true);
    };
    const observer = new MutationObserver(() => {
      if (panel.textContent !== before && !panel.querySelector('.status-waiting')) finish();
    });
    const begin = event => {
      const row = event.target.closest(path.target);
      if (!row || started !== undefined) return;
      started = performance.now();
      if (path.settled === 'frame') finish(row);
    };
    delete document.documentElement.dataset.s6Elapsed;
    delete document.documentElement.dataset.s6Error;
    observer.observe(panel, { childList: true, subtree: true, characterData: true, attributes: true });
    document.addEventListener(path.event, begin, true);
  }, path);
  await act();
  await page.waitForFunction(() => document.documentElement.dataset.s6Elapsed !== undefined || document.documentElement.dataset.s6Error !== undefined);
  const error = await page.evaluate(() => document.documentElement.dataset.s6Error);
  assert.equal(error, undefined, error);
  const elapsedMs = await page.evaluate(() => Number(document.documentElement.dataset.s6Elapsed));
  assert.ok(elapsedMs <= thresholdMs, `${id}: ${elapsedMs} ms exceeds ${thresholdMs} ms`);
  return { id, elapsedMs, thresholdMs, density, cpuRate };
}
