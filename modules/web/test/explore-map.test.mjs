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
    const toggle = page.getByRole("button", { name: /^Layers · / });
    assert.equal(await toggle.getAttribute("aria-expanded"), "false");
    const base = page.getByRole("combobox", { name: "base map" });
    assert.equal(await base.isVisible(), false, "folded away at first");
    assert.match(await toggle.textContent(), /Layers · 1 of 6 on/);
    await toggle.click();
    await base.waitFor();
    await page.getByRole("button", { name: "Sites", exact: true }).click();
    await page.waitForFunction(() => /Layers · 2 of 6 on/.test(document.querySelector(".map-fold-toggle").textContent));
    await page.getByRole("button", { name: "map options" }).click();
    await page.getByRole("dialog", { name: "map options" }).getByRole("combobox", { name: "map motion" }).waitFor();
    await page.keyboard.press("Escape");
    assert.equal(await page.getByRole("dialog", { name: "map options" }).isVisible(), false, "Escape closes the options first");
    await base.focus();
    await page.keyboard.press("Escape");
    assert.equal(await toggle.getAttribute("aria-expanded"), "false");
    assert.equal(await page.evaluate(() => document.activeElement.classList.contains("map-fold-toggle")), true,
      "the focus returns to the toggle");
    await toggle.click();
    await page.getByRole("link", { name: "Map settings and downloads" }).click();
    await page.waitForURL(/\/settings\/data/);
  });
});

test("the map's context menu bookmarks the place or the view, writes a note shown as a marker, and locks the map", { timeout: 60000 }, async () => {
  await withMap("/explore#q=walls&layer.notes=shown", async (page, server) => {
    const map = page.locator(".map-surface");
    await page.locator(".map-surface[data-map-idle]").waitFor();
    const box = await map.boundingBox();
    const press = () => map.click({ button: "right", position: { x: box.width / 2, y: box.height / 2 } });
    await press();
    const menu = page.getByRole("menu", { name: "This place on the map" });
    await menu.waitFor();
    await page.waitForFunction(() => document.activeElement.textContent === "Add a note here");
    const placed = await menu.boundingBox();
    assert.ok(Math.abs(placed.x - (box.x + box.width / 2)) < 2 && Math.abs(placed.y - (box.y + box.height / 2)) < 2,
      `the menu opens where the map was pressed: ${JSON.stringify(placed)}`);
    await menu.getByRole("menuitem", { name: "Bookmark this place" }).click();
    await until(() => server.posts.length === 1);
    const place = server.posts[0];
    assert.equal(place.path, "/api/bookmarks");
    assert.equal(place.body.target.kind, "point");
    assert.ok(Math.abs(place.body.target.lat - 40) < 5 && Math.abs(place.body.target.lon - 20) < 5, JSON.stringify(place.body.target));
    assert.equal(place.body.title, "Place on the map");
    await page.getByRole("status").filter({ hasText: "Bookmarked the place" }).waitFor();

    await press();
    await menu.getByRole("menuitem", { name: "Bookmark this view of the map" }).click();
    await until(() => server.posts.length === 2);
    assert.equal(server.posts[1].body.target.kind, "view");
    assert.match(server.posts[1].body.target.view, /q=walls/);
    assert.equal(server.posts[1].body.title, "Map view: walls");

    await press();
    await menu.getByRole("menuitem", { name: "Add a note here" }).click();
    const note = page.getByRole("dialog", { name: "A note on this place" });
    await note.getByLabel("Note").fill("A gate in the north wall");
    await note.getByRole("button", { name: "Save the note" }).click();
    await until(() => server.posts.length === 3);
    assert.equal(server.posts[2].path, "/api/notes");
    assert.equal(server.posts[2].body.text, "A gate in the north wall");
    await until(() => server.requests.filter((path) => path.startsWith("/api/notes")).length >= 2);
    await note.waitFor({ state: "hidden" });
    await page.waitForFunction(() => Number(document.querySelector(".map-surface").getAttribute("data-drawn-hm-notes-point")) >= 1);

    await press();
    const lock = menu.getByRole("menuitemcheckbox", { name: "Lock the map" });
    await lock.click();
    await page.getByRole("status").filter({ hasText: "The map is locked" }).waitFor();
    await press();
    assert.equal(await menu.getByRole("menuitemcheckbox", { name: "Unlock the map" }).getAttribute("aria-checked"), "true");
    await page.keyboard.press("Escape");
    await menu.waitFor({ state: "hidden" });
  }, { permissions: ["personal.read", "personal.write"] });
});

test("sites of no known date are asked for only outside a chosen period", { timeout: 60000 }, async () => {
  await withMap("/explore#layer.sites=shown", async (page, server) => {
    await page.getByRole("button", { name: /^Layers · / }).click();
    const choice = page.getByLabel("Also show sites with no known date");
    await choice.waitFor();
    assert.equal(await choice.isDisabled(), false);
    await choice.check();
    await page.waitForFunction(() => new URLSearchParams(location.hash.slice(1)).get("sitesUndated") === "true");
    await until(() => server.requests.some((path) => path.startsWith("/api/tiles/sites/") && path.includes("undated=true")));
  });
  await withMap("/explore#layer.sites=shown&sitesUndated=true&from=-50&to=50", async (page, server) => {
    await page.getByRole("button", { name: /^Layers · / }).click();
    const choice = page.getByLabel("Also show sites with no known date");
    await choice.waitFor();
    assert.equal(await choice.isDisabled(), true, "a period shows only what is dated");
    await until(() => server.requests.some((path) => path.startsWith("/api/tiles/sites/")));
    assert.ok(!server.requests.some((path) => path.includes("undated=true")), "and never asks for the undated");
  });
});
