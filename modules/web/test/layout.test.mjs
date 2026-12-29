import test from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { measureLayoutGestures } from "./layout-budget.mjs";
import { servePoints } from "./points-fixture.mjs";

const launchArgs = ["--enable-gpu", "--ignore-gpu-blocklist", ...(process.platform === "darwin" ? ["--use-angle=metal"] : []),
  "--enable-unsafe-swiftshader"];

const renderer = (page) => page.evaluate(() => {
  const gl = document.createElement("canvas").getContext("webgl");
  const named = gl && gl.getExtension("WEBGL_debug_renderer_info");
  return named ? gl.getParameter(named.UNMASKED_RENDERER_WEBGL) : "none";
});

const phone = { width: 390, height: 844 };
const tablet = { width: 820, height: 1180 };

const withPage = async (viewport, run) => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the linked web directory");
  const server = await servePoints(linked);
  const browser = await chromium.launch({ args: launchArgs });
  try {
    const context = await browser.newContext({ viewport, isMobile: viewport.width < 760, hasTouch: true });
    const page = await context.newPage();
    const thrown = [];
    page.on("pageerror", (error) => thrown.push(error.message));
    await page.goto(`${server.origin}/explore`);
    await page.locator(".explore-grid").waitFor();
    await run(page, server);
    assert.deepEqual(thrown, [], "application JavaScript errors");
  } finally {
    await browser.close();
    await server.close();
  }
};

const box = (page, selector) => page.locator(selector).first().evaluate((element) => {
  const r = element.getBoundingClientRect();
  return { left: r.left, top: r.top, right: r.right, bottom: r.bottom, width: r.width, height: r.height };
});
const sideways = (page) => page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
const settled = (page, selector) => page.locator(selector).evaluate((element) => Promise.all(element.getAnimations().map((a) => a.finished)));
const hashEntry = (page, key) => page.evaluate((k) => new URLSearchParams(location.hash.slice(1)).get(k), key);

const swipe = async (page, from, to) => {
  const cdp = await page.context().newCDPSession(page);
  await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [from] });
  for (let step = 1; step <= 8; step++) {
    await cdp.send("Input.dispatchTouchEvent", {
      type: "touchMove", touchPoints: [{ x: from.x + (to.x - from.x) * step / 8, y: from.y + (to.y - from.y) * step / 8 }],
    });
  }
  await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
  await cdp.detach();
};

test("a phone lays Explore out map first: the bar, the folded timeline, the drawers and the results sheet", { timeout: 120000 }, async () => {
  await withPage(phone, async (page) => {
    assert.ok(await page.locator(".shell.is-narrow.is-phone").count(), "the phone layout");
    assert.equal(await sideways(page), 0, "no sideways scroll");
    for (const name of ["Explore", "Library", "Research", "Settings"]) {
      const tab = await box(page, `.shell-bar .place-tab:text-is("${name}")`);
      assert.ok(tab.left >= 0 && tab.right <= phone.width, `${name} stays on screen: ${JSON.stringify(tab)}`);
    }

    const toggle = page.getByRole("button", { name: "Timeline", exact: true });
    assert.equal(await toggle.getAttribute("aria-expanded"), "false");
    assert.ok(!(await page.locator(".timeline").isVisible()), "the timeline starts folded away");
    const initial = await box(page, ".explore-map");
    await toggle.click();
    await page.locator(".timeline").waitFor();
    assert.ok((await box(page, ".explore-map")).height < initial.height, "the timeline takes room from the map");
    await toggle.click();
    await page.locator(".timeline").waitFor({ state: "hidden" });
    assert.equal((await box(page, ".explore-map")).height, initial.height, "and gives it back");

    const filters = page.getByRole("button", { name: "Filters", exact: true });
    await filters.click();
    await settled(page, ".drawer-filters");
    const drawer = await box(page, ".drawer-filters");
    assert.ok(drawer.left >= 0 && drawer.right <= phone.width, `the filters drawer is on screen: ${JSON.stringify(drawer)}`);
    assert.equal(await sideways(page), 0, "the open drawer scrolls nothing sideways");
    const heading = await box(page, ".drawer-filters .drawer-title");
    const grab = { x: heading.left + heading.width / 2, y: heading.top + heading.height / 2 };
    await swipe(page, grab, { x: grab.x - 160, y: grab.y + 8 });
    await page.locator(".drawer-filters:not(.is-open)").waitFor({ state: "attached" });
    await settled(page, ".drawer-filters");

    await swipe(page, { x: 4, y: 400 }, { x: 180, y: 405 });
    await page.locator(".drawer-filters.is-open").waitFor();
    const title = page.locator(".drawer-filters .drawer-title");
    const at = { bubbles: true, pointerId: 7, isPrimary: true, button: 0, clientX: 200, clientY: 80 };
    await title.dispatchEvent("pointerdown", at);
    await title.dispatchEvent("pointerup", { ...at, pointerId: 8, clientX: 100 });
    assert.equal(await page.locator(".drawer-filters.is-open").count(), 1, "another pointer's release is no swipe");
    await title.dispatchEvent("pointercancel", at);
    await title.dispatchEvent("pointerup", { ...at, clientX: 100 });
    assert.equal(await page.locator(".drawer-filters.is-open").count(), 1, "a cancelled gesture is no swipe");
    await title.dispatchEvent("pointerdown", at);
    await title.dispatchEvent("pointerup", { ...at, clientX: 100 });
    await page.locator(".drawer-filters:not(.is-open)").waitFor({ state: "attached" });

    await page.getByRole("button", { name: "Map and layers", exact: true }).click();
    await page.locator(".drawer-maptools.is-open").waitFor();
    await settled(page, ".drawer-maptools");
    const tools = await box(page, ".drawer-maptools");
    assert.ok(tools.right <= phone.width + 1 && tools.left >= 0, `the map tools drawer: ${JSON.stringify(tools)}`);
    await page.keyboard.press("Escape");
    await page.locator(".drawer-maptools:not(.is-open)").waitFor({ state: "attached" });

    const search = page.locator(".mobile-bar .field");
    await search.pressSequentially("Bronze Age");
    assert.equal(await search.inputValue(), "Bronze Age", "typing keeps the space between the words");
    await page.waitForFunction(() => new URLSearchParams(location.hash.slice(1)).get("q") === "Bronze Age");
    await search.pressSequentially(" collapse");
    assert.equal(await search.inputValue(), "Bronze Age collapse");
    assert.equal(await page.locator(".drawer-filters .field[type=search]").inputValue(), "Bronze Age collapse",
      "the drawer's search shares the draft");

    const sheet = page.locator(".explore-sidebar");
    assert.ok(await sheet.evaluate((element) => element.classList.contains("sheet-peek")));
    const peek = await box(page, ".explore-sidebar");
    assert.ok(peek.bottom <= phone.height + 1 && peek.height < phone.height / 4, `the sheet peeks: ${JSON.stringify(peek)}`);
    await page.locator(".sheet-handle").click();
    await page.waitForFunction(() => document.querySelector(".explore-sidebar").classList.contains("sheet-half"));
    assert.equal(await hashEntry(page, "sheet"), "half");
    await settled(page, ".explore-sidebar");
    const handle = await box(page, ".sheet-handle");
    await swipe(page, { x: handle.left + handle.width / 2, y: handle.top + 4 }, { x: handle.left + handle.width / 2, y: 60 });
    await page.waitForFunction(() => document.querySelector(".explore-sidebar").classList.contains("sheet-full"));
    assert.equal(await hashEntry(page, "sheet"), "full");
    await page.reload();
    await page.locator(".explore-sidebar.sheet-full").waitFor();

    await page.evaluate(() => { location.hash = `${location.hash.slice(1)}&open=about`; });
    await page.locator(".wm-window").waitFor();
    const window = await box(page, ".wm-window");
    assert.ok(window.left <= 0 && window.width >= phone.width - 1, `a window takes the phone's screen: ${JSON.stringify(window)}`);
  });
});

