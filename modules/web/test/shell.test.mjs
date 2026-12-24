import test from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { servePoints } from "./points-fixture.mjs";

const withShell = async (run) => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the linked web directory");
  const server = await servePoints(linked, { permissions: ["settings.read", "settings.write"] });
  const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
  try {
    const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, colorScheme: "light" });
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

const until = async (holds, timeout = 5000) => {
  const deadline = Date.now() + timeout;
  while (!holds()) {
    assert.ok(Date.now() < deadline, "the condition did not come true in time");
    await new Promise((resolve) => setTimeout(resolve, 20));
  }
};
const surface = (page) => page.evaluate(() => getComputedStyle(document.documentElement).getPropertyValue("--surface").trim());
const hashEntry = (page, key) => page.evaluate((k) => new URLSearchParams(location.hash.slice(1)).get(k), key);

test("the top bar searches everything, takes / as its shortcut and jumps to the Library from a page without results", { timeout: 60000 }, async () => {
  await withShell(async (page) => {
    const help = page.getByRole("link", { name: "Help", exact: true });
    assert.equal(await help.getAttribute("href"), "https://example.org/docs");
    assert.equal(await help.getAttribute("target"), "_blank");

    const search = page.locator("#f-q");
    await page.locator(".shell-brand").click();
    await page.keyboard.press("/");
    assert.equal(await page.evaluate(() => document.activeElement.id), "f-q", "the slash focuses the search");
    assert.equal(await search.inputValue(), "", "and is not typed into it");
    await search.pressSequentially("walls of Troy");
    await page.waitForFunction(() => new URLSearchParams(location.hash.slice(1)).get("q") === "walls of Troy");
    assert.equal(await page.locator(".explore-filter .field[type=search]").inputValue(), "walls of Troy",
      "the filter bar's search shares the words");

    await page.locator(".shell-bar button", { hasText: "Settings" }).click();
    await page.waitForURL(/\/settings\//);
    await search.fill("Mycenae");
    await search.press("Enter");
    await page.waitForURL(/\/library\/sources/);
    assert.equal(await hashEntry(page, "q"), "Mycenae", "Enter searches at once, without waiting for the pause");
  });
});

test("the theme button cycles light, dark and the system's, keeps the choice on the server and recolours at once", { timeout: 60000 }, async () => {
  await withShell(async (page, server) => {
    const light = await surface(page);
    const toggle = page.locator(".theme-btn");
    await toggle.waitFor();
    assert.match(await toggle.getAttribute("aria-label"), /^Theme: follows the system/);

    await toggle.click();
    assert.match(await toggle.getAttribute("aria-label"), /^Theme: light/);
    assert.equal(await surface(page), light);
    await toggle.click();
    assert.match(await toggle.getAttribute("aria-label"), /^Theme: dark/);
    assert.notEqual(await surface(page), light, "the dark tokens apply although the system is light");
    await until(() => server.writes.length >= 2);
    assert.deepEqual(server.writes.map((write) => write.changes), [
      [{ key: "histmersion.ui.theme", value: "light" }],
      [{ key: "histmersion.ui.theme", value: "dark" }],
    ]);

    await page.reload();
    await page.locator(".explore-grid").waitFor();
    await page.waitForFunction((before) =>
      getComputedStyle(document.documentElement).getPropertyValue("--surface").trim() !== before, light);
    assert.match(await page.locator(".theme-btn").getAttribute("aria-label"), /^Theme: dark/, "the stored choice comes back");

    await page.locator(".theme-btn").click();
    assert.equal(await surface(page), light, "the system's light theme again");
    await until(() => server.writes.length >= 3);
    const unset = server.writes.at(-1).changes;
    assert.equal(unset.length, 1);
    assert.equal(unset[0].key, "histmersion.ui.theme");
    assert.ok(unset[0].value === undefined || unset[0].value === null, "and the setting is unset");
  });
});

const eruption = {
  event: {
    id: "vesuvius-79", label: "The eruption of Vesuvius", kind: "eruption", timeSpan: { notBefore: 79, notAfter: 79 },
    historicity: "historical", description: "Pompeii and Herculaneum are buried.", scale: "local", scaleStated: true,
    tier: "attested", precision: "exact",
  },
  children: [], datings: [], edges: [], participants: [], media: [], tier: "attested", names: [], catalogue: [],
  sources: [], findings: [], articles: [], candidates: [], leads: [], corrections: [],
};

test("a link to an event previews it on hover and focus, pins on a click and closes with Escape", { timeout: 60000 }, async () => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  const server = await servePoints(linked, { answers: { "/api/events/vesuvius-79": eruption } });
  const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
  try {
    const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
    const thrown = [];
    page.on("pageerror", (error) => thrown.push(error.message));
    await page.goto(`${server.origin}/explore`);
    await page.locator(".explore-grid").waitFor();
    await page.evaluate(() => {
      const link = document.createElement("a");
      link.href = "/event/vesuvius-79";
      link.textContent = "Vesuvius";
      link.id = "probe";
      document.querySelector(".shell-bar").append(link);
    });
    const card = page.getByRole("dialog", { name: "Preview" });
    const started = Date.now();
    await page.locator("#probe").hover();
    await card.filter({ hasText: "The eruption of Vesuvius" }).waitFor();
    assert.match(await card.textContent(), /eruption · 79 CE|eruption · 79/);
    assert.match(await card.textContent(), /Pompeii and Herculaneum/);
    const shownAfter = Date.now() - started;
    await card.click();
    await page.locator(".shell-brand").hover();
    assert.ok(await card.isVisible(), "a pinned card stays when the pointer leaves");
    await page.keyboard.press("Escape");
    await card.waitFor({ state: "hidden" });
    const asked = server.requests.filter((path) => path.startsWith("/api/events/vesuvius-79")).length;
    await page.locator("#probe").focus();
    await card.waitFor();
    assert.equal(server.requests.filter((path) => path.startsWith("/api/events/vesuvius-79")).length, asked,
      "focus shows the kept card without asking again");
    assert.ok(shownAfter < 5000, `shown after ${shownAfter} ms`);
    assert.deepEqual(thrown, []);
  } finally {
    await browser.close();
    await server.close();
  }
});
