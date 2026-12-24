import test from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { servePoints } from "./points-fixture.mjs";

const withMap = async (address, run, options = {}) => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the linked web directory");
  const server = await servePoints(linked, options);
  const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
  try {
    const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
    const thrown = [];
    page.on("pageerror", (error) => thrown.push(error.message));
    await page.goto(`${server.origin}${address}`);
    await page.locator(".explore-grid").waitFor();
    await run(page, server);
    assert.deepEqual(thrown, [], "application JavaScript errors");
  } finally {
    await browser.close();
    await server.close();
  }
};

const until = async (holds, timeout = 5000) => {
  const deadline = Date.now() + timeout;
  while (!holds()) {
    assert.ok(Date.now() < deadline, "the condition did not come true in time");
    await new Promise((resolve) => setTimeout(resolve, 20));
  }
};

test("the map and its layers fold into one panel that Escape closes, with the way to the downloads", { timeout: 60000 }, async () => {
  await withMap("/explore", async (page) => {
    const toggle = page.getByRole("button", { name: /^Map and layers/ });
    assert.equal(await toggle.getAttribute("aria-expanded"), "false");
    assert.equal(await page.getByLabel("Base map").isVisible(), false, "folded away at first");
    assert.match(await toggle.textContent(), /1 of 4 layers on/);
    await toggle.click();
    await page.getByLabel("Base map").waitFor();
    await page.getByRole("button", { name: "● Sites", exact: true }).click();
    await page.waitForFunction(() => /2 of 4 layers on/.test(document.querySelector(".map-fold-toggle").textContent));
    await page.getByLabel("Base map").focus();
    await page.keyboard.press("Escape");
    assert.equal(await toggle.getAttribute("aria-expanded"), "false");
    assert.equal(await page.evaluate(() => document.activeElement.classList.contains("map-fold-toggle")), true,
      "the focus returns to the toggle");
    await toggle.click();
    await page.getByRole("link", { name: "Map settings and downloads" }).click();
    await page.waitForURL(/\/settings\/data/);
  });
});

test("sites of no known date are asked for only outside a chosen period", { timeout: 60000 }, async () => {
  await withMap("/explore#layer.sites=shown", async (page, server) => {
    await page.getByRole("button", { name: /^Map and layers/ }).click();
    const choice = page.getByLabel("Also show sites with no known date");
    await choice.waitFor();
    assert.equal(await choice.isDisabled(), false);
    await choice.check();
    await page.waitForFunction(() => new URLSearchParams(location.hash.slice(1)).get("sitesUndated") === "true");
    await until(() => server.requests.some((path) => path.startsWith("/api/tiles/sites/") && path.includes("undated=true")));
  });
  await withMap("/explore#layer.sites=shown&sitesUndated=true&from=-50&to=50", async (page, server) => {
    await page.getByRole("button", { name: /^Map and layers/ }).click();
    const choice = page.getByLabel("Also show sites with no known date");
    await choice.waitFor();
    assert.equal(await choice.isDisabled(), true, "a period shows only what is dated");
    await until(() => server.requests.some((path) => path.startsWith("/api/tiles/sites/")));
    assert.ok(!server.requests.some((path) => path.includes("undated=true")), "and never asks for the undated");
  });
});
