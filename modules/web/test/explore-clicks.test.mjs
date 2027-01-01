import test from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { config, servePoints } from "./points-fixture.mjs";
import { sample } from "./wire-samples.mjs";

const event = sample("catalogue/event");
const knossos = sample("catalogue/place-hit");

const answers = {
  "/api/sources": sample("library/sources"),
  "/api/events": sample("catalogue/events-page"),
  "/api/events/vesuvius-79": event,
  "/api/events/dated-event": event,
  "/api/places": [knossos],
  "/api/media": sample("media/pictures-page"),
  "/api/articles": sample("research/articles"),
};

const withExplore = async (address, run, permissions = []) => {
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

const hashOf = (page, key) => page.evaluate((k) => new URLSearchParams(location.hash.slice(1)).get(k), key);

test("an event row and a place row show their detail in place of the results, and a picture row its popup", { timeout: 60000 }, async () => {
  await withExplore("/explore#q=knossos", async (page) => {
    const results = page.locator(".explore-sidebar");
    await results.getByRole("tab", { name: /^Events/ }).click();
    await results.locator(".hit", { hasText: "The eruption of Vesuvius" }).click();
    await results.locator(".result-detail").waitFor();
    assert.equal(new URL(page.url()).pathname, "/explore", "the click stays in Explore");
    assert.match(await hashOf(page, "detail"), /^\/event\/vesuvius-79$/);
    await results.locator(".result-detail .preview-title", { hasText: "The eruption of Vesuvius" }).waitFor();
    await results.getByRole("button", { name: "← Results" }).click();
    await results.locator(".result-detail").waitFor({ state: "detached" });

    await results.getByRole("tab", { name: /^Places/ }).click();
    await results.locator(".hit", { hasText: "Knossos" }).click();
    assert.equal(new URL(page.url()).pathname, "/explore");
    assert.match(await hashOf(page, "detail"), /^\/place\/pleiades.*589796$/);
    await results.getByRole("button", { name: "← Results" }).click();

    await results.getByRole("tab", { name: /^Pictures/ }).click();
    await results.locator(".hit", { hasText: "The Lion Gate" }).click();
    const popup = page.getByRole("dialog", { name: "The Lion Gate" });
    await popup.waitFor();
    assert.match(await popup.textContent(), /Museum · CC BY · fixture/);
  });
});

test("the results count as master's, and an article row wears its review badge, tags and clipped summary", { timeout: 60000 }, async () => {
  await withExplore("/explore#q=collapse", async (page) => {
    const results = page.locator(".explore-sidebar");
    await results.locator(".results .status", { hasText: "3 sources" }).waitFor();
    await results.getByRole("tab", { name: /^Articles/ }).click();
    await results.locator(".results .status", { hasText: "showing 1–1 of 21 articles" }).waitFor();
    await results.getByRole("button", { name: "show 20 more (20 left)" }).waitFor();
    const row = results.locator(".hit", { hasText: "The Late Bronze Age collapse" });
    assert.equal(await row.locator(".article-meta .review-state").textContent(), "Passed");
    assert.deepEqual(await row.locator(".article-tags .chip").allTextContents(), ["collapse", "bronze-age"]);
    const summary = await row.locator(".hit-snippet").textContent();
    assert.ok(summary.endsWith("…") && !summary.includes("**") && summary.includes("from Ugarit"), summary);
    assert.equal(await row.getByRole("button", { name: "Open" }).count(), 0, "no Open button of its own");
  }, ["research.read"]);
});

test("the layers' choices are master's icon menus: event kinds by group, tiers with hints, providers by title", { timeout: 60000 }, async () => {
  await withExplore("/explore#layer.events=shown&layer.media=shown", async (page) => {
    await page.locator(".map-fold-toggle").click();
    const kind = page.getByRole("button", { name: "event kind" });
    await kind.click();
    const kinds = page.getByRole("listbox", { name: "event kind" });
    await kinds.waitFor();
    assert.deepEqual(await kinds.locator(".icon-select-group").allTextContents(), ["natural events", "human events"]);
    assert.ok(await kinds.locator(".icon-select-option .map-key-badge").count() > 20, "each kind wears its badge");
    await kinds.getByRole("option", { name: "siege" }).click();
    await page.waitForFunction(() => new URLSearchParams(location.hash.slice(1)).get("layer.eventKind") === "siege");
    assert.match(await kind.textContent(), /event kind: siege/);
    assert.equal(await kinds.isVisible(), false, "choosing folds the menu");

    await page.getByRole("button", { name: "tier" }).click();
    const catalogue = page.getByRole("listbox", { name: "tier" }).getByRole("option", { name: "catalogue only" });
    assert.match(await catalogue.getAttribute("title"), /external catalogue/);
    await catalogue.click();

    await page.getByRole("button", { name: "provider" }).click();
    const providers = page.getByRole("listbox", { name: "provider" });
    assert.deepEqual(await providers.getByRole("option").allTextContents(), ["all", "fixture"]);
  });
});

test("a vector base map's foot says it is today's terrain, and local-only mode offers no online map", { timeout: 60000 }, async () => {
  await withExplore("/explore#base=physical", async (page) => {
    const foot = page.locator(".map-foot");
    const notice = foot.locator(".terrain-notice[role=note]");
    await notice.waitFor({ state: "attached" });
    assert.match(await notice.textContent(), /^Today's terrain\. .* Why\?$/);
    assert.match(await notice.locator("a", { hasText: "Why?" }).getAttribute("href"), /exploring\/web-ui\.md#the-base-map$/);
    assert.equal(await foot.locator("button[aria-label='about this map: its terrain and credits']").count(), 1);
  });
  const linked = process.env.HISTMERSION_WEB_LINKED;
  const server = await servePoints(linked, { answers: { ...answers, "/api/config": { ...config, baseMapSource: "local" } } });
  const browser = await chromium.launch({ args: ["--enable-unsafe-swiftshader"] });
  try {
    const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
    await page.goto(`${server.origin}/explore#base=standard`);
    await page.locator(".explore-grid").waitFor();
    await page.locator(".map-fold-toggle").click();
    const bases = await page.getByRole("combobox", { name: "base map" }).locator("option").allTextContents();
    assert.deepEqual(bases, ["Readable", "Physical"]);
    await page.locator(".map-foot .terrain-notice").waitFor({ state: "attached" });
  } finally {
    await browser.close();
    await server.close();
  }
});

test("the graph's supersession, compilation and review edges keep master's own colours in both themes", { timeout: 60000 }, async () => {
  await withExplore("/explore", async (page) => {
    const edges = () => page.evaluate(() => {
      const style = getComputedStyle(document.documentElement);
      return ["--edge-superseded-by", "--edge-supersedes", "--edge-compilation-of", "--edge-review-of", "--status-superseded", "--accent"]
        .map((name) => style.getPropertyValue(name).trim().toLowerCase());
    });
    const [supersededBy, supersedes, compilation, review, superseded, accent] = await edges();
    assert.deepEqual([supersededBy, supersedes, compilation, review], ["#8e2a1e", "#8e2a1e", "#8b3fa8", "#0e7490"]);
    assert.notEqual(supersedes, superseded);
    assert.notEqual(compilation, accent);
    await page.evaluate(() => { document.documentElement.dataset.theme = "dark"; });
    assert.deepEqual((await edges()).slice(0, 4), ["#e0776e", "#e0776e", "#c890e0", "#60b0d0"]);
  });
});

test("playback walks the chosen span without changing it, pauses and resumes, and Stop shows the whole span again", { timeout: 60000 }, async () => {
  await withExplore("/explore#from=-50&to=50", async (page) => {
    const timeline = page.locator(".timeline");
    const play = timeline.getByRole("button", { name: /Play$/ });
    await play.click();
    const year = timeline.getByLabel("playback year");
    await page.waitForFunction(() => document.querySelector("[aria-label='playback year']")?.textContent !== "");
    const stop = timeline.getByRole("button", { name: "stop and reset" });
    await stop.waitFor();
    const layers = () => page.evaluate(() => document.querySelector(".map-fold-toggle").textContent);
    await page.waitForFunction(() => /Layers · 2 of 6 on/.test(document.querySelector(".map-fold-toggle").textContent));
    await timeline.getByRole("button", { name: /Pause$/ }).click();
    const held = await year.textContent();
    await timeline.getByRole("button", { name: /Resume$/ }).waitFor();
    assert.equal(await hashOf(page, "from"), "-50", "playing never commits the span");
    assert.equal(await hashOf(page, "to"), "50");
    assert.ok(held.length > 0);
    await stop.click();
    await timeline.getByRole("button", { name: /Play$/ }).waitFor();
    assert.equal(await year.textContent(), "");
    assert.equal(await stop.isVisible(), false);
    assert.equal(await hashOf(page, "from"), "-50");
    await page.waitForFunction(() => /Layers · 1 of 6 on/.test(document.querySelector(".map-fold-toggle").textContent));
    assert.match(await layers(), /1 of 6/, "the boundaries playback turned on go off again");
  });
});

test("a site's marker filters by its place, an event's pins its card, and a bubble lists its points in the results", { timeout: 60000 }, async () => {
  await withExplore("/explore#layer.sites=shown&layer.events=shown", async (page) => {
    const cluster = page.locator(".point-proxies button").filter({ hasText: /nearby/ }).first();
    await cluster.waitFor();
    await cluster.focus();
    await cluster.press("Enter");
    const pick = page.locator(".explore-sidebar .pick");
    await pick.waitFor();
    assert.match(await pick.locator(".pick-head .pick-title").textContent(), /in this cluster/);
    assert.match(await pick.textContent(), /A dated event/);
    assert.ok(await pick.locator(".hit .pick-icon").count() >= 1, "each listed point wears its icon");

    const event = page.getByRole("button", { name: "A dated event", exact: true });
    await event.focus();
    const hover = page.locator(".map-card");
    await hover.locator(".cite-tip-ident", { hasText: "vesuvius-79" }).waitFor();
    assert.match(await hover.textContent(), /The eruption of Vesuvius/, "a marker's hover shows its rich card");
    await event.press("Enter");
    await page.getByRole("dialog", { name: "Pinned card" }).waitFor();

    const site = page.getByRole("button", { name: "A dated site", exact: true });
    await site.focus();
    await site.press("Enter");
    await page.waitForFunction(() => new URLSearchParams(location.hash.slice(1)).get("placeId") === "dated-site");
    assert.equal(await hashOf(page, "detail"), "/place/dated-site");
    await site.focus();
    await site.press("Enter");
    await page.waitForFunction(() => !new URLSearchParams(location.hash.slice(1)).has("placeId"));
  });
});
