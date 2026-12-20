export function probe() {
  const recorded = window.__budgets = { longTasks: [] };
  if ((PerformanceObserver.supportedEntryTypes || []).includes('longtask'))
    new PerformanceObserver(list => { for (const entry of list.getEntries()) recorded.longTasks.push({ start: entry.startTime, duration: entry.duration }); })
      .observe({ type: 'longtask', buffered: true });
}

export const cpuThrottle = () => Number(process.env.HISTMERSION_CPU_THROTTLE || 1);

const tenth = x => Math.round(x * 10) / 10;
const whole = x => (x === null ? null : Math.round(x));

export async function newBudgetPage(browser, origin, viewport = { width: 1440, height: 900 }) {
  const context = await browser.newContext({ viewport });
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

export async function firstRender(page, { serverUrl }) {
  await page.goto(serverUrl);
  const shell = await page.waitForFunction(() => document.querySelector('#app')?.childElementCount > 0 && performance.now(), null, { timeout: 60000 });
  const shellMs = await shell.jsonValue();
  await shell.dispose();
  await page.waitForLoadState('networkidle');
  const fcp = await page.evaluate(() => performance.getEntriesByName('first-contentful-paint')[0]?.startTime ?? null);
  const longTasks = await page.evaluate(() => window.__budgets.longTasks);
  return {
    fcpMs: whole(fcp), shellMs: whole(shellMs), mapMs: null, markersMs: null, listMs: null,
    longTasks: longTasks.length,
    longTaskMs: whole(longTasks.reduce((sum, task) => sum + task.duration, 0)),
    longTaskMax: whole(Math.max(0, ...longTasks.map(task => task.duration))),
  };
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

export const measured = { firstRender, memoryAfterLoad: (_, { cdp }) => memory(cdp) };