test("the phone's drawers and sheet answer a tap within 100 ms on the fixture, and so does the timeline on a GPU", { timeout: 120000 }, async () => {
  await withPage(phone, async (page) => {
    const drawing = await renderer(page);
    const software = /SwiftShader|llvmpipe|none/i.test(drawing);
    const asserted = software ? ["filters", "tools", "sheet"] : ["filters", "tools", "timeline", "sheet"];
    const figures = await measureLayoutGestures(page, { maximumMs: 100, asserted });
    console.log(`# layout gestures (fixture, not live density; ${drawing}): ${JSON.stringify(figures)}`);
  });
});

test("a tablet keeps most of the screen for the map, the timeline shown and the results at the side", { timeout: 120000 }, async () => {
  await withPage(tablet, async (page) => {
    assert.ok(await page.locator(".shell.is-narrow.is-tablet").count(), "the tablet layout");
    assert.equal(await sideways(page), 0);
    await page.locator(".timeline").waitFor();
    assert.equal(await page.getByRole("button", { name: "Timeline", exact: true }).getAttribute("aria-expanded"), "true");
    const map = await box(page, ".explore-map");
    assert.ok(map.width >= tablet.width * 0.95, `the map's width: ${JSON.stringify(map)}`);
    const sheet = await box(page, ".explore-sidebar");
    assert.ok(sheet.right <= tablet.width + 1 && sheet.width < tablet.width, `the results at the side: ${JSON.stringify(sheet)}`);
    assert.ok(await page.locator(".drawer-filters").evaluate((element) => element.getBoundingClientRect().right <= 1),
      "the filters start in their drawer");
    await page.getByRole("button", { name: "Filters", exact: true }).focus();
    await page.keyboard.press("Enter");
    await page.locator(".drawer-filters.is-open").waitFor();
    await page.keyboard.press("Escape");
    await page.locator(".drawer-filters:not(.is-open)").waitFor({ state: "attached" });
  });
});

test("Library on a phone shows the list or the reading pane, with a way back; Research's sections fit", { timeout: 120000 }, async () => {
  await withPage(phone, async (page) => {
    await page.locator(".shell-bar .place-tab", { hasText: "Library" }).click();
    await page.locator(".library-grid").waitFor();
    assert.ok(await page.locator(".library-list").isVisible());
    assert.ok(!(await page.locator(".reading-pane").isVisible()), "no pane before a choice");
    assert.equal(await sideways(page), 0);
    await page.evaluate(() => { location.hash = "item=source%3Afixture-source"; });
    await page.locator(".library-grid.has-item").waitFor();
    assert.ok(!(await page.locator(".library-list").isVisible()), "the list makes way");
    const pane = await box(page, ".reading-pane");
    assert.ok(pane.width >= phone.width * 0.9, `the pane takes the width: ${JSON.stringify(pane)}`);
    await page.locator(".reading-back").click();
    await page.locator(".library-grid:not(.has-item)").waitFor();
    assert.equal(await hashEntry(page, "item"), null);
    await page.locator(".shell-bar .place-tab", { hasText: "Research" }).click();
    await page.locator(".shell-nav > .side-link").first().waitFor();
    const sections = await page.locator(".shell-nav > .side-link").evaluateAll((buttons) =>
      buttons.map((button) => Math.round(button.getBoundingClientRect().top)));
    assert.equal(new Set(sections).size, 1, `the sections stand in one scrolling row: ${sections}`);
    assert.equal(await sideways(page), 0, "the row scrolls inside itself, not the page");
  });
});
