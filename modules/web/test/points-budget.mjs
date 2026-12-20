import assert from "node:assert/strict";

export const measurePointHover = async (page, { minimumProxies, maximumMs }) => {
  for (const name of ["◆ Sources", "● Sites", "■ Events", "▲ Pictures"]) {
    assert.equal(await page.getByRole("button", { name, exact: true }).getAttribute("aria-pressed"), "true", `${name} must be enabled for the budget`);
  }
  const measurements = await page.evaluate(async () => {
    const proxies = [...document.querySelectorAll(".point-proxies button")];
    const samples = [];
    for (const proxy of proxies.slice(0, 30)) {
      proxy.blur();
      const start = performance.now();
      proxy.focus();
      await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
      const card = document.querySelector(".map-card");
      if (!card || getComputedStyle(card).display === "none" || !card.textContent.trim()) throw new Error("Focus did not fill a visible hover panel");
      samples.push(performance.now() - start);
    }
    return { proxies: proxies.length, samples };
  });
  assert.ok(measurements.proxies >= minimumProxies, `Only ${measurements.proxies} proxies; the live-density prerequisite was not met`);
  assert.ok(measurements.samples.length > 0);
  const maximum = Math.max(...measurements.samples);
  assert.ok(maximum <= maximumMs, `Hover panel took ${maximum.toFixed(1)} ms, above ${maximumMs} ms`);
  return { ...measurements, maximum };
};
