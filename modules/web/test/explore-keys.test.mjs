import test from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { servePoints } from "./points-fixture.mjs";

const listed = (citekey, title) => ({
  source: { citekey, title, status: "current", topics: [], regions: [], authors: [] }, matched: [], why: [],
});

const knossos = {
  id: "pleiades:589796", label: "Knossos", kind: "settlement", periodStart: -2000, periodEnd: 400,
  names: "Knossos", findings: 3, contested: false, dating: "stated",
};

const answers = {
  "/api/sources": { total: 3, offset: 0, hits: [listed("zz_a", "First source"), listed("zz_b", "Second source"), listed("zz_c", "Third source")] },
  "/api/places": (url) => (url.searchParams.get("q") ?? "").length >= 3 ? [knossos] : [],
};

const withExplore = async (run, { address = "/explore", permissions = [] } = {}) => {
  const linked = process.env.HISTMERSION_WEB_LINKED;
  assert.ok(linked, "HISTMERSION_WEB_LINKED names the linked web directory");
  const server = await servePoints(linked, { answers, permissions });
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

const hashEntries = (page, key) => page.evaluate((k) => new URLSearchParams(location.hash.slice(1)).getAll(k), key);
const focusedText = (page) => page.evaluate(() => document.activeElement.querySelector(".hit-title")?.textContent ?? "");

test("a gazetteer place is picked by its name, filters by its id and leaves with Backspace", { timeout: 60000 }, async () => {
  await withExplore(async (page, server) => {
    const picker = page.getByRole("combobox", { name: "Add a gazetteer place" });
    await picker.pressSequentially("Kn");
    assert.equal(await page.locator("#place-suggestions").isVisible(), false, "two letters ask nothing");
    await picker.pressSequentially("o");
    const option = page.locator("#place-suggestions [role=option]", { hasText: "Knossos" });
    await option.waitFor();
    assert.match(await option.textContent(), /settlement · .* · 3 findings/);
    await picker.press("ArrowDown");
    await picker.press("Enter");
    await page.waitForFunction(() => new URLSearchParams(location.hash.slice(1)).get("placeId") === "pleiades:589796");
    assert.equal(await picker.inputValue(), "", "the picker empties after a pick");
    await page.locator(".filter-chips .chip", { hasText: "Gazetteer place" }).waitFor();
    const asked = () => server.requests.some((path) => path.startsWith("/api/sources?") && path.includes("place=pleiades%3A589796"));
    for (let waited = 0; !asked() && waited < 100; waited++) await new Promise((resolve) => setTimeout(resolve, 20));
    assert.ok(asked(), "the sources are asked for the place's gazetteer id");

    const chips = page.getByRole("combobox", { name: "Add a filter" });
    await chips.focus();
    await chips.press("Backspace");
    await page.waitForFunction(() => !new URLSearchParams(location.hash.slice(1)).has("placeId"));
    assert.deepEqual(await hashEntries(page, "placeId"), []);
  });
});

test("the results list walks with the arrows and opens a row's details with Enter or Space", { timeout: 60000 }, async () => {
  await withExplore(async (page) => {
    const first = page.locator(".results-list .hit").first();
    await first.waitFor();
    await first.focus();
    await page.keyboard.press("ArrowDown");
    assert.equal(await focusedText(page), "Second source");
    await page.keyboard.press("End");
    assert.equal(await focusedText(page), "Third source");
    await page.keyboard.press("ArrowDown");
    assert.equal(await focusedText(page), "Third source", "the last row keeps the focus");
    await page.keyboard.press("Enter");
    const third = page.locator(".results-list .hit").nth(2);
    assert.equal(await third.getAttribute("aria-expanded"), "true");
    await page.keyboard.press(" ");
    assert.equal(await third.getAttribute("aria-expanded"), "false");
    await page.keyboard.press("Home");
    assert.equal(await focusedText(page), "First source");
  });
});

test("a chosen period is kept among my periods, chosen again from the Periods menu and removed", { timeout: 60000 }, async () => {
  await withExplore(async (page, server) => {
    const periods = page.getByRole("button", { name: "Periods", exact: true });
    await periods.click();
    await page.getByRole("menuitem", { name: /^Keep .* as one of my periods/ }).click();
    const name = page.getByRole("textbox", { name: /^Name for / });
    await name.fill("Collapse");
    await name.press("Enter");
    const kept = page.getByRole("menuitem", { name: /Collapse/ });
    await kept.waitFor();
    assert.equal(server.posts[0].body.target.kind, "period");
    assert.deepEqual([server.posts[0].body.target.from, server.posts[0].body.target.to], [-1200, -1100]);
    assert.equal(server.posts[0].body.title, "Collapse");

    await page.evaluate(() => { location.hash = "#from=0&to=10"; });
    await page.waitForFunction(() => new URLSearchParams(location.hash.slice(1)).get("from") === "0");
    if (!(await kept.isVisible())) await periods.click();
    await kept.click();
    await page.waitForFunction(() => new URLSearchParams(location.hash.slice(1)).get("from") === "-1200");
    assert.equal(await page.evaluate(() => new URLSearchParams(location.hash.slice(1)).get("to")), "-1100");

    await periods.click();
    await page.getByRole("button", { name: "Remove Collapse from my periods" }).click();
    await kept.waitFor({ state: "detached" });
    assert.equal(server.posts.at(-1).method, "DELETE");
  }, { address: "/explore#from=-1200&to=-1100", permissions: ["personal.read", "personal.write"] });
});
